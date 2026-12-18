package com.xiaofang404.mod00003.mixin;

import com.xiaofang404.mod00003.BucketActions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BucketItem.class)
abstract class BucketUseMixin {
    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private void mod00003$use(Level level, Player player, InteractionHand hand,
                              CallbackInfoReturnable<InteractionResult> callback) {
        InteractionResult result = BucketActions.use(player, hand);
        if (result != InteractionResult.PASS) callback.setReturnValue(result);
    }

    @Redirect(method = "use", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/ItemUtils;createFilledResult(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack mod00003$afterPour(ItemStack stack, Player player, ItemStack replacement) {
        if (BucketActions.retainWater(stack)) return stack;
        return ItemUtils.createFilledResult(stack, player, replacement);
    }
}
