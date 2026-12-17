package com.xiaofang404.mod00001;

import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.pathfinder.Path;

/** Briefly interrupt pursuit to fetch one nearby wooden door. */
final class FindDoorGoal extends Goal {
    private static final int RANGE = 8;
    private static final int MAX_PATHS_PER_TYPE = 3;
    private final Zombie zombie;
    private int nextSearch;
    private int deadline;
    private ItemEntity drop;
    private BlockPos destination;
    private Path path;

    FindDoorGoal(Zombie zombie) {
        this.zombie = zombie;
        setFlags(EnumSet.of(Flag.MOVE));
        nextSearch = zombie.getRandom().nextInt(20);
    }

    private boolean allowed() {
        return DoorCombat.eligible(zombie) && zombie.level() instanceof ServerLevel level
                && level.getGameRules().get(GameRules.MOB_GRIEFING);
    }

    private static boolean available(ItemEntity item) {
        var stack = item.getItem();
        return item.isAlive() && !item.hasPickUpDelay() && item.getTarget() == null
                && !stack.isEmpty() && stack.is(ItemTags.WOODEN_DOORS)
                && stack.getItem() instanceof BlockItem block && block.getBlock() instanceof DoorBlock;
    }

    private boolean reachable(BlockPos pos) {
        destination = pos.immutable();
        path = zombie.getNavigation().createPath(destination, 1);
        return path != null && path.canReach();
    }

    @Override
    public boolean canUse() {
        if (zombie.tickCount < nextSearch) return false;
        nextSearch = zombie.tickCount + 30;
        if (!allowed()) return false;
        var level = zombie.level();
        var items = level.getEntitiesOfClass(ItemEntity.class, zombie.getBoundingBox().inflate(RANGE),
                item -> available(item) && zombie.distanceToSqr(item) <= RANGE * RANGE);
        items.sort(Comparator.comparingDouble(item -> zombie.distanceToSqr(item)));
        for (int i = 0; i < Math.min(items.size(), MAX_PATHS_PER_TYPE); i++) {
            ItemEntity item = items.get(i);
            if (reachable(item.blockPosition())) {
                drop = item;
                return true;
            }
        }

        // Bound pathfinding work even in villages with many inaccessible doors.
        int attempts = 0;
        BlockPos feet = zombie.blockPosition();
        for (BlockPos pos : BlockPos.withinBoxByManhattanDistance(feet, RANGE, 2, RANGE)) {
            if (feet.distSqr(pos) > RANGE * RANGE || !level.hasChunkAt(pos)
                    || !DoorCombat.closedDoor(level.getBlockState(pos))) continue;
            if (reachable(pos)) return true;
            if (++attempts == MAX_PATHS_PER_TYPE) break;
        }
        return false;
    }

    @Override
    public void start() {
        deadline = zombie.tickCount + 100;
        zombie.getNavigation().moveTo(path, 1.1);
    }

    @Override
    public boolean canContinueToUse() {
        if (!allowed() || zombie.tickCount >= deadline) return false;
        if (drop != null) {
            return available(drop) && (zombie.distanceToSqr(drop) <= 2.25 || !zombie.getNavigation().isDone());
        }
        return zombie.level().hasChunkAt(destination)
                && DoorCombat.closedDoor(zombie.level().getBlockState(destination))
                && (zombie.blockPosition().distManhattan(destination) <= 1 || !zombie.getNavigation().isDone());
    }

    @Override
    public void tick() {
        if (!allowed() || !(zombie.level() instanceof ServerLevel level)) return;
        if (drop == null) {
            if (zombie.blockPosition().distManhattan(destination) <= 1) DoorCombat.steal(level, zombie);
            return;
        }
        if (!available(drop)) return;
        if (zombie.distanceToSqr(drop) <= 2.25 && zombie.hasLineOfSight(drop)) {
            var remaining = drop.getItem().copy();
            zombie.onItemPickup(drop);
            zombie.take(drop, 1);
            DoorCombat.equip(zombie, remaining.split(1), zombie.getRandom().nextBoolean());
            if (remaining.isEmpty()) drop.discard();
            else drop.setItem(remaining);
            zombie.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT);
        } else if (!destination.equals(drop.blockPosition())) {
            destination = drop.blockPosition();
            zombie.getNavigation().moveTo(drop, 1.1);
        }
    }

    @Override
    public void stop() {
        zombie.getNavigation().stop();
        nextSearch = zombie.tickCount + 40;
        drop = null;
        destination = null;
        path = null;
    }
}
