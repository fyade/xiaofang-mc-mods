package com.xiaofang404.mod00003.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.xiaofang404.mod00003.AreaMining;
import com.xiaofang404.mod00003.UniversalEffects;
import net.minecraft.advancements.triggers.ItemUsedOnLocationTrigger;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 只在服务端确认操作成功后追加效果。提前保留最后一件耗材的类型。 */
@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {
    @Shadow @Final protected ServerPlayer player;

    @Inject(method = "removeBlock", at = @At("RETURN"))
    private void mod00003$afterRemoval(BlockPos pos, BlockState state, boolean harvested, ItemStack tool,
                                       CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ()) AreaMining.onRemoved(player, pos, state, tool, harvested);
    }

    // 两条成功路径（方块接收物品、物品作用于方块）都向原版进度传入消耗前的快照。
    @WrapOperation(method = "useItemOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/advancements/triggers/ItemUsedOnLocationTrigger;trigger(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemInstance;)V"))
    private void mod00003$useOn(ItemUsedOnLocationTrigger trigger, ServerPlayer user, BlockPos pos,
                                ItemInstance used, Operation<Void> original,
                                @Local(argsOnly = true) BlockHitResult hit) {
        original.call(trigger, user, pos, used);
        if (used instanceof ItemStack stack) {
            UniversalEffects.used(user, stack, hit.getLocation(), true);
        }
    }

    @WrapOperation(method = "useItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult mod00003$use(ItemStack stack, Level level, Player user, InteractionHand hand,
                                          Operation<InteractionResult> original) {
        ItemStack used = stack.copyWithCount(1);
        InteractionResult result = original.call(stack, level, user, hand);
        if (result.consumesAction() && player.level() == level) {
            UniversalEffects.used(player, used, player.position(), false);
        }
        return result;
    }
}
