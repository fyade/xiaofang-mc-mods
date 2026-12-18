package com.xiaofang404.mod00003.mixin;

import com.xiaofang404.mod00003.RelayAccess;
import com.xiaofang404.mod00003.RelayVisuals;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
abstract class RelayArmsMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
    private void mod00003$reach(AvatarRenderState state, CallbackInfo ci) {
        var player = RelayVisuals.player(state);
        if (player == null) return;
        var model = (PlayerModel)(Object)this;
        int pose = RelayAccess.pose(player);
        boolean right = state.mainArm == HumanoidArm.RIGHT;
        var arm = right ? model.rightArm : model.leftArm;
        if (pose > 0) {
            float power = state.isUsingItem ? Math.min(1, state.ticksUsingItem / 100f) : 0;
            arm.xRot = -.94f + power * 2.12f + power * power * .085f * (float)Math.sin(state.ageInTicks * 2.5);
            arm.zRot = (right ? 1 : -1) * (.22f + power * .36f);
        } else if (pose < -1) {
            model.rightArm.zRot = 1.55f + .42f * (float)Math.sin(state.ageInTicks);
            model.leftArm.zRot = -model.rightArm.zRot;
            model.leftLeg.xRot = .72f * (float)Math.cos(state.ageInTicks);
            model.rightLeg.xRot = -model.leftLeg.xRot;
        } else if (pose == 0) {
            int t = RelayVisuals.sinceRelease(player);
            if (t < 6) arm.xRot = -1.95f + t * .29f;
        }
    }
}
