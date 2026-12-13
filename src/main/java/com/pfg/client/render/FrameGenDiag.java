package com.pfg.client.render;

import com.pfg.PFG;
import com.pfg.client.ClientSetup;
import com.pfg.client.render.FrameGen;
import com.pfg.client.render.FsrUpscaler;
import com.pfg.client.render.gl.DepthTextureTarget;
import com.pfg.client.render.gl.GlPostCore;
import com.pfg.client.render.gl.GlTarget;
import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileAttribute;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL11;

public final class FrameGenDiag {
    private static final String DUMP_PROP = System.getProperty("pfg.dumpFrames", "");
    private static final boolean DUMP = !DUMP_PROP.isEmpty() && !"false".equalsIgnoreCase(DUMP_PROP);
    private static final boolean DUMP_AUTO = "auto".equalsIgnoreCase(DUMP_PROP);
    private static final boolean FREEZE_CAMERA = Boolean.getBoolean("pfg.stillCam");
    private static final boolean SPIN_CAMERA = Boolean.getBoolean("pfg.spinCam");
    private static final boolean SPIN_PLAYER = Boolean.getBoolean("pfg.spinPlayer");
    private static final boolean PERF = Boolean.getBoolean("pfg.fpsLog");
    private static final int AUTO_QUIT_SECONDS = Integer.getInteger("pfg.autoQuitSeconds", 0);
    private static final boolean ACTIVE = DUMP || FREEZE_CAMERA || SPIN_CAMERA;
    private static final int MAX_AUTO_DUMPS = 5;
    private static final int AUTO_DUMP_START_FRAME = 400;
    private static final int AUTO_DUMP_INTERVAL = 200;
    private static final AtomicInteger counter = new AtomicInteger();
    private static int mvProbes;
    private static int depthProbes;
    private static int worldFrame;
    private static float lastSyntheticT;
    private static int autoDumpCount;
    private static int framesUntilAutoDump;
    private static long lastWorldNanos;
    private static double worldGapSec;
    private static double worldGapMax;
    private static double synthCostMax;
    private static double synthCostAvg;
    private static int synthCount;
    private static int worldCount;
    private static int overCount;
    private static long perfWindowStart;
    private static int dumpBurst;
    private static long firstFrameNanos;
    private static final Matrix4f frozenProjection;
    private static final Matrix4f frozenViewRotation;
    private static double frozenX;
    private static double frozenY;
    private static double frozenZ;
    private static boolean frozenValid;
    private static int spinFrames;
    private static final float SPIN_STEP_RAD = 0.1f;
    private static boolean mainTargetProbed;
    private static boolean compositeProbed;
    private static final ExecutorService PNG_POOL;

    public static void probeDepthRaw(int fbo, int w, int h, String label) {
        if (depthProbes >= 6 || fbo == 0) {
            return;
        }
        ++depthProbes;
        try {
            ByteBuffer depths = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            GlPostCore.bindRead(fbo);
            GL11.glReadPixels((int)0, (int)0, (int)w, (int)h, (int)6402, (int)5126, (ByteBuffer)depths);
            GlPostCore.bindRead(0);
            ByteBuffer rgba = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            for (int i = 0; i < w * h; ++i) {
                float f = depths.getFloat(i * 4);
                f = Math.max(0.0f, Math.min(1.0f, f));
                int v = (int)(f * 255.0f);
                rgba.put((byte)v).put((byte)v).put((byte)v).put((byte)-1);
            }
            rgba.rewind();
            FrameGenDiag.writePngAsync("DEPTHRAW_" + label, w, h, rgba, false);
            PFG.LOGGER.info("PFG PROBE: raw depth dump {} ({}x{})", new Object[]{label, w, h});
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG PROBE: raw depth dump failed", t);
        }
    }

    public static void probeDepth(GlTarget depthTarget, String label) {
        if (depthProbes >= 2 || depthTarget == null) {
            return;
        }
        ++depthProbes;
        try {
            int w = depthTarget.width();
            int h = depthTarget.height();
            ByteBuffer depths = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            GlPostCore.bindRead(depthTarget.fbo());
            GL11.glReadPixels((int)0, (int)0, (int)w, (int)h, (int)6402, (int)5126, (ByteBuffer)depths);
            GlPostCore.bindRead(0);
            ByteBuffer rgba = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            for (int i = 0; i < w * h; ++i) {
                float f = depths.getFloat(i * 4);
                f = Math.max(0.0f, Math.min(1.0f, f));
                int v = (int)(f * 255.0f);
                rgba.put((byte)v).put((byte)v).put((byte)v).put((byte)-1);
            }
            rgba.rewind();
            FrameGenDiag.writePngAsync("DEPTH_" + label, w, h, rgba, false);
            PFG.LOGGER.info("PFG PROBE: depth dump {} ({}x{})", new Object[]{label, w, h});
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG PROBE: depth dump failed", t);
        }
    }

    public static void probeMvTexture(GlTarget mvTarget, int parity) {
        if (!Boolean.getBoolean("pfg.bakeLog") || mvProbes >= 2 || mvTarget == null) {
            return;
        }
        try {
            FrameGenDiag.dumpColorTexture("MVPROBE" + ++mvProbes + "_p" + parity, mvTarget);
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG DIAG: mv probe failed", t);
        }
    }

    static void noteSyntheticT(float t) {
        lastSyntheticT = t;
    }

    public static boolean perfEnabled() {
        return PERF;
    }

    public static void onPerfWorldFrame() {
        if (!PERF) {
            return;
        }
        long now = System.nanoTime();
        if (lastWorldNanos != 0L) {
            double gap;
            worldGapSec = gap = (double)(now - lastWorldNanos) / 1.0E9;
            if (gap > worldGapMax) {
                worldGapMax = gap;
            }
            if (gap > 0.05) {
                ++overCount;
            }
        }
        lastWorldNanos = now;
        ++worldCount;
        if (perfWindowStart == 0L) {
            perfWindowStart = now;
        } else if (now - perfWindowStart >= 1000000000L) {
            double heapUsed = (double)(Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576.0;
            PFG.LOGGER.info(String.format("PFG PERF: wf/s=%d gap=%.1fms gapMax=%.0fms synth=%d synthCost avg=%.2fms max=%.2fms over50ms/s=%d heap=%.0fMB", worldCount, worldGapSec * 1000.0, worldGapMax * 1000.0, synthCount, synthCostAvg, synthCostMax, overCount, heapUsed));
            worldGapMax = 0.0;
            synthCostMax = 0.0;
            synthCostAvg = 0.0;
            synthCount = 0;
            worldCount = 0;
            overCount = 0;
            perfWindowStart = now;
        }
    }

    public static void onPerfSynthetic(double costSeconds) {
        if (!PERF) {
            return;
        }
        ++synthCount;
        if (costSeconds > synthCostMax) {
            synthCostMax = costSeconds;
        }
        synthCostAvg += (costSeconds - synthCostAvg) / (double)synthCount;
    }

    private FrameGenDiag() {
    }

    public static boolean active() {
        return ACTIVE;
    }

    static void freezeCapturedCameraIfNeeded(Matrix4f viewRotation, Matrix4f projection, double[] pos) {
        if (!FREEZE_CAMERA) {
            return;
        }
        if (!frozenValid) {
            if (Math.abs(projection.m00() - 1.0f) < 1.0E-6f && Math.abs(projection.m11() - 1.0f) < 1.0E-6f && Math.abs(projection.m22() - 1.0f) < 1.0E-6f) {
                return;
            }
            frozenValid = true;
            frozenProjection.set((Matrix4fc)projection);
            frozenViewRotation.set((Matrix4fc)viewRotation);
            frozenX = pos[0];
            frozenY = pos[1];
            frozenZ = pos[2];
            PFG.LOGGER.info("PFG DIAG: camera frozen at {} / {} / {}", new Object[]{frozenX, frozenY, frozenZ});
        }
        projection.set((Matrix4fc)frozenProjection);
        viewRotation.set((Matrix4fc)frozenViewRotation);
        pos[0] = frozenX;
        pos[1] = frozenY;
        pos[2] = frozenZ;
    }

    static void spinCapturedCameraIfNeeded(Matrix4f viewRotation) {
        if (!SPIN_CAMERA) {
            return;
        }
        viewRotation.rotationY(-0.1f * (float)(++spinFrames));
    }

    private static void spinPlayerIfNeeded(Minecraft mc) {
        if (!SPIN_PLAYER || mc.player == null) {
            return;
        }
        LocalPlayer p = mc.player;
        p.setYRot(p.getYRot() + 5.7f);
        p.setXRot(0.0f);
    }

    public static void requestDumpBurst() {
        if (DUMP) {
            dumpBurst = 6;
            PFG.LOGGER.info("PFG DIAG: dump burst requested");
        }
    }

    public static void onWorldFrame(Minecraft mc) {
        if (AUTO_QUIT_SECONDS > 0) {
            if (firstFrameNanos == 0L) {
                firstFrameNanos = System.nanoTime();
            } else if (System.nanoTime() - firstFrameNanos > (long)AUTO_QUIT_SECONDS * 1000000000L) {
                PFG.LOGGER.info("PFG DIAG: auto-quit after {} s ({} world frames)", (Object)AUTO_QUIT_SECONDS, (Object)worldFrame);
                mc.execute(() -> ((Minecraft)mc).stop());
            }
        }
        FrameGenDiag.onPerfWorldFrame();
        FrameGenDiag.spinPlayerIfNeeded(mc);
        ++worldFrame;
        if (!ACTIVE) {
            return;
        }
        try {
            if (DUMP && dumpBurst == 0 && (ClientSetup.isDiagDumpPressed() || DUMP_AUTO && autoDumpCount < 5 && --framesUntilAutoDump <= 0)) {
                if (DUMP_AUTO) {
                    ++autoDumpCount;
                    framesUntilAutoDump = 200;
                }
                dumpBurst = 12;
                PFG.LOGGER.info("PFG DIAG: dump burst starting at world frame {}", (Object)worldFrame);
            }
            if (dumpBurst > 0) {
                --dumpBurst;
                String tag = "f" + String.format("%03d", counter.incrementAndGet());
                FrameGenDiag.dumpWorldFrame(mc, tag);
            }
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG DIAG: dump failed", t);
            dumpBurst = 0;
        }
    }

    public static void onSyntheticFrame(float t, boolean mvec) {
        if (!DUMP || dumpBurst <= 0) {
            return;
        }
        try {
            String tag = "s" + String.format("%03d", counter.incrementAndGet()) + "_t" + String.format("%.2f", Float.valueOf(t)) + (mvec ? "_mv" : "_dp");
            FrameGenDiag.dumpColorTexture("synthetic_" + tag, FrameGen.INSTANCE.syntheticTargetForDiag());
            if (dumpBurst == 12) {
                PFG.LOGGER.info("PFG DIAG: synthetic srcSlot={} captureSlot={}", (Object)FrameGen.INSTANCE.lastSrcSlotForDiag(), (Object)FrameGen.INSTANCE.captureSlotForDiag());
            }
        }
        catch (Throwable t2) {
            PFG.LOGGER.error("PFG DIAG: synthetic dump failed", t2);
            dumpBurst = 0;
        }
    }

    private static void dumpWorldFrame(Minecraft mc, String tag) {
        FrameGenDiag.dumpRenderState(mc, tag);
        FrameGenDiag.dumpColorTexture("world_" + tag, FrameGen.INSTANCE.worldSnapshotForDiag());
        FrameGenDiag.dumpColorTexture("hud_" + tag, FrameGen.INSTANCE.hudSnapshotForDiag());
        FrameGenDiag.dumpColorTexture("mv_" + tag, FrameGen.INSTANCE.mvTextureForDiag());
        FrameGenDiag.dumpColorTexture("slot" + FrameGen.INSTANCE.captureSlotForDiag() + "_" + tag, FrameGen.INSTANCE.worldSnapshotForDiag());
        FrameGenDiag.dumpColorTexture("slot" + (1 - FrameGen.INSTANCE.captureSlotForDiag()) + "_" + tag, FrameGen.INSTANCE.otherWorldSnapshotForDiag());
        PFG.LOGGER.info("PFG DIAG: dumped frame set {} (captureSlot={})", (Object)tag, (Object)FrameGen.INSTANCE.captureSlotForDiag());
    }

    private static void dumpRenderState(Minecraft mc, String tag) {
        try {
            Path path = Paths.get("pfg-dumps", "state_" + tag + ".txt");
            Files.createDirectories(path.getParent(), new FileAttribute[0]);
            StringBuilder sb = new StringBuilder();
            sb.append("worldFrame=").append(worldFrame).append('\n');
            sb.append("fgStatus=").append(FrameGen.INSTANCE.statusLine()).append('\n');
            sb.append("fsrStatus=").append(FsrUpscaler.INSTANCE.statusLine()).append('\n');
            sb.append("window=").append(mc.getWindow().getWidth()).append('x').append(mc.getWindow().getHeight()).append('\n');
            Files.writeString(path, (CharSequence)sb.toString(), StandardCharsets.UTF_8, new OpenOption[0]);
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG DIAG: state dump failed", t);
        }
    }

    private static void dumpColorTexture(String name, GlTarget target) {
        if (target == null) {
            return;
        }
        try {
            int w = target.width();
            int h = target.height();
            ByteBuffer rgba = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            GlPostCore.readColor(target.fbo(), w, h, rgba);
            FrameGenDiag.writePngAsync(name, w, h, rgba, false);
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG DIAG: color dump of {} failed", (Object)name, (Object)t);
        }
    }

    public static void probeMainTargetAtHudCapture(Minecraft mc) {
        if (mainTargetProbed || mc == null || !Boolean.getBoolean("pfg.warpLog")) {
            return;
        }
        mainTargetProbed = true;
        try {
            RenderTarget main = mc.getMainRenderTarget();
            if (main != null) {
                int w = main.viewWidth;
                int h = main.viewHeight;
                ByteBuffer rgba = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
                GlPostCore.readColor(main.frameBufferId, w, h, rgba);
                FrameGenDiag.writePngAsync("INLINE_mainTarget_atHudCapture", w, h, rgba, false);
                PFG.LOGGER.info("PFG MAINPROBE: dumped main target {}x{} at HUD capture time", (Object)w, (Object)h);
            }
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG DIAG: main target probe failed", t);
        }
    }

    public static void probeComposite(RenderTarget main, DepthTextureTarget scene) {
        if (compositeProbed || !DUMP) {
            return;
        }
        compositeProbed = true;
        try {
            if (scene != null) {
                ByteBuffer srgba = ByteBuffer.allocateDirect(scene.viewWidth * scene.viewHeight * 4).order(ByteOrder.nativeOrder());
                GlPostCore.readColor(scene.frameBufferId, scene.viewWidth, scene.viewHeight, srgba);
                FrameGenDiag.writePngAsync("PROBE_scene", scene.viewWidth, scene.viewHeight, srgba, false);
            }
            if (main != null) {
                ByteBuffer rgba = ByteBuffer.allocateDirect(main.viewWidth * main.viewHeight * 4).order(ByteOrder.nativeOrder());
                GlPostCore.readColor(main.frameBufferId, main.viewWidth, main.viewHeight, rgba);
                FrameGenDiag.writePngAsync("PROBE_main_after_composite", main.viewWidth, main.viewHeight, rgba, false);
            }
            PFG.LOGGER.info("PFG PROBE: composite dump done (main {}x{}, scene {})", new Object[]{main.viewWidth, main.viewHeight, scene != null ? scene.viewWidth + "x" + scene.viewHeight : "null"});
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG PROBE: composite dump failed", t);
        }
    }

    private static void writePngAsync(String name, int w, int h, ByteBuffer rgba, boolean depth) {
        ByteBuffer copy = ByteBuffer.allocate(rgba.capacity());
        copy.order(ByteOrder.nativeOrder());
        rgba.rewind();
        copy.put(rgba);
        copy.flip();
        PNG_POOL.submit(() -> {
            try {
                FrameGenDiag.writePng(name, w, h, copy, depth);
            }
            catch (Throwable t) {
                PFG.LOGGER.error("PFG DIAG: async dump of {} failed", (Object)name, (Object)t);
            }
        });
    }

    private static void writePng(String name, int w, int h, ByteBuffer rgba, boolean depth) throws Exception {
        int[] pixels = new int[w * h];
        for (int i = 0; i < w * h; ++i) {
            int r = rgba.get(i * 4) & 0xFF;
            int g = rgba.get(i * 4 + 1) & 0xFF;
            int b = rgba.get(i * 4 + 2) & 0xFF;
            int a = rgba.get(i * 4 + 3) & 0xFF;
            if (depth) {
                g = b = r;
                r = b;
                a = 255;
            }
            pixels[i] = a << 24 | r << 16 | g << 8 | b;
        }
        BufferedImage img = new BufferedImage(w, h, 2);
        img.setRGB(0, 0, w, h, pixels, 0, w);
        Path path = Paths.get("pfg-dumps", name + ".png");
        Files.createDirectories(path.getParent(), new FileAttribute[0]);
        ImageIO.write((RenderedImage)img, "png", path.toFile());
    }

    static {
        framesUntilAutoDump = 400;
        frozenProjection = new Matrix4f();
        frozenViewRotation = new Matrix4f();
        PNG_POOL = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "PFG-Diag-PNG");
            t.setDaemon(true);
            return t;
        });
    }
}

