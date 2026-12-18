package com.xiaofang404.mod00003.mixin;

import com.xiaofang404.mod00003.Relay;
import com.xiaofang404.mod00003.RelayAccess;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Item.class)
abstract class RelayChargeMixin {
    @Inject(method = "getUseDuration", at = @At("HEAD"), cancellable = true)
    private void mod00003$duration(ItemStack stack, LivingEntity owner, CallbackInfoReturnable<Integer> cir) {
        if (stack.getItem() == Items.BUCKET && owner instanceof Player player && RelayAccess.pose(player) > 0)
            cir.setReturnValue(Relay.DURATION);
    }

    @Inject(method = "releaseUsing", at = @At("HEAD"), cancellable = true)
    private void mod00003$pour(ItemStack stack, Level level, LivingEntity owner, int remaining,
                               CallbackInfoReturnable<Boolean> cir) {
        if (stack.getItem() != Items.BUCKET || !(owner instanceof Player player) || RelayAccess.pose(player) <= 0) return;
        if (player instanceof ServerPlayer server) RelayAccess.of(server).pour(server, stack, Relay.DURATION - remaining);
        cir.setReturnValue(true);
    }
}
