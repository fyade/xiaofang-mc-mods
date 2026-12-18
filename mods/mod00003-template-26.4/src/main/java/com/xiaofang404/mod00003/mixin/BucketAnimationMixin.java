package com.xiaofang404.mod00003.mixin;

import com.xiaofang404.mod00003.BucketFrames;
import com.xiaofang404.mod00003.RelayVisuals;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemModelResolver.class)
abstract class BucketAnimationMixin {
    @ModifyVariable(method = "appendItemLayers", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private ItemStack mod00003$frame(ItemStack stack) {
        return BucketFrames.animate(stack);
    }

    @ModifyVariable(method = "updateForTopItem", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private ItemStack mod00003$skin(ItemStack original, ItemStackRenderState output, ItemStack stack,
                                    ItemDisplayContext context, Level level, ItemOwner owner, int seed) {
        return RelayVisuals.hand(original, context, owner);
    }

    @Inject(method = "updateForTopItem", at = @At("HEAD"))
    private void mod00003$head(ItemStackRenderState state, ItemStack stack, ItemDisplayContext context,
                               Level level, ItemOwner owner, int seed, CallbackInfo ci) {
        if (context == ItemDisplayContext.HEAD) BucketFrames.head(state, stack);
    }
}
