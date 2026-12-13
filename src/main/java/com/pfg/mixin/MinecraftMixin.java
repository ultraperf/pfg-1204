package com.pfg.mixin;

import com.pfg.PFG;
import com.pfg.client.render.FrameGen;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={Minecraft.class})
public abstract class MinecraftMixin {
    @Inject(method={"runTick"}, at={@At(value="INVOKE", target="Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen(II)V")})
    private void pfg$prePresent(boolean renderLevel, CallbackInfo ci) {
        try {
            FrameGen.INSTANCE.onPrePresent(Minecraft.getInstance());
        }
        catch (Throwable t) {
            PFG.LOGGER.error("PFG: error in the synthetic frame, disabling frame generation", t);
            FrameGen.INSTANCE.disable("error in the synthetic frame", t);
        }
    }
}

