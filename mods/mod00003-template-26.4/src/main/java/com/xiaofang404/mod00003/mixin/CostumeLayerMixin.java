package com.xiaofang404.mod00003.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.xiaofang404.mod00003.BucketFrames;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CustomHeadLayer.class)
abstract class CostumeLayerMixin {
    // Use the body transform so looking up does not swing the whole bucket over the player's head.
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;FF)V",
            at = @At("HEAD"), cancellable = true)
    private void mod00003$body(PoseStack pose, SubmitNodeCollector output, int light,
                                LivingEntityRenderState state, float yaw, float pitch, CallbackInfo ci) {
        if (!BucketFrames.COSTUMES.contains(state.headItem) || state.headItem.isEmpty()) return;
        pose.pushPose();
        CustomHeadLayer.translateToHead(pose, CustomHeadLayer.Transforms.DEFAULT);
        state.headItem.submit(pose, output, light, OverlayTexture.NO_OVERLAY, state.outlineColor);
        pose.popPose();
        ci.cancel();
    }
}
