package com.xiaofang404.mod00003.mixin;

import com.xiaofang404.mod00003.UniversalEffects;
import net.minecraft.advancements.triggers.PlayerInteractTrigger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerInteractTrigger.class)
abstract class PlayerInteractTriggerMixin {
    @Inject(method = "trigger", at = @At("RETURN"))
    private void mod00003$afterInteraction(ServerPlayer player, ItemStack used, Entity target, CallbackInfo ci) {
        UniversalEffects.interacted(player, used, target);
    }
}
