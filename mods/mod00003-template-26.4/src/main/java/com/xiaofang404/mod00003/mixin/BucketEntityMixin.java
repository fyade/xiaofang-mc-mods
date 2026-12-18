package com.xiaofang404.mod00003.mixin;

import com.xiaofang404.mod00003.BucketActions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class BucketEntityMixin {
    @Inject(method = "interactOn", at = @At("HEAD"), cancellable = true)
    private void mod00003$pack(Entity target, InteractionHand hand, Vec3 point,
                               CallbackInfoReturnable<InteractionResult> callback) {
        InteractionResult result = BucketActions.onEntity((Player)(Object)this, target, hand);
        if (result != InteractionResult.PASS) callback.setReturnValue(result);
    }
}
