package com.xiaofang404.mod00002.mixin;

import com.mojang.math.Transformation;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.class)
public interface DisplayAccess {
    @Invoker("setTransformation") void diceTransform(Transformation value);
    @Invoker("setTransformationInterpolationDelay") void diceDelay(int ticks);
    @Invoker("setTransformationInterpolationDuration") void diceDuration(int ticks);
    @Invoker("setPosRotInterpolationDuration") void diceTravel(int ticks);
}
