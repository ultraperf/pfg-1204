package com.pfg.mixin;

import com.pfg.PFG;
import com.pfg.client.render.FrameGen;
import com.pfg.client.render.FsrUpscaler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={GameRenderer.class})
public abstract class GameRendererMixin {
    @Inject(method={"renderLevel"}, at={@At(value="HEAD")})
    private void pfg$renderLevelHead(float partialTicks, long finishTimeNano, PoseStack poseStack, CallbackInfo ci) {
        try {
            FsrUpscaler.INSTANCE.beginFrame(Minecraft.getInstance());
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG: error before level render, disabling FSR", t);
            FsrUpscaler.INSTANCE.disable("error before level render", t);
        }
    }

    @Inject(method={"renderLevel"}, at={@At(value="TAIL")})
    private void pfg$renderLevelTail(float partialTicks, long finishTimeNano, PoseStack poseStack, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        try {
            FsrUpscaler.INSTANCE.endFrame(mc);
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG: error after level render, disabling FSR", t);
            FsrUpscaler.INSTANCE.disable("error after level render", t);
        }
        try {
            FrameGen.INSTANCE.onRenderLevelEnd(mc);
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG: error in frame-generation capture", t);
            FrameGen.INSTANCE.disable("error in frame-generation capture", t);
        }
    }
}

