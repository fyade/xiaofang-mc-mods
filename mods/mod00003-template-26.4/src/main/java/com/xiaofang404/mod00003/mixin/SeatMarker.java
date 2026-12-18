package com.xiaofang404.mod00003.mixin;

import net.minecraft.world.entity.decoration.ArmorStand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ArmorStand.class)
public interface SeatMarker {
    @Invoker("setMarker") void mod00003$marker(boolean marker);
}
