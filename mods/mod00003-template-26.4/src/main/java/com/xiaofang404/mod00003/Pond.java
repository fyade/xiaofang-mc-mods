package com.xiaofang404.mod00003;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.fish.AbstractFish;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static com.xiaofang404.mod00003.BucketExtras.notice;

final class Pond {
    private static final int LIMIT = 512, MAX_FISH = 32;
    private static final String KEY = "mod00003_pond";
    private static final Map<String, EntityType<?>> FISH = Map.of(
            "cod", EntityTypes.COD, "salmon", EntityTypes.SALMON,
            "pufferfish", EntityTypes.PUFFERFISH, "tropical", EntityTypes.TROPICAL_FISH);

    private static boolean editable(ServerLevel level, Player player, ItemStack stack, BlockPos pos) {
        return level.isInWorldBounds(pos) && level.isLoaded(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(player, pos) && player.mayUseItemAt(pos, Direction.UP, stack);
    }

    static InteractionResult capture(ServerLevel level, Player player, ItemStack stack) {
        var hit = Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        BlockPos start = hit.getBlockPos();
        if (hit.getType() != HitResult.Type.BLOCK || level.getBlockState(start).getBlock() != Blocks.WATER)
            return notice(player, "aim_pond");

        // Preserve the clicked column as the horizontal anchor and the lowest layer as the floor.
        Set<BlockPos> water = new LinkedHashSet<>();
        Queue<BlockPos> work = new ArrayDeque<>();
        work.add(start);
        AABB bounds = new AABB(start);
        int floor = start.getY();
        while (!work.isEmpty()) {
            BlockPos pos = work.remove();
            if (water.contains(pos) || !level.isInWorldBounds(pos)) continue;
            if (!level.isLoaded(pos)) return notice(player, "large");
            var state = level.getBlockState(pos);
            if (state.getBlock() != Blocks.WATER) continue;
            if (!state.getFluidState().isSource()) return notice(player, "still");
            if (!editable(level, player, stack, pos)) return notice(player, "blocked");
            water.add(pos);
            if (water.size() > LIMIT || Math.abs(pos.getX() - start.getX()) > 24
                    || Math.abs(pos.getZ() - start.getZ()) > 24 || Math.abs(pos.getY() - start.getY()) > 16)
                return notice(player, "large");
            floor = Math.min(floor, pos.getY());
            bounds = bounds.minmax(new AABB(pos));
            for (Direction d : Direction.values()) work.add(pos.relative(d));
        }
        BlockPos origin = new BlockPos(start.getX(), floor, start.getZ());
        int[] coords = new int[water.size() * 3];
        Map<BlockPos, Integer> indices = new HashMap<>();
        for (BlockPos pos : water) {
            int index = indices.size();
            indices.put(pos, index);
            BlockPos delta = pos.subtract(origin);
            coords[index * 3] = delta.getX();
            coords[index * 3 + 1] = delta.getY();
            coords[index * 3 + 2] = delta.getZ();
        }

        CompoundTag payload = new CompoundTag();
        payload.putIntArray("shape", coords);
        List<Entity> passengers = new ArrayList<>();
        for (Entity e : level.getEntities(player, bounds, entity -> entity instanceof AbstractFish)) {
            Integer index = indices.get(e.blockPosition());
            if (index == null || !e.isAlive()) continue;
            String species = FISH.entrySet().stream().filter(pair -> pair.getValue() == e.getType())
                    .map(Map.Entry::getKey).findFirst().orElse(null);
            if (species == null || passengers.size() >= MAX_FISH || e.isVehicle() || e.isPassenger()
                    || ((AbstractFish)e).isLeashed()) return notice(player, "fish");
            var out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            if (!e.save(out)) return notice(player, "fish");
            CompoundTag tag = out.buildResult();
            tag.putString("species", species);
            tag.putInt("cell", index);
            payload.put("fish_" + passengers.size(), tag);
            passengers.add(e);
        }
        payload.putInt("count", passengers.size());
        if (!replace(level, water, Blocks.WATER, Blocks.AIR)) return notice(player, "blocked");
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(KEY, payload));
        BucketExtras.style(stack, "pond");
        passengers.forEach(Entity::discard);
        finish(level, player, stack, water, true);
        player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(
                "bucket.mod00003.caught", water.size(), passengers.size()));
        return InteractionResult.SUCCESS;
    }

    static InteractionResult release(ServerLevel level, Player player, ItemStack stack) {
        var hit = Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE);
        if (level.dimension() == Level.NETHER || hit.getType() != HitResult.Type.BLOCK)
            return notice(player, "room");
        BlockPos origin = hit.getBlockPos().relative(hit.getDirection());
        CompoundTag payload = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getCompound(KEY).orElseGet(CompoundTag::new);
        int[] coords = payload.getIntArray("shape").orElse(new int[0]);
        if (coords.length == 0 || coords.length > LIMIT * 3 || coords.length % 3 != 0)
            return notice(player, "blocked");
        List<BlockPos> water = new ArrayList<>();
        for (int i = 0; i < coords.length; i += 3) {
            BlockPos pos = origin.offset(coords[i], coords[i+1], coords[i+2]);
            if (!editable(level, player, stack, pos) || !level.getBlockState(pos).isAir())
                return notice(player, "room");
            water.add(pos);
        }

        int count = payload.getIntOr("count", -1);
        if (count < 0 || count > MAX_FISH) return notice(player, "fish");
        List<AbstractFish> fish = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            var data = payload.getCompound("fish_" + i).orElseGet(CompoundTag::new);
            var type = FISH.get(data.getStringOr("species", ""));
            int index = data.getIntOr("cell", -1);
            if (type == null || index < 0 || index >= water.size()
                    || !(type.create(level, EntitySpawnReason.BUCKET) instanceof AbstractFish animal))
                return notice(player, "fish");
            animal.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
            animal.snapTo(Vec3.atBottomCenterOf(water.get(index)).add(0, .06, 0));
            animal.setDeltaMovement(Vec3.ZERO);
            animal.setFromBucket(true);
            if (!level.noCollision(animal) || level.getEntityInAnyDimension(animal.getUUID()) != null)
                return notice(player, "fish");
            fish.add(animal);
        }
        if (!replace(level, water, Blocks.AIR, Blocks.WATER)) return notice(player, "room");
        for (int i = 0; i < fish.size(); i++) {
            if (!level.addFreshEntity(fish.get(i))) {
                fish.subList(0, i).forEach(Entity::discard);
                replace(level, water, Blocks.WATER, Blocks.AIR);
                return notice(player, "fish");
            }
        }
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove(KEY));
        BucketExtras.style(stack, "");
        finish(level, player, stack, water, false);
        return InteractionResult.SUCCESS;
    }

    private static boolean replace(ServerLevel level, Collection<BlockPos> cells, Block from, Block to) {
        List<BlockPos> written = new ArrayList<>();
        for (BlockPos pos : cells) {
            var state = level.getBlockState(pos);
            if (!(from == Blocks.AIR ? state.isAir() : state.getBlock() == from)
                    || !level.setBlock(pos, to.defaultBlockState(), Block.UPDATE_CLIENTS)) {
                for (BlockPos previous : written)
                    level.setBlock(previous, from.defaultBlockState(), Block.UPDATE_ALL);
                return false;
            }
            written.add(pos);
        }
        return true;
    }

    private static void finish(ServerLevel level, Player player, ItemStack stack, Collection<BlockPos> water, boolean inward) {
        BucketExtras.feedback(player, stack, inward ? SoundEvents.BUCKET_FILL : SoundEvents.GENERIC_SPLASH, .54f);
        int i = 0;
        for (BlockPos pos : water) {
            level.updateNeighborsAt(pos, inward ? Blocks.WATER : Blocks.AIR);
            if (i++ % Math.max(1, water.size() / 36) != 0) continue;
            Vec3 point = Vec3.atCenterOf(pos);
            Vec3 velocity = player.getEyePosition().subtract(point).normalize().scale(inward ? .48 : -.16);
            level.sendParticles(ParticleTypes.SPLASH, point.x, point.y + .5, point.z, 0,
                    velocity.x, .3 + velocity.y, velocity.z, 1);
            level.sendParticles(ParticleTypes.CLOUD, point.x, point.y + .5, point.z, 2, .24, .15, .24, .035);
        }
    }
}
