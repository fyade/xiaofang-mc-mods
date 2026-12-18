package com.xiaofang404.mod00003;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.phys.HitResult;

public final class BucketActions {
    private static final String PARTS = "mod00003_parts";
    private static final String EXTRA = "mod00003_extra";
    private static final int STRAW = 1, PISTON = 2, BOTH = STRAW | PISTON;

    private static int read(ItemStack stack, String key) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getIntOr(key, 0);
    }

    public static boolean modified(ItemStack stack) {
        return BucketExtras.special(stack) || (stack.getItem() == Items.BUCKET && AnimalBucket.occupied(stack))
                || (stack.getItem() == Items.WATER_BUCKET && (read(stack, PARTS) != 0 || read(stack, EXTRA) != 0));
    }

    public static InteractionResult onEntity(Player player, Entity target, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isSpectator() || stack.getItem() != Items.BUCKET) return InteractionResult.PASS;
        if (RelayAccess.pose(player) != 0 && hand == InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (target instanceof Player other) return Relay.interact(player, other, hand);
        if (AnimalBucket.occupied(stack) || BucketExtras.special(stack)) return InteractionResult.FAIL;
        if (!player.isShiftKeyDown() || player.getCooldowns().isOnCooldown(stack)) return InteractionResult.PASS;
        return AnimalBucket.capture(player, target, hand);
    }

    public static InteractionResult use(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isSpectator()) return InteractionResult.PASS;
        if (stack.getItem() == Items.BUCKET) {
            InteractionResult relay = Relay.use(player, hand);
            if (relay != InteractionResult.PASS) return relay;
        }
        if (stack.getItem() == Items.BUCKET && AnimalBucket.occupied(stack))
            return AnimalBucket.release(player.level(), player, hand);
        if (stack.getItem() != Items.WATER_BUCKET && stack.getItem() != Items.BUCKET) return InteractionResult.PASS;
        if (BucketExtras.special(stack) || !modified(stack)) {
            InteractionResult action = BucketExtras.use(player, hand, stack);
            if (action != InteractionResult.PASS) return action;
        }
        if (stack.getItem() != Items.WATER_BUCKET) return InteractionResult.PASS;

        int parts = read(stack, PARTS);
        int extra = read(stack, EXTRA);
        boolean sneak = player.isShiftKeyDown();
        if (sneak && hand == InteractionHand.MAIN_HAND && player.mayBuild()) {
            ItemStack material = player.getOffhandItem();
            Item item = material.getItem();
            int bit = item == Items.BAMBOO ? STRAW : item == Items.PISTON ? PISTON : 0;
            if (item == Items.SHEARS && parts == 0) return InteractionResult.FAIL;
            if (bit != 0 || item == Items.SHEARS) {
                if (player.level() instanceof ServerLevel level) {
                    if (bit == 0) {
                        if (!player.hasInfiniteMaterials()) {
                            if ((parts & STRAW) != 0) refund(player, Items.BAMBOO);
                            if ((parts & PISTON) != 0) refund(player, Items.PISTON);
                        }
                        update(stack, 0, extra);
                    } else if ((parts & bit) == 0) {
                        material.consume(1, player);
                        update(stack, parts | bit, extra);
                    } else {
                        player.sendOverlayMessage(Component.translatable("bucket.mod00003.installed"));
                        return InteractionResult.SUCCESS;
                    }
                    level.playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.5f, 1.5f);
                    player.getCooldowns().addCooldown(stack, 10);
                }
                return InteractionResult.SUCCESS;
            }
        }
        if (parts != 0) {
            PressureBucket.Mode mode = switch (parts) {
                case STRAW -> PressureBucket.Mode.STRAW;
                case PISTON -> PressureBucket.Mode.JET;
                default -> sneak ? PressureBucket.Mode.REVERSE : PressureBucket.Mode.SPRINKLER;
            };
            var result = PressureBucket.use(player.level(), player, hand, mode);
            return result == InteractionResult.PASS ? InteractionResult.FAIL : result;
        }
        if (!sneak || !player.mayBuild()) return InteractionResult.PASS;
        var level = player.level();
        var hit = Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        var pos = hit.getBlockPos();
        if (hit.getType() != HitResult.Type.BLOCK || !level.mayInteract(player, pos)
                || !player.mayUseItemAt(pos, hit.getDirection(), stack)) return InteractionResult.FAIL;
        var state = level.getBlockState(pos);
        // A held scoop must not pour water back when the targeted source disappears.
        if (state.getBlock() != Blocks.WATER || !state.getFluidState().isSource()) return InteractionResult.FAIL;
        if (level instanceof ServerLevel server) {
            if (extra >= 3) {
                player.sendOverlayMessage(Component.translatable("bucket.mod00003.full"));
            } else if (state.getBlock() instanceof BucketPickup pickup
                    && pickup.pickupBlock(player, server, pos, state).getItem() == Items.WATER_BUCKET) {
                update(stack, 0, extra + 1);
                player.getCooldowns().addCooldown(stack, 7);
                server.sendParticles(ParticleTypes.SPLASH, pos.getX() + .5, pos.getY() + .85, pos.getZ() + .5,
                        18 + 10 * extra, .28, .16, .28, .09);
                if (extra == 2) server.playSound(null, player.blockPosition(), SoundEvents.PUFFER_FISH_BLOW_UP,
                        SoundSource.PLAYERS, .9f, .65f);
                server.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.PLAYERS, 1, 1 - extra * 0.2f);
            }
        }
        return InteractionResult.SUCCESS;
    }

    private static void refund(Player player, Item item) {
        player.getInventory().placeItemBackInInventory(new ItemStack(item), Prediction.SERVER_ONLY);
    }

    // Only consume a reserve after vanilla successfully placed water and requested an empty bucket.
    public static boolean retainWater(ItemStack stack) {
        if (stack.getItem() != Items.WATER_BUCKET)
            return false;
        int extra = read(stack, EXTRA);
        if (extra <= 0) return false;
        update(stack, 0, extra - 1);
        return true;
    }

    private static void update(ItemStack stack, int parts, int extra) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (parts == 0) tag.remove(PARTS);
            else tag.putInt(PARTS, parts);
            if (extra == 0) tag.remove(EXTRA);
            else tag.putInt(EXTRA, extra);
        });
        String model = switch (parts) {
            case STRAW -> "straw_bucket";
            case PISTON -> "jet_bucket";
            case BOTH -> "sprinkler_bucket";
            default -> extra > 0 ? "water_" + (1 + extra) : null;
        };
        if (model == null) {
            stack.set(DataComponents.ITEM_MODEL, Items.WATER_BUCKET.getDefaultInstance().get(DataComponents.ITEM_MODEL));
        } else {
            stack.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("mod00003", model));
        }
    }
}
