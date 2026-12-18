package com.xiaofang404.mod00002.mixin;

import com.xiaofang404.mod00002.dice.DiceServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class PortalTransferMixin {
    @Inject(method="teleport",at=@At("HEAD"),cancellable=true)
    private void mod00002$beforeTransfer(TeleportTransition transition, CallbackInfoReturnable<?> result) {
        if (DiceServer.beforePortal((ServerPlayer)(Object)this,transition)) result.setReturnValue(null);
    }
}
