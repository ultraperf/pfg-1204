package com.pfg.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value={Minecraft.class})
public interface MinecraftAccessorMixin {
    @Accessor(value="mainRenderTarget")
    @Mutable
    public void pfg$setMainRenderTarget(RenderTarget var1);
}

