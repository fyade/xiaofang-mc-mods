package com.xiaofang404.mod00003.mixin;

import com.xiaofang404.mod00003.BucketExtras;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class BucketTickMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void mod00003$tick(CallbackInfo ci) {
        BucketExtras.tick((Player)(Object)this);
    }
}
