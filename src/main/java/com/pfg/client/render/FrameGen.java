package com.pfg.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pfg.PFG;
import com.pfg.client.render.FrameGenDiag;
import com.pfg.client.render.FsrUpscaler;
import com.pfg.client.render.gl.DepthTextureTarget;
import com.pfg.client.render.gl.GlPostCore;
import com.pfg.client.render.gl.GlTarget;
import com.pfg.config.PFGConfig;
import java.util.Arrays;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.phys.Vec3;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.client.Camera;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.lwjgl.glfw.GLFW;

public final class FrameGen {
    public static final FrameGen INSTANCE = new FrameGen();
    private static final double MIN_FRAME_SECONDS = 0.001;
    private static final double MAX_TRUSTED_FRAME_SECONDS = 0.5;
    private static final boolean SHADER_PIPELINE = FabricLoader.getInstance().isModLoaded("iris") || FabricLoader.getInstance().isModLoaded("oculus");
    private final Matrix4f prevViewRotation = new Matrix4f();
    private final Matrix4f currViewRotation = new Matrix4f();
    private final Matrix4f currProjection = new Matrix4f();
    private final Matrix4f prevProjection = new Matrix4f();
    private final Matrix4f rotDelta = new Matrix4f();
    private double prevPosX;
    private double prevPosY;
    private double prevPosZ;
    private double currPosX;
    private double currPosY;
    private double currPosZ;
    private double camDeltaX;
    private double camDeltaY;
    private double camDeltaZ;
    private double realFrameSeconds = 0.016666666666666666;
    private long lastCaptureNanos;
    private boolean hasCameraDelta;
    private boolean hasPrevCamera;
    private GlTarget[] worldSnapshots = new GlTarget[2];
    private final boolean[] worldSnapshotReady = new boolean[2];
    private int worldW = -1;
    private int worldH = -1;
    private GlTarget[] hudSnapshots = new GlTarget[2];
    private final boolean[] hudSnapshotReady = new boolean[2];
    private int hudW = -1;
    private int hudH = -1;
    private GlTarget[] handDepthSnapshots = new GlTarget[2];
    private final boolean[] handDepthSnapshotReady = new boolean[2];
    private int handDepthW = -1;
    private int handDepthH = -1;
    private int depthW = -1;
    private int depthH = -1;
    private int captureParity;
    volatile int lastSrcSlot = -1;
    private GlTarget[] depthSnapshots = new GlTarget[2];
    private final boolean[] depthSnapshotReady = new boolean[2];
    private GlTarget[] mvTargets = new GlTarget[2];
    private GlTarget syntheticTarget;
    private final float[][] warpParams = new float[5][];
    private boolean mvFresh;
    private boolean depthCaptured;
    private boolean syntheticPending;
    private long syntheticFrames;
    private boolean disabledForSession;
    private String disableReason;
    private String inactiveReason;
    private static int bakeLogCount;

    private FrameGen() {
    }

    public void onWorldRenderEnd(Minecraft mc) {
        this.depthCaptured = false;
        this.syntheticPending = false;
        this.mvFresh = false;
        this.inactiveReason = null;
        if (this.disabledForSession) {
            this.inactiveReason = this.disableReason;
            return;
        }
        if (!PFGConfig.frameGeneration()) {
            return;
        }
        if (mc.level == null || FrameGen.minimized(mc)) {
            return;
        }
        this.captureParity = 1 - this.captureParity;
        try {
            FrameGenDiag.onWorldFrame(mc);
            if (!this.captureCameraState(mc)) {
                return;
            }
            this.copyDepthSnapshot(mc);
            this.depthCaptured = true;
        }
        catch (Throwable t) {
            this.disable("capturing the world depth failed", t);
            this.inactiveReason = this.disableReason;
        }
    }

    public void onRenderLevelEnd(Minecraft mc) {
        if (this.disabledForSession || !this.depthCaptured) {
            return;
        }
        try {
            this.captureWorldSnapshot(mc);
            this.captureHandDepthMask(mc);
            if (PFGConfig.frameGenMode() == PFGConfig.FrameGenMode.MOTION_VECTORS && this.hasCameraDelta && this.hasPrevCamera) {
                this.renderMotionVectorPass();
                this.mvFresh = true;
            }
            this.syntheticPending = true;
        }
        catch (Throwable t) {
            this.disable("capturing the world frame failed", t);
            this.inactiveReason = this.disableReason;
        }
    }

    public void onPrePresent(Minecraft mc) {
        this.generateSynthetics(mc);
    }

    private void generateSynthetics(Minecraft mc) {
        boolean mvec;
        if (!this.syntheticPending) {
            return;
        }
        this.syntheticPending = false;
        this.depthCaptured = false;
        if (FrameGen.minimized(mc)) {
            return;
        }
        try {
            this.captureHudSnapshot(mc);
        }
        catch (Throwable t) {
            this.disable("copying the finished frame failed", t);
            this.inactiveReason = this.disableReason;
            return;
        }
        if (mc.screen != null) {
            return;
        }
        if (this.realFrameSeconds > 0.5) {
            return;
        }
        if (!(this.hasCameraDelta && this.worldSnapshotReady[this.captureParity] && this.depthSnapshotReady[this.captureParity] && this.handDepthSnapshotReady[this.captureParity] && this.hudSnapshotReady[this.captureParity] && this.worldSnapshotReady[1 - this.captureParity] && this.depthSnapshotReady[1 - this.captureParity] && this.handDepthSnapshotReady[1 - this.captureParity] && this.hudSnapshotReady[1 - this.captureParity])) {
            return;
        }
        if (this.worldW != this.hudW || this.worldH != this.hudH) {
            return;
        }
        boolean bl = mvec = PFGConfig.frameGenMode() == PFGConfig.FrameGenMode.MOTION_VECTORS;
        if (mvec && !this.mvFresh) {
            return;
        }
        int count = mvec ? Math.max(1, PFGConfig.frameGenMultiplier() - 1) : 1;
        try {
            for (int k = 1; k <= count; ++k) {
                float t = (float)k / (float)(count + 1);
                long passStart = FrameGenDiag.perfEnabled() ? System.nanoTime() : 0L;
                this.renderSyntheticFrame(mc, k - 1, t, mvec);
                FrameGenDiag.noteSyntheticT(t);
                FrameGenDiag.onSyntheticFrame(t, mvec);
                if (passStart != 0L) {
                    FrameGenDiag.onPerfSynthetic((double)(System.nanoTime() - passStart) / 1.0E9);
                }
                ++this.syntheticFrames;
            }
            if (this.syntheticFrames == (long)count) {
                PFG.LOGGER.info("PFG: first synthetic frame sequence rendered ({}x{}, {} per real frame)", new Object[]{this.worldW, this.worldH, count});
            }
        }
        catch (Throwable t) {
            this.disable("rendering the synthetic frame failed", t);
            this.inactiveReason = this.disableReason;
        }
    }

    public void disable(String reason, Throwable error) {
        this.disabledForSession = true;
        this.disableReason = reason + (String)(error != null ? ": " + String.valueOf(error) : "");
        this.syntheticPending = false;
        this.depthCaptured = false;
        PFG.LOGGER.error("PFG: {} - frame generation is disabled for the rest of this session", (Object)reason, (Object)error);
    }

    public String statusLine() {
        if (this.disabledForSession) {
            return this.disableReason;
        }
        return this.inactiveReason;
    }

    public boolean isDisabledForSession() {
        return this.disabledForSession;
    }

    private static boolean minimized(Minecraft mc) {
        return GLFW.glfwGetWindowAttrib((long)mc.getWindow().getWindow(), (int)131074) != 0;
    }

    int parityForDiag() {
        return this.captureParity;
    }

    GlTarget worldSnapshotForDiag() {
        return this.worldSnapshots[this.captureParity];
    }

    GlTarget hudSnapshotForDiag() {
        return this.hudSnapshots[this.captureParity];
    }

    GlTarget depthSnapshotForDiag() {
        return this.depthSnapshots[this.captureParity];
    }

    GlTarget handDepthSnapshotForDiag() {
        return this.handDepthSnapshots[this.captureParity];
    }

    private GlTarget currentMvTarget() {
        return this.mvTargets[this.captureParity];
    }

    GlTarget mvTextureForDiag() {
        return this.currentMvTarget();
    }

    GlTarget otherWorldSnapshotForDiag() {
        return this.worldSnapshots[1 - this.captureParity];
    }

    int captureSlotForDiag() {
        return this.captureParity;
    }

    int lastSrcSlotForDiag() {
        return this.lastSrcSlot;
    }

    GlTarget syntheticTargetForDiag() {
        return this.syntheticTarget;
    }

    private boolean captureCameraState(Minecraft mc) {
        Matrix4f projection = RenderSystem.getProjectionMatrix();
        Camera camera = mc.gameRenderer.getMainCamera();
        if (projection == null || camera == null) {
            throw new IllegalStateException("camera state not available");
        }
        Quaternionf conj = new Quaternionf((Quaternionfc)camera.rotation()).conjugate();
        Matrix4f newViewRotation = new Matrix4f().rotation((Quaternionfc)conj);
        Matrix4f newProjection = new Matrix4f((Matrix4fc)projection);
        Vec3 pos = camera.getPosition();
        double newX = pos.x;
        double newY = pos.y;
        double newZ = pos.z;
        if (!newViewRotation.isFinite() || !newProjection.isFinite() || !Double.isFinite(newX) || !Double.isFinite(newY) || !Double.isFinite(newZ) || Math.abs(newProjection.m00() - 1.0f) < 1.0E-6f && Math.abs(newProjection.m11() - 1.0f) < 1.0E-6f && Math.abs(newProjection.m22() - 1.0f) < 1.0E-6f) {
            return false;
        }
        this.prevProjection.set((Matrix4fc)this.currProjection);
        this.prevViewRotation.set((Matrix4fc)this.currViewRotation);
        this.prevPosX = this.currPosX;
        this.prevPosY = this.currPosY;
        this.prevPosZ = this.currPosZ;
        this.currViewRotation.set((Matrix4fc)newViewRotation);
        this.currProjection.set((Matrix4fc)newProjection);
        this.currPosX = newX;
        this.currPosY = newY;
        this.currPosZ = newZ;
        if (FrameGenDiag.active()) {
            double[] diagPos = new double[]{this.currPosX, this.currPosY, this.currPosZ};
            FrameGenDiag.freezeCapturedCameraIfNeeded(this.currViewRotation, this.currProjection, diagPos);
            FrameGenDiag.spinCapturedCameraIfNeeded(this.currViewRotation);
            this.currPosX = diagPos[0];
            this.currPosY = diagPos[1];
            this.currPosZ = diagPos[2];
        }
        if (this.hasCameraDelta) {
            this.rotDelta.set((Matrix4fc)this.currViewRotation).mul((Matrix4fc)new Matrix4f((Matrix4fc)this.prevViewRotation).invert());
            this.camDeltaX = this.currPosX - this.prevPosX;
            this.camDeltaY = this.currPosY - this.prevPosY;
            this.camDeltaZ = this.currPosZ - this.prevPosZ;
        } else {
            this.rotDelta.identity();
            this.camDeltaX = 0.0;
            this.camDeltaY = 0.0;
            this.camDeltaZ = 0.0;
        }
        this.hasPrevCamera = this.hasCameraDelta;
        this.hasCameraDelta = true;
        long now = System.nanoTime();
        if (this.lastCaptureNanos != 0L) {
            double measured = (double)(now - this.lastCaptureNanos) / 1.0E9;
            this.realFrameSeconds = Mth.clamp((double)measured, (double)0.001, (double)1.0);
        }
        this.lastCaptureNanos = now;
        return true;
    }

    private void copyDepthSnapshot(Minecraft mc) {
        if (FsrUpscaler.INSTANCE.fsrFrameActive() && FsrUpscaler.INSTANCE.sceneRenderTarget() != null) {
            this.ensureDepthResources(FsrUpscaler.INSTANCE.sceneRenderTarget().viewWidth, FsrUpscaler.INSTANCE.sceneRenderTarget().viewHeight);
            DepthTextureTarget scene = FsrUpscaler.INSTANCE.sceneRenderTarget();
            GlPostCore.blitDepth(scene.frameBufferId, this.depthSnapshots[this.captureParity].fbo(), this.depthW, this.depthH);
            this.depthSnapshotReady[this.captureParity] = true;
            FrameGenDiag.probeDepthRaw(scene.frameBufferId, this.depthW, this.depthH, "scene");
            FrameGenDiag.probeDepth(this.depthSnapshots[this.captureParity], "slot" + this.captureParity);
            return;
        }
        RenderTarget depthOwner = mc.getMainRenderTarget();
        if (depthOwner == null || depthOwner.getDepthTextureId() == 0) {
            throw new IllegalStateException("no depth attachment to copy");
        }
        this.ensureDepthResources(depthOwner.viewWidth, depthOwner.viewHeight);
        GlPostCore.blitDepth(depthOwner.frameBufferId, this.depthSnapshots[this.captureParity].fbo(), this.depthW, this.depthH);
        this.depthSnapshotReady[this.captureParity] = true;
    }

    private void captureWorldSnapshot(Minecraft mc) {
        RenderTarget main = mc.getMainRenderTarget();
        if (main == null) {
            throw new IllegalStateException("main render target missing");
        }
        this.ensureWorldSnapshot(main.viewWidth, main.viewHeight);
        if (FsrUpscaler.INSTANCE.fsrFrameActive() && FsrUpscaler.INSTANCE.sceneRenderTarget() != null && FsrUpscaler.INSTANCE.sceneRenderTarget().viewWidth == this.worldW) {
            this.copyMainColorInto((RenderTarget)FsrUpscaler.INSTANCE.sceneRenderTarget(), this.worldSnapshots[this.captureParity], FsrUpscaler.INSTANCE.sceneRenderTarget().viewWidth, FsrUpscaler.INSTANCE.sceneRenderTarget().viewHeight);
        } else {
            this.copyMainColorInto(main, this.worldSnapshots[this.captureParity], main.viewWidth, main.viewHeight);
        }
        this.worldSnapshotReady[this.captureParity] = true;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private void copyMainColorInto(RenderTarget src, GlTarget dst, int w, int h) {
        int tempFbo = GlPostCore.tempColorFbo(src.getColorTextureId());
        try {
            GlPostCore.blitColor(tempFbo, dst.fbo(), Math.min(w, dst.width()), Math.min(h, dst.height()));
        }
        finally {
            GlPostCore.releaseTempFbo(tempFbo);
        }
    }

    private void captureHandDepthMask(Minecraft mc) {
        RenderTarget depthOwner = mc.getMainRenderTarget();
        if (depthOwner == null || depthOwner.getDepthTextureId() == 0) {
            throw new IllegalStateException("no depth to read the hand mask from");
        }
        if (this.handDepthSnapshots[this.captureParity] == null || this.handDepthW != depthOwner.viewWidth || this.handDepthH != depthOwner.viewHeight) {
            this.closeHandDepthSlots();
            for (int i = 0; i < this.handDepthSnapshots.length; ++i) {
                this.handDepthSnapshots[i] = new GlTarget("PFG FG HandDepth", depthOwner.viewWidth, depthOwner.viewHeight, true);
            }
            this.handDepthW = depthOwner.viewWidth;
            this.handDepthH = depthOwner.viewHeight;
        }
        GlPostCore.blitDepth(depthOwner.frameBufferId, this.handDepthSnapshots[this.captureParity].fbo(), this.handDepthW, this.handDepthH);
        this.handDepthSnapshotReady[this.captureParity] = true;
    }

    private void closeHandDepthSlots() {
        for (int i = 0; i < this.handDepthSnapshots.length; ++i) {
            if (this.handDepthSnapshots[i] == null) continue;
            this.handDepthSnapshots[i].destroy();
            this.handDepthSnapshots[i] = null;
            this.handDepthSnapshotReady[i] = false;
        }
    }

    private void captureHudSnapshot(Minecraft mc) {
        FrameGenDiag.probeMainTargetAtHudCapture(mc);
        RenderTarget main = mc.getMainRenderTarget();
        if (main == null) {
            throw new IllegalStateException("main render target missing");
        }
        this.ensureHudSnapshot(main.viewWidth, main.viewHeight);
        this.copyMainColorInto(main, this.hudSnapshots[this.captureParity], main.viewWidth, main.viewHeight);
        this.hudSnapshotReady[this.captureParity] = true;
    }

    private void ensureWorldSnapshot(int w, int h) {
        if (w <= 0 || h <= 0) {
            throw new IllegalStateException("main target has no size: " + w + "x" + h);
        }
        if (this.worldSnapshots[this.captureParity] == null || this.worldW != w || this.worldH != h) {
            Arrays.fill(this.worldSnapshotReady, false);
            for (int i = 0; i < this.worldSnapshots.length; ++i) {
                if (this.worldSnapshots[i] != null) {
                    this.worldSnapshots[i].destroy();
                }
                this.worldSnapshots[i] = new GlTarget("PFG FG World", w, h, false);
            }
            this.worldW = w;
            this.worldH = h;
        }
    }

    private void ensureHudSnapshot(int w, int h) {
        if (w <= 0 || h <= 0) {
            throw new IllegalStateException("main target has no size: " + w + "x" + h);
        }
        if (this.hudSnapshots[this.captureParity] == null || this.hudW != w || this.hudH != h) {
            Arrays.fill(this.hudSnapshotReady, false);
            for (int i = 0; i < this.hudSnapshots.length; ++i) {
                if (this.hudSnapshots[i] != null) {
                    this.hudSnapshots[i].destroy();
                }
                this.hudSnapshots[i] = new GlTarget("PFG FG Hud", w, h, false);
            }
            this.hudW = w;
            this.hudH = h;
        }
    }

    private void ensureDepthResources(int w, int h) {
        if (w <= 0 || h <= 0) {
            throw new IllegalStateException("depth owner has no size: " + w + "x" + h);
        }
        if (this.depthSnapshots[this.captureParity] == null || this.depthW != w || this.depthH != h) {
            int i;
            Arrays.fill(this.depthSnapshotReady, false);
            for (i = 0; i < this.depthSnapshots.length; ++i) {
                if (this.depthSnapshots[i] != null) {
                    this.depthSnapshots[i].destroy();
                }
                this.depthSnapshots[i] = new GlTarget("PFG FG Depth", w, h, true);
            }
            for (i = 0; i < this.mvTargets.length; ++i) {
                if (this.mvTargets[i] == null) continue;
                this.mvTargets[i].destroy();
                this.mvTargets[i] = null;
            }
            this.depthW = w;
            this.depthH = h;
        }
    }

    private Matrix4f interpolatedVp(float t) {
        Quaternionf deltaQuat = this.rotDelta.getNormalizedRotation(new Quaternionf());
        Quaternionf quat = new Quaternionf().slerp((Quaternionfc)deltaQuat, t);
        Matrix4f rotation = new Matrix4f().rotation((Quaternionfc)quat).mul((Matrix4fc)this.prevViewRotation);
        double px = this.prevPosX + this.camDeltaX * (double)t;
        double py = this.prevPosY + this.camDeltaY * (double)t;
        double pz = this.prevPosZ + this.camDeltaZ * (double)t;
        if (SHADER_PIPELINE) {
            px = this.prevPosX;
            py = this.prevPosY;
            pz = this.prevPosZ;
        }
        return new Matrix4f((Matrix4fc)this.prevProjection).mul((Matrix4fc)rotation).translate((float)(-px), (float)(-py), (float)(-pz));
    }

    private Matrix4f anchoredVp(float t) {
        return this.interpolatedVp(t);
    }

    private void renderMotionVectorPass() {
        Matrix4f vpCaptured = this.interpolatedVp(0.0f);
        Matrix4f vpFinal = this.interpolatedVp(1.0f);
        if (bakeLogCount < 3 && Boolean.getBoolean("pfg.bakeLog")) {
            PFG.LOGGER.info("PFG BAKE #{}: capt=\n{}\nfinal=\n{}\nrotDelta=\n{}\nprevVR=\n{}\ncurrVR=\n{}", new Object[]{++bakeLogCount, vpCaptured, vpFinal, this.rotDelta, this.prevViewRotation, this.currViewRotation});
        }
        GlPostCore core = GlPostCore.get();
        Matrix4f invFinal = new Matrix4f((Matrix4fc)vpFinal).invert();
        core.uploadUbo(new float[]{invFinal.m00(), invFinal.m01(), invFinal.m02(), invFinal.m03(), invFinal.m10(), invFinal.m11(), invFinal.m12(), invFinal.m13(), invFinal.m20(), invFinal.m21(), invFinal.m22(), invFinal.m23(), invFinal.m30(), invFinal.m31(), invFinal.m32(), invFinal.m33(), vpCaptured.m00(), vpCaptured.m01(), vpCaptured.m02(), vpCaptured.m03(), vpCaptured.m10(), vpCaptured.m11(), vpCaptured.m12(), vpCaptured.m13(), vpCaptured.m20(), vpCaptured.m21(), vpCaptured.m22(), vpCaptured.m23(), vpCaptured.m30(), vpCaptured.m31(), vpCaptured.m32(), vpCaptured.m33()});
        if (this.mvTargets[this.captureParity] == null || this.mvTargets[this.captureParity].width() != this.depthW || this.mvTargets[this.captureParity].height() != this.depthH) {
            if (this.mvTargets[this.captureParity] != null) {
                this.mvTargets[this.captureParity].destroy();
            }
            this.mvTargets[this.captureParity] = new GlTarget("PFG MV", this.depthW, this.depthH, false);
        }
        GlTarget mvTarget = this.mvTargets[this.captureParity];
        int mvec = core.program("fg_mvec");
        core.runPass(mvec, mvTarget.fbo(), this.depthW, this.depthH, new String[]{"DepthSampler"}, new int[]{this.depthSnapshots[this.captureParity].depthTexture()}, false);
        FrameGenDiag.probeMvTexture(mvTarget, this.captureParity);
    }

    private void renderSyntheticFrame(Minecraft mc, int index, float t, boolean mvec) {
        int[] nArray;
        String[] stringArray;
        int srcSlot;
        GlPostCore core = GlPostCore.get();
        this.lastSrcSlot = srcSlot = 1 - this.captureParity;
        if (mvec) {
            this.warpParams[index] = new float[]{t, 0.0f, 0.0f, 0.0f};
        } else {
            Matrix4f vpSource = this.anchoredVp(0.0f);
            Matrix4f reproject = vpSource.mul((Matrix4fc)new Matrix4f((Matrix4fc)this.anchoredVp(t)).invert(), new Matrix4f());
            this.warpParams[index] = new float[]{reproject.m00(), reproject.m01(), reproject.m02(), reproject.m03(), reproject.m10(), reproject.m11(), reproject.m12(), reproject.m13(), reproject.m20(), reproject.m21(), reproject.m22(), reproject.m23(), reproject.m30(), reproject.m31(), reproject.m32(), reproject.m33()};
        }
        core.uploadUbo(this.warpParams[index]);
        if (this.syntheticTarget == null || this.syntheticTarget.width() != this.worldW || this.syntheticTarget.height() != this.worldH) {
            if (this.syntheticTarget != null) {
                this.syntheticTarget.destroy();
            }
            this.syntheticTarget = new GlTarget("PFG Synthetic", this.worldW, this.worldH, false);
        }
        int program = core.program(mvec ? "fg_warp_mv" : "fg_warp");
        if (mvec) {
            String[] stringArray2 = new String[7];
            stringArray2[0] = "InSampler";
            stringArray2[1] = "HudSampler";
            stringArray2[2] = "PrevHudSampler";
            stringArray2[3] = "WorldDstSampler";
            stringArray2[4] = "HandDepthSampler";
            stringArray2[5] = "CurrentHandDepthSampler";
            stringArray = stringArray2;
            stringArray2[6] = "MvSampler";
        } else {
            String[] stringArray3 = new String[6];
            stringArray3[0] = "InSampler";
            stringArray3[1] = "HudSampler";
            stringArray3[2] = "PrevHudSampler";
            stringArray3[3] = "WorldDstSampler";
            stringArray3[4] = "HandDepthSampler";
            stringArray = stringArray3;
            stringArray3[5] = "DepthSampler";
        }
        String[] samplers = stringArray;
        if (mvec) {
            int[] nArray2 = new int[7];
            nArray2[0] = this.worldSnapshots[srcSlot].colorTexture();
            nArray2[1] = this.hudSnapshots[srcSlot].colorTexture();
            nArray2[2] = this.hudSnapshots[1 - srcSlot].colorTexture();
            nArray2[3] = this.worldSnapshots[1 - srcSlot].colorTexture();
            nArray2[4] = this.handDepthSnapshots[srcSlot].depthTexture();
            nArray2[5] = this.handDepthSnapshots[1 - srcSlot].depthTexture();
            nArray = nArray2;
            nArray2[6] = this.currentMvTarget().colorTexture();
        } else {
            int[] nArray3 = new int[6];
            nArray3[0] = this.worldSnapshots[srcSlot].colorTexture();
            nArray3[1] = this.hudSnapshots[srcSlot].colorTexture();
            nArray3[2] = this.hudSnapshots[1 - srcSlot].colorTexture();
            nArray3[3] = this.worldSnapshots[1 - srcSlot].colorTexture();
            nArray3[4] = this.handDepthSnapshots[srcSlot].depthTexture();
            nArray = nArray3;
            nArray3[5] = this.depthSnapshots[srcSlot].depthTexture();
        }
        int[] textures = nArray;
        core.runPass(program, this.syntheticTarget.fbo(), this.worldW, this.worldH, samplers, textures, false);
        this.present(mc, core);
    }

    private void present(Minecraft mc, GlPostCore core) {
        int windowW = mc.getWindow().getWidth();
        int windowH = mc.getWindow().getHeight();
        int blit = core.program("pfg_present");
        core.runPass(blit, 0, windowW, windowH, new String[]{"InSampler"}, new int[]{this.syntheticTarget.colorTexture()}, true);
        mc.getWindow().updateDisplay();
    }
}

