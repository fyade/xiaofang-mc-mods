package com.xiaofang404.mod00003.mixin;

import com.xiaofang404.mod00003.BucketActions;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractCauldronBlock.class)
abstract class CauldronMixin {
    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void mod00003$protect(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                   Player player, InteractionHand hand, BlockHitResult hit,
                                   CallbackInfoReturnable<InteractionResult> callback) {
        if (BucketActions.modified(stack)) callback.setReturnValue(InteractionResult.FAIL);
    }
}
