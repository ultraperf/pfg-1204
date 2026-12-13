package com.pfg.client.render;

import com.pfg.PFG;
import com.pfg.client.render.FrameGenDiag;
import com.pfg.client.render.gl.DepthTextureTarget;
import com.pfg.client.render.gl.GlPostCore;
import com.pfg.config.PFGConfig;
import com.pfg.mixin.MinecraftAccessorMixin;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.pipeline.TextureTarget;
import org.lwjgl.opengl.GL11;

public final class FsrUpscaler {
    public static final FsrUpscaler INSTANCE = new FsrUpscaler();
    private DepthTextureTarget sceneTarget;
    private RenderTarget easuTarget;
    private GlPostCore core;
    private RenderTarget realMainTarget;
    private int lastSceneW = -1;
    private int lastSceneH = -1;
    private int lastOutW = -1;
    private int lastOutH = -1;
    private int curSceneW;
    private int curSceneH;
    private int curOutW;
    private int curOutH;
    private boolean swapActive;
    private boolean compositeDone;
    private String lastInactiveReason;
    private boolean disabledForSession;
    private String sessionDisableReason;
    private boolean loggedGpuInfo;
    private String gpuDescription;
    private long framesComposited;

    private FsrUpscaler() {
    }

    public void beginFrame(Minecraft mc) {
        this.swapActive = false;
        this.compositeDone = false;
        if (this.disabledForSession) {
            this.lastInactiveReason = this.sessionDisableReason;
            return;
        }
        if (!PFGConfig.enabled()) {
            this.lastInactiveReason = "off in config";
            return;
        }
        int outW = mc.getWindow().getWidth();
        int outH = mc.getWindow().getHeight();
        if (outW <= 0 || outH <= 0 || mc.level == null) {
            this.lastInactiveReason = "no world or window";
            return;
        }
        int sceneW = PFGConfig.nativeWidth(outW, outH);
        int sceneH = PFGConfig.nativeHeight(outW, outH);
        if (sceneW >= outW && sceneH >= outH) {
            this.lastInactiveReason = "internal resolution >= window resolution (nothing to upscale)";
            return;
        }
        try {
            this.ensureTargets(outW, outH, sceneW, sceneH);
        }
        catch (Throwable t) {
            this.disable("creating FSR render targets failed", t);
            this.lastInactiveReason = this.sessionDisableReason;
            return;
        }
        try {
            this.sceneTarget.clear(false);
        }
        catch (Throwable t) {
            this.disable("clearing the FSR scene target failed", t);
            this.lastInactiveReason = this.sessionDisableReason;
            return;
        }
        this.curSceneW = sceneW;
        this.curSceneH = sceneH;
        RenderTarget main = mc.getMainRenderTarget();
        this.curOutW = main != null ? main.viewWidth : outW;
        this.curOutH = main != null ? main.viewHeight : outH;
        this.lastInactiveReason = null;
        this.realMainTarget = main;
        ((MinecraftAccessorMixin)mc).pfg$setMainRenderTarget((RenderTarget)this.sceneTarget);
        this.sceneTarget.bindWrite(true);
        this.swapActive = true;
    }

    public boolean endFrame(Minecraft mc) {
        if (!this.swapActive) {
            return false;
        }
        this.swapActive = false;
        RenderTarget main = this.realMainTarget;
        this.realMainTarget = null;
        boolean composited = false;
        try {
            ((MinecraftAccessorMixin)mc).pfg$setMainRenderTarget(main);
            if (main != null) {
                main.bindWrite(true);
                this.composite(main);
                this.compositeDone = true;
                ++this.framesComposited;
                composited = true;
                FrameGenDiag.probeComposite(main, this.sceneTarget);
            }
        }
        catch (Throwable t) {
            this.disable("FSR composite failed", t);
        }
        return composited;
    }

    public void disable(String reason, Throwable error) {
        this.disabledForSession = true;
        this.sessionDisableReason = reason + (String)(error != null ? ": " + String.valueOf(error) : "");
        this.swapActive = false;
        this.compositeDone = false;
        this.realMainTarget = null;
        PFG.LOGGER.error("PFG: {} - FSR is disabled for the rest of this session (vanilla rendering continues)", (Object)reason, (Object)error);
    }

    public boolean fsrFrameActive() {
        return this.swapActive || this.compositeDone;
    }

    public boolean isActive() {
        return !this.disabledForSession && PFGConfig.enabled() && this.lastInactiveReason == null;
    }

    public String statusLine() {
        if (this.disabledForSession) {
            return "DISABLED - " + this.sessionDisableReason;
        }
        if (!PFGConfig.enabled()) {
            return null;
        }
        if (this.lastInactiveReason != null) {
            return "INACTIVE - " + this.lastInactiveReason;
        }
        return this.curSceneW + "x" + this.curSceneH + " -> " + this.curOutW + "x" + this.curOutH + " (" + Math.round(100.0 * (double)this.curSceneW / (double)Math.max(1, this.curOutW)) + "%)";
    }

    public long framesComposited() {
        return this.framesComposited;
    }

    public DepthTextureTarget sceneRenderTarget() {
        return this.sceneTarget;
    }

    public boolean isDisabledForSession() {
        return this.disabledForSession;
    }

    public String gpuDescription() {
        return this.gpuDescription;
    }

    private void ensureTargets(int outW, int outH, int sceneW, int sceneH) {
        if (this.core == null) {
            this.core = GlPostCore.get();
        }
        if (this.sceneTarget == null) {
            this.sceneTarget = new DepthTextureTarget(sceneW, sceneH, true);
            this.easuTarget = new TextureTarget(outW, outH, false, false);
            this.logGpuInfo();
        } else if (this.lastSceneW != sceneW || this.lastSceneH != sceneH || this.lastOutW != outW || this.lastOutH != outH) {
            this.sceneTarget.resize(sceneW, sceneH, false);
            this.easuTarget.resize(outW, outH, false);
        }
        this.lastSceneW = sceneW;
        this.lastSceneH = sceneH;
        this.lastOutW = outW;
        this.lastOutH = outH;
    }

    private void logGpuInfo() {
        if (this.loggedGpuInfo) {
            return;
        }
        this.loggedGpuInfo = true;
        try {
            this.gpuDescription = GL11.glGetString((int)7936) + " / " + GL11.glGetString((int)7937) + " (" + GL11.glGetString((int)7938) + ")";
            PFG.LOGGER.info("PFG: FSR1 pipeline active on GPU: {}", (Object)this.gpuDescription);
        }
        catch (Throwable ignored) {
            this.gpuDescription = "<unknown>";
        }
    }

    private void composite(RenderTarget main) {
        boolean sharpen;
        this.uploadEasuUbo(this.curSceneW, this.curSceneH, this.curOutW, this.curOutH);
        int easu = this.core.program("fsr_easu");
        boolean bl = sharpen = PFGConfig.rcasSharpening() > 0.0;
        if (sharpen) {
            this.uploadRcasUbo();
            this.core.runPass(easu, this.easuTarget.frameBufferId, this.easuTarget.viewWidth, this.easuTarget.viewHeight, new String[]{"InSampler"}, new int[]{this.sceneTarget.getColorTextureId()}, true);
            int rcas = this.core.program("fsr_rcas");
            this.core.runPass(rcas, main.frameBufferId, main.viewWidth, main.viewHeight, new String[]{"InSampler"}, new int[]{this.easuTarget.getColorTextureId()}, false);
        } else {
            this.core.runPass(easu, main.frameBufferId, main.viewWidth, main.viewHeight, new String[]{"InSampler"}, new int[]{this.sceneTarget.getColorTextureId()}, true);
        }
        GL11.glFinish();
    }

    private void uploadEasuUbo(int sceneW, int sceneH, int outW, int outH) {
        float rcpOutW = 1.0f / (float)outW;
        float rcpOutH = 1.0f / (float)outH;
        this.core.uploadUbo(new float[]{(float)sceneW * rcpOutW, (float)sceneH * rcpOutH, 0.5f * (float)sceneW * rcpOutW - 0.5f, 0.5f * (float)sceneH * rcpOutH - 0.5f, sceneW, sceneH, 0.0f, 0.0f, outW, outH, 0.0f, 0.0f});
    }

    private void uploadRcasUbo() {
        float stops = (float)((100.0 - PFGConfig.rcasSharpening()) / 100.0 * 2.0);
        this.core.uploadUbo(new float[]{stops, 0.0f, 0.0f, 0.0f});
    }
}

