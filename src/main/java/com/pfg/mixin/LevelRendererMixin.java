package com.pfg.mixin;

import com.pfg.PFG;
import com.pfg.client.render.FrameGen;
import com.pfg.client.render.FsrUpscaler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value={LevelRenderer.class})
public abstract class LevelRendererMixin {
    @Inject(method={"shouldShowEntityOutlines"}, at={@At(value="HEAD")}, cancellable=true, require=0)
    private void pfg$suppressOutlinesDuringFsr(CallbackInfoReturnable<Boolean> cir) {
        if (FsrUpscaler.INSTANCE.fsrFrameActive()) {
            cir.setReturnValue((Object)false);
        }
    }

    @Inject(method={"renderLevel"}, at={@At(value="TAIL")}, require=0)
    private void pfg$levelRenderTail(CallbackInfo ci) {
        try {
            FrameGen.INSTANCE.onWorldRenderEnd(Minecraft.getInstance());
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG: error in frame-generation depth capture", t);
            FrameGen.INSTANCE.disable("error in frame-generation depth capture", t);
        }
    }
}

