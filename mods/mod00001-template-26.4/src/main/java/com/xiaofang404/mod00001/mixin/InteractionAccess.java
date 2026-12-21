package com.xiaofang404.mod00001.mixin;

import net.minecraft.world.entity.Interaction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Interaction.class)
public interface InteractionAccess {
    @Invoker("setWidth")
    void mod00001$setWidth(float width);

    @Invoker("setHeight")
    void mod00001$setHeight(float height);
}
