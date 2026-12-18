package com.xiaofang404.mod00003;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class BucketExtras {
    private static final String MODE = "mod00003_mode";
    private static final String DROPS = "mod00003_drops";

    private static String mode(ItemStack stack) {
        if (stack.getItem() != Items.BUCKET && stack.getItem() != Items.WATER_BUCKET) return "";
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        return data.contains(MODE) ? data.copyTag().getStringOr(MODE, "") : "";
    }

    static boolean special(ItemStack stack) {
        return !mode(stack).isEmpty();
    }

    static void style(ItemStack stack, String name) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (name.isEmpty()) {
                tag.remove(MODE);
                tag.remove(DROPS);
            } else tag.putString(MODE, name);
        });
        stack.set(DataComponents.ITEM_MODEL, name.isEmpty()
                ? stack.getItem().getDefaultInstance().get(DataComponents.ITEM_MODEL)
                : Identifier.fromNamespaceAndPath("mod00003", name));
    }

    static InteractionResult notice(Player player, String key) {
        if (player.level() instanceof ServerLevel) player.sendOverlayMessage(Component.translatable("bucket.mod00003." + key));
        return InteractionResult.SUCCESS;
    }

    static void feedback(Player player, ItemStack stack, SoundEvent sound, float pitch) {
        player.getCooldowns().addCooldown(stack, 10);
        player.level().playSound(null, player.blockPosition(), sound, SoundSource.PLAYERS, 0.8f, pitch);
    }

    static InteractionResult use(Player player, InteractionHand hand, ItemStack stack) {
        String mode = mode(stack);
        boolean sneak = player.isShiftKeyDown();
        boolean empty = stack.getItem() == Items.BUCKET;
        ItemStack off = player.getOffhandItem();
        Item tool = off.getItem();
        if (!player.mayBuild()) return mode.isEmpty() ? InteractionResult.PASS : InteractionResult.FAIL;
        if (mode.isEmpty()) {
            if (!sneak || hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            if (empty && off.isEmpty() && Item.getPlayerPOVHitResult(player.level(), player, ClipContext.Fluid.SOURCE_ONLY)
                    .getType() == HitResult.Type.MISS) return notice(player, "help");
            if (empty && tool != Items.SPONGE && tool != Items.LEATHER && tool != Items.FEATHER)
                return InteractionResult.PASS;
            if (!empty && tool != Items.FLINT && tool != Items.LAVA_BUCKET) return InteractionResult.PASS;
            if (stack.getCount() != 1) return notice(player, "single");
        }
        if (!(player.level() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        if (mode.equals("pond")) {
            if (sneak) return notice(player, "place_pond");
            return Pond.release(level, player, stack);
        }
        if (mode.equals("double_water") || mode.equals("double_lava"))
            return dual(level, player, hand, stack, mode.equals("double_lava"));
        if (mode.equals("leak")) {
            if (sneak) {
                style(stack, "");
                feedback(player, stack, SoundEvents.IRON_TRAPDOOR_CLOSE, 1.3f);
                return notice(player, "patched");
            }
            return notice(player, "leaking");
        }
        // Taking a costume out of the head slot immediately ends its effect.
        if (mode.equals("helmet") || mode.equals("costume")) {
            style(stack, "");
            return InteractionResult.SUCCESS;
        }
        if (empty && tool == Items.SPONGE) return Pond.capture(level, player, stack);
        if (empty) {
            if (!player.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) return notice(player, "head");
            ItemStack worn = stack.copy();
            style(worn, tool == Items.FEATHER ? "costume" : "helmet");
            player.setItemInHand(hand, ItemStack.EMPTY);
            player.setItemSlot(EquipmentSlot.HEAD, worn);
            feedback(player, worn, SoundEvents.IRON_TRAPDOOR_CLOSE, 0.75f);
            level.sendParticles(ParticleTypes.POOF, player.getX(), player.getY() + 1.2, player.getZ(), 16, .35, .5, .35, .03);
            return notice(player, tool == Items.FEATHER ? "hop" : "air");
        }
        if (tool == Items.FLINT) {
            style(stack, "leak");
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(DROPS, 32));
        } else {
            off.consume(1, player);
            style(stack, "double_water");
        }
        feedback(player, stack, SoundEvents.IRON_TRAPDOOR_CLOSE, 1.4f);
        return notice(player, tool == Items.FLINT ? "leaking" : "flip");
    }

    private static InteractionResult dual(ServerLevel level, Player player, InteractionHand hand, ItemStack stack, boolean lava) {
        if (player.isShiftKeyDown()) {
            style(stack, lava ? "double_water" : "double_lava");
            feedback(player, stack, SoundEvents.IRON_TRAPDOOR_CLOSE, lava ? 1.4f : .7f);
            return notice(player, lava ? "water" : "lava");
        }
        var hit = Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE);
        var pos = hit.getBlockPos().relative(hit.getDirection());
        if (hit.getType() != HitResult.Type.BLOCK || !level.mayInteract(player, pos)
                || !player.mayUseItemAt(pos, hit.getDirection(), stack)) return InteractionResult.FAIL;
        ItemStack liquid = new ItemStack(lava ? Items.LAVA_BUCKET : Items.WATER_BUCKET);
        if (!((BucketItem) liquid.getItem()).emptyContents(player, level, pos, hit, liquid)) return InteractionResult.FAIL;
        if (!player.hasInfiniteMaterials()) {
            style(stack, "");
            ItemStack other = lava ? stack : stack.transmuteCopy(Items.LAVA_BUCKET);
            player.setItemInHand(hand, other);
            player.getInventory().placeItemBackInInventory(new ItemStack(Items.BUCKET), Prediction.SERVER_ONLY);
            player.getCooldowns().addCooldown(other, 10);
        } else player.getCooldowns().addCooldown(stack, 10);
        return InteractionResult.SUCCESS;
    }

    public static void tick(Player player) {
        if (!(player.level() instanceof ServerLevel level) || player.isSpectator() || !player.isAlive()) return;
        ItemStack head = player.getItemBySlot(EquipmentSlot.HEAD);
        switch (mode(head)) {
            case "helmet" -> {
                if (player.isUnderWater()) {
                    player.setAirSupply(player.getMaxAirSupply());
                    if (player.tickCount % 5 == 0)
                        level.sendParticles(ParticleTypes.BUBBLE, player.getX(), player.getEyeY(), player.getZ(), 4, .27, .1, .27, .04);
                }
            }
            case "costume" -> {
                if (player.onGround() && !player.isPassenger() && !player.isShiftKeyDown()
                        && !player.isInWater() && !player.getAbilities().flying && player.getKnownMovement().horizontalDistanceSqr() > .0004) {
                    Vec3 move = player.getKnownMovement().horizontal();
                    player.setDeltaMovement(move.add(0, .31, 0));
                    player.syncVelocity = true;
                    level.playSound(null, player.blockPosition(), SoundEvents.SLIME_JUMP, SoundSource.PLAYERS, .38f, 1.6f);
                    level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY(), player.getZ(), 6, .35, .04, .35, .01);
                }
            }
        }
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack held = player.getItemInHand(hand);
            if (held.getItem() != Items.WATER_BUCKET && held.getItem() != Items.BUCKET) continue;
            String kind = mode(held);
            if (kind.equals("costume") || kind.equals("helmet")) style(held, "");
            if (kind.equals("leak") && player.tickCount % 8 == 0) drip(level, player, hand, held);
            if (AnimalBucket.occupied(held) && player.tickCount % 84 == 0) {
                Identifier model = held.get(DataComponents.ITEM_MODEL);
                if (model == null) continue;
                String animal = model.getPath().replace("_bucket", "");
                if (animal.equals("cow") || animal.equals("pig") || animal.equals("chicken")) {
                    var voice = SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace("entity." + animal + ".ambient"));
                    level.playSound(null, player.blockPosition(), voice, SoundSource.PLAYERS, .65f, 1.35f);
                    level.sendParticles(ParticleTypes.POOF, player.getX(), player.getEyeY() - .35, player.getZ(), 3, .22, .1, .22, .01);
                }
            }
        }
    }

    private static void drip(ServerLevel level, Player player, InteractionHand hand, ItemStack held) {
        Vec3 point = player.position().add(player.getLookAngle().horizontal().scale(-.42)).add(0, .8, 0);
        level.sendParticles(ParticleTypes.FALLING_WATER, point.x, point.y, point.z, 9, .1, .08, .1, .02);
        level.playSound(null, player.blockPosition(), SoundEvents.FISHING_BOBBER_SPLASH, SoundSource.PLAYERS, .24f, 1.7f);
        BlockPos pos = player.getOnPos();
        var state = level.getBlockState(pos);
        if (state.getBlock() == Blocks.FARMLAND && player.mayBuild() && level.mayInteract(player, pos))
            level.setBlock(pos, state.setValue(BlockStateProperties.MOISTURE, 7), 3);
        int left = held.get(DataComponents.CUSTOM_DATA).copyTag().getIntOr(DROPS, 1) - 1;
        if (left > 0) CustomData.update(DataComponents.CUSTOM_DATA, held, tag -> tag.putInt(DROPS, left));
        else {
            style(held, "");
            player.setItemInHand(hand, held.transmuteCopy(Items.BUCKET));
            notice(player, "dry");
        }
    }
}
