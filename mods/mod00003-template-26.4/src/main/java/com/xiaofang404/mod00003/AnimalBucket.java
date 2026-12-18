package com.xiaofang404.mod00003;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

final class AnimalBucket {
    private static final Map<String, EntityType<?>> TYPES = Map.of(
            "cow", EntityTypes.COW, "pig", EntityTypes.PIG, "chicken", EntityTypes.CHICKEN);
    private static final String PAYLOAD = "mod00003_animal";

    static boolean occupied(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(PAYLOAD);
    }

    static InteractionResult capture(Player player, Entity target, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(target instanceof Mob mob) || !player.mayBuild() || !mob.isAlive() || mob.isPassenger()
                || mob.isVehicle() || mob.isLeashed()) return InteractionResult.PASS;
        String kind = TYPES.entrySet().stream().filter(e -> e.getValue() == mob.getType())
                .map(Map.Entry::getKey).findFirst().orElse(null);
        if (kind == null)
            return InteractionResult.PASS;
        if (stack.getCount() != 1) {
            if (!player.level().isClientSide()) player.sendOverlayMessage(Component.translatable("bucket.mod00003.single"));
            return InteractionResult.FAIL;
        }
        if (player.level() instanceof ServerLevel level) {
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            if (!mob.save(output)) return InteractionResult.FAIL;
            var data = output.buildResult();
            data.putString("bucket_kind", kind);
            ItemStack held = player.getItemInHand(hand);
            CustomData.update(DataComponents.CUSTOM_DATA, held, tag -> tag.put(PAYLOAD, data));
            held.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath(Mod00003.MODID, kind + "_bucket"));
            held.set(DataComponents.ITEM_NAME, Component.translatable("item.mod00003." + kind + "_bucket"));
            level.playSound(null, mob.blockPosition(), SoundEvents.BUCKET_FILL, SoundSource.PLAYERS, 1, 0.7f);
            Vec3 center = mob.getBoundingBox().getCenter();
            Vec3 path = player.getEyePosition().add(0, -.35, 0).subtract(center);
            for (int i = 0; i < 12; i++) {
                double t = i / 12.0;
                Vec3 point = center.add(path.scale(t)).add(0, Math.sin(Math.PI * t) * .48, 0);
                double spread = .2 * (1 - t);
                level.sendParticles(ParticleTypes.POOF, point.x, point.y, point.z, 3, spread, spread, spread, .01);
            }
            level.playSound(null, player.blockPosition(), SoundEvents.BOTTLE_FILL, SoundSource.PLAYERS, .65f, 1.7f);
            mob.discard();
            player.getCooldowns().addCooldown(held, 10);
        }
        return InteractionResult.SUCCESS;
    }

    static InteractionResult release(Level world, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        var data = held.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(PAYLOAD);
        if (data.isEmpty()) return InteractionResult.FAIL;
        var hit = Item.getPlayerPOVHitResult(world, player, ClipContext.Fluid.NONE);
        if (!player.mayBuild() || hit.getType() == HitResult.Type.MISS) return InteractionResult.FAIL;
        if (!(world instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        var pos = hit.getBlockPos().relative(hit.getDirection());
        var type = TYPES.get(data.get().getStringOr("bucket_kind", ""));
        if (type == null || !level.mayInteract(player, pos)
                || !player.mayUseItemAt(pos, hit.getDirection(), held)) return InteractionResult.FAIL;
        Entity animal = type.create(level, EntitySpawnReason.BUCKET);
        if (animal == null) return InteractionResult.FAIL;
        animal.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data.get()));
        animal.snapTo(Vec3.atBottomCenterOf(pos));
        animal.setDeltaMovement(Vec3.ZERO);
        animal.resetFallDistance();
        if (!level.noCollision(animal) || !level.addFreshEntity(animal)) {
            player.sendOverlayMessage(Component.translatable("bucket.mod00003.blocked"));
            return InteractionResult.FAIL;
        }
        level.sendParticles(ParticleTypes.SPLASH, animal.getX(), animal.getY() + .16, animal.getZ(), 26, .38, .15, .38, .09);
        level.playSound(null, pos, SoundEvents.SLIME_JUMP, SoundSource.PLAYERS, .62f, 1.18f);
        CustomData.update(DataComponents.CUSTOM_DATA, held, tag -> tag.remove(PAYLOAD));
        held.set(DataComponents.ITEM_MODEL, held.getItem().getDefaultInstance().get(DataComponents.ITEM_MODEL));
        held.set(DataComponents.ITEM_NAME, held.getItem().getDefaultInstance().get(DataComponents.ITEM_NAME));
        level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.PLAYERS, 1, 1);
        player.getCooldowns().addCooldown(held, 10);
        return InteractionResult.SUCCESS;
    }
}
