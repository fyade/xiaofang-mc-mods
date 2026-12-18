package com.xiaofang404.mod00003.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.xiaofang404.mod00003.Relay;
import com.xiaofang404.mod00003.RelayAccess;
import com.xiaofang404.mod00003.RelayVisuals;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
abstract class RelayAvatarMixin {
    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true)
    private void mod00003$hide(AvatarRenderState state, PoseStack pose, SubmitNodeCollector collector,
                               CameraRenderState camera, CallbackInfo ci) {
        var player = RelayVisuals.player(state);
        if (player != null && RelayAccess.pose(player) == Relay.PACKED) ci.cancel();
    }

    @Inject(method = "setupRotations(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;FF)V",
            at = @At("TAIL"))
    private void mod00003$roll(AvatarRenderState state, PoseStack pose, float yaw, float scale, CallbackInfo ci) {
        var player = RelayVisuals.player(state);
        if (player == null || RelayAccess.pose(player) >= Relay.PACKED) return;
        float time = ((-RelayAccess.pose(player) - 2) & 255) + state.partialTick;
        pose.translate(0, .9f, 0);
        pose.rotateDegrees(Axis.XP, -time * 23);
        pose.rotateDegrees(Axis.ZP, (float)Math.sin(time * .42) * 14);
        pose.translate(0, -.9f, 0);
    }
}
