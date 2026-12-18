package com.xiaofang404.mod00003.mixin;

import com.xiaofang404.mod00003.Relay;
import com.xiaofang404.mod00003.RelayAccess;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class RelayPlayerMixin implements RelayAccess {
    @Unique private static final EntityDataAccessor<Integer> MOD00003_POSE =
            SynchedEntityData.defineId(Player.class, EntityDataSerializers.INT);
    @Unique private final Relay mod00003$state = new Relay();

    @Inject(method = "defineSynchedData", at = @At("TAIL"))
    private void mod00003$define(SynchedEntityData.Builder builder, CallbackInfo ci) {
        builder.define(MOD00003_POSE, 0);
    }

    public Relay mod00003$relay() { return mod00003$state; }
    public int mod00003$pose() { return ((Player)(Object)this).getEntityData().get(MOD00003_POSE); }
    public void mod00003$pose(int pose) { ((Player)(Object)this).getEntityData().set(MOD00003_POSE, pose); }

    @Inject(method = "tick", at = @At("TAIL"))
    private void mod00003$step(CallbackInfo ci) {
        Player owner = (Player)(Object)this;
        if (owner instanceof ServerPlayer player) mod00003$state.tick(player);
        else if (owner.isLocalPlayer() && mod00003$pose() < Relay.PACKED) Relay.glide(owner, mod00003$pose());
    }

    @Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
    private void mod00003$escape(CallbackInfoReturnable<Boolean> cir) {
        if (mod00003$pose() == Relay.PACKED) cir.setReturnValue(false);
    }

    @Inject(method = "causeFallDamage", at = @At("HEAD"), cancellable = true)
    private void mod00003$splash(double distance, float multiplier, DamageSource source,
                                 CallbackInfoReturnable<Boolean> cir) {
        if (mod00003$pose() < Relay.PACKED) cir.setReturnValue(false);
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void mod00003$leave(Entity.RemovalReason reason, CallbackInfo ci) {
        if ((Object)this instanceof ServerPlayer player) mod00003$state.reset(player);
    }
}
