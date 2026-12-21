package com.xiaofang404.mod00001;

import com.xiaofang404.mod00001.mixin.BlockDisplayAccess;
import com.xiaofang404.mod00001.mixin.InteractionAccess;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

final class DoorCombat {
    private static final float SPAWN_CHANCE = 0.20F;
    private static final String CARRIER = "mod00001.door";
    private static final String RIGHT = "mod00001.right_hinge";
    private static final String PANEL = "mod00001.panel";
    private static final int SWING_TICKS = 5;
    private static final double REACH = 0.64;
    private static final java.util.Set<Entity> LIVE_PANELS = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private static final WeakHashMap<Zombie, DoorCombat> ACTIVE = new WeakHashMap<>();

    // The offhand is the inventory of record. Displays are disposable projections.
    private final Display.BlockDisplay[] panels = new Display.BlockDisplay[2];
    private static final WeakHashMap<Interaction, WeakReference<Zombie>> OWNERS = new WeakHashMap<>();
    private final Interaction[] handles = new Interaction[5];
    private double yaw;
    private int angle;
    private int hold;
    private int cooldown;
    private boolean slam;

    static void register() {
        NeoForge.EVENT_BUS.addListener(DoorCombat::join);
        NeoForge.EVENT_BUS.addListener(DoorCombat::tick);
        NeoForge.EVENT_BUS.addListener(DoorCombat::interact);
        NeoForge.EVENT_BUS.addListener(DoorCombat::blockShot);
        NeoForge.EVENT_BUS.addListener(DoorCombat::leave);
    }

    private static void join(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel) || !(event.getEntity() instanceof Zombie z)
                || z.getType() != EntityTypes.ZOMBIE) return;
        var goals = z.getGoalSelector();
        if (goals.getAvailableGoals().stream().noneMatch(g -> g.getGoal() instanceof FindDoorGoal)) {
            goals.addGoal(2, new FindDoorGoal(z));
        }
        if (event.loadedFromDisk() || z.tickCount != 0 || !eligible(z)) return;
        EntitySpawnReason reason = z.getSpawnType();
        if (reason != EntitySpawnReason.NATURAL && reason != EntitySpawnReason.SPAWN_ITEM_USE
                && reason != EntitySpawnReason.SPAWNER && reason != EntitySpawnReason.COMMAND
                && reason != EntitySpawnReason.DISPENSER) return;
        if (z.getRandom().nextFloat() < SPAWN_CHANCE) {
            equip(z, new ItemStack(Blocks.OAK_DOOR), z.getRandom().nextBoolean());
        }
    }

    static boolean eligible(Zombie z) {
        return z.isAlive() && !z.isBaby() && !z.isNoAi() && z.getOffhandItem().isEmpty();
    }

    static void equip(Zombie z, ItemStack stack, boolean right) {
        z.setItemSlot(EquipmentSlot.OFFHAND, stack);
        z.setGuaranteedDrop(EquipmentSlot.OFFHAND);
        z.addTag(CARRIER);
        if (right) z.addTag(RIGHT);
        else z.removeTag(RIGHT);
    }

    private DoorCombat(Zombie zombie) {
        yaw = Math.toRadians(zombie.getYRot());
    }

    private static DoorBlock carried(Zombie zombie) {
        if (zombie.entityTags().contains(CARRIER)
                && zombie.getOffhandItem().getItem() instanceof BlockItem item
                && item.getBlock() instanceof DoorBlock door) return door;
        return null;
    }

    private static void tick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level)) return;
        if (entity instanceof Interaction handle && handle.entityTags().contains(PANEL)
                && !OWNERS.containsKey(handle)) {
            handle.discard();
            return;
        }
        // Detached helpers and helpers reloaded from disk have no transient owner.
        if (entity instanceof Display.BlockDisplay && entity.entityTags().contains(PANEL)
                && !LIVE_PANELS.contains(entity)) {
            entity.discard();
            return;
        }
        if (!(entity instanceof Zombie z) || z.getType() != EntityTypes.ZOMBIE) return;
        if (!z.isAlive()) {
            clear(z, true);
            return;
        }
        DoorBlock door = carried(z);
        if (door == null) {
            clear(z, true);
            if (z.entityTags().contains(CARRIER)) {
                z.removeTag(CARRIER);
                z.removeTag(RIGHT);
                z.setDropChance(EquipmentSlot.OFFHAND, 0.085F);
            }
            if (z.getTarget() == null || !eligible(z)
                    || z.tickCount % 5 != 0 || !level.getGameRules().get(GameRules.MOB_GRIEFING)) return;
            door = steal(level, z);
            if (door == null) return;
        }
        ACTIVE.computeIfAbsent(z, DoorCombat::new).update(level, z, door);
    }

    static boolean closedDoor(BlockState state) {
        return state.is(BlockTags.WOODEN_DOORS) && state.getBlock() instanceof DoorBlock
                && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER && !state.getValue(DoorBlock.OPEN);
    }

    static DoorBlock steal(ServerLevel level, Zombie z) {
        // Check the block at the zombie's feet and the four adjacent doorways.
        BlockPos feet = z.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-1, 0, -1), feet.offset(1, 0, 1))) {
            if (feet.distManhattan(pos) > 1) continue;
            BlockState state = level.getBlockState(pos);
            if (!closedDoor(state) || !level.getBlockState(pos.above()).is(state.getBlock())) continue;
            DoorBlock door = (DoorBlock) state.getBlock();
            // Removing the lower half updates the upper half without a second drop.
            if (!level.destroyBlock(pos.immutable(), false, z)) continue;
            equip(z, new ItemStack(door), state.getValue(DoorBlock.HINGE) == DoorHingeSide.RIGHT);
            z.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT);
            return door;
        }
        return null;
    }

    private static void interact(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || event.getEntity().isSpectator()
                || !(event.getLevel() instanceof ServerLevel)) return;
        Entity target = event.getTarget();
        if (target instanceof Interaction handle) {
            WeakReference<Zombie> owner = OWNERS.get(handle);
            target = owner == null ? null : owner.get();
        }
        if (!(target instanceof Zombie z) || !z.isAlive()) return;
        DoorCombat combat = ACTIVE.get(z);
        if (combat == null || carried(z) == null) return;
        combat.hold = combat.hold > 0 ? 0 : 35;
        combat.slam = false;
        combat.cooldown = 55;
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private Vec3 front() {
        return new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    private static int hingeSide(Zombie z) {
        return z.entityTags().contains(RIGHT) ? 1 : -1;
    }

    private Vec3 hinge(Zombie z) {
        Vec3 f = front();
        return z.position().add(f.scale(REACH))
                .add(new Vec3(f.z, 0, -f.x).scale(hingeSide(z) * 0.5));
    }

    private Vec3 edge(Zombie z, double step) {
        double a = step * Math.PI / (2 * SWING_TICKS);
        Vec3 f = front();
        return new Vec3(f.z, 0, -f.x).scale(-hingeSide(z) * Math.cos(a))
                .add(f.scale(Math.sin(a)));
    }

    private static void blockShot(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Zombie z) || !(z.level() instanceof ServerLevel)
                || !event.getSource().is(DamageTypeTags.IS_PROJECTILE)) return;
        DoorCombat c = ACTIVE.get(z);
        Entity projectile = event.getSource().getDirectEntity();
        if (c == null || carried(z) == null || projectile == null || c.angle != 0) return;
        Vec3 v = projectile.getDeltaMovement();
        double speed = -v.dot(c.front());
        if (speed <= 0.001) return;
        // Trace backwards from the hit to the shield plane, including oblique shots.
        Vec3 relative = projectile.position().subtract(z.position());
        double time = (REACH - relative.dot(c.front())) / speed;
        Vec3 hit = relative.subtract(v.scale(time));
        if (hit.y < 0 || hit.y > 2 || Math.abs(hit.dot(c.edge(z, 0))) > 0.5) return;
        event.setCanceled(true);
        projectile.discard();
        z.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT);
    }

    private void update(ServerLevel level, Zombie z, DoorBlock door) {
        if (cooldown > 0) cooldown--;
        LivingEntity target = z.getTarget();
        yaw = Math.toRadians(z.yBodyRot);
        if (angle == 0 && hold == 0) {
            if (!z.isNoAi() && cooldown == 0 && target != null) {
                if (z.distanceToSqr(target) < 3.6) {
                    slam = true;
                    hold = 12;
                    cooldown = 65;
                    z.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT);
                } else if (z.tickCount % 2 == 0 && archerReady(level, z)) {
                    hold = 15;
                    cooldown = 20;
                }
            }
        }
        if (slam) z.getNavigation().stop();
        int before = angle;
        if (hold > 0) {
            angle = Math.min(SWING_TICKS, angle + 1);
            hold--;
        } else if (angle > 0) {
            angle--;
            if (slam) sweep(level, z, before);
            if (angle == 0) slam = false;
        }
        render(level, z, door);
    }

    private boolean archerReady(ServerLevel level, Zombie z) {
        for (LivingEntity mob : level.getEntitiesOfClass(LivingEntity.class, z.getBoundingBox().inflate(4),
                e -> e.getType() == EntityTypes.SKELETON && e.isUsingItem() && e.getTicksUsingItem() >= 14)) {
            Vec3 delta = mob.position().subtract(z.position());
            if (delta.dot(front()) < -0.5 && Math.abs(delta.dot(edge(z, 0))) < 1.2
                    && mob.getLookAngle().dot(front()) > 0.75) return true;
        }
        return false;
    }

    private final java.util.Set<Integer> struck = new java.util.HashSet<>();

    private void sweep(ServerLevel level, Zombie z, int before) {
        if (before == SWING_TICKS) struck.clear();
        Vec3 pivot = hinge(z);
        Vec3 blade = edge(z, angle + 0.5);
        Vec3 normal = edge(z, angle).subtract(edge(z, before)).normalize();
        for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, z.getBoundingBox().inflate(2),
                e -> e != z && e.isAlive() && !e.isSpectator())) {
            Vec3 d = victim.position().subtract(pivot);
            double along = d.dot(blade);
            if (d.y >= 2 || d.y + victim.getBbHeight() <= 0 || along < 0 || along > 1.25
                    || Math.abs(d.dot(normal)) > victim.getBbWidth() * 0.5 + 0.16
                    || !z.hasLineOfSight(victim) || !struck.add(victim.getId())) continue;
            victim.knockback(0.9 * along, -normal.x, -normal.z, z.damageSources().mobAttack(z), 0.0F);
            if (victim instanceof Player) victim.syncVelocity = true;
        }
    }

    private void render(ServerLevel level, Zombie z, DoorBlock door) {
        Vec3 axis = edge(z, angle).scale(-hingeSide(z));
        Vec3 start = hinge(z);
        if (hingeSide(z) > 0) start = start.subtract(axis);
        // SOUTH door occupies local Z = 0..3/16. Center its thickness on the combat plane.
        Vec3 normal = new Vec3(-axis.z, 0, axis.x);
        updateHandles(level, z, start, axis);
        start = start.subtract(normal.scale(3.0 / 32.0));
        float rotation = (float)Math.toDegrees(Math.atan2(axis.z, axis.x));
        for (int i = 0; i < 2; i++) {
            Display.BlockDisplay panel = panels[i];
            boolean spawn = panel == null || panel.isRemoved();
            if (spawn) {
                panel = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
                panel.addTag(PANEL);
                LIVE_PANELS.add(panel);
                panels[i] = panel;
                BlockState state = door.defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.SOUTH)
                        .setValue(DoorBlock.HINGE, hingeSide(z) > 0 ? DoorHingeSide.RIGHT : DoorHingeSide.LEFT)
                        .setValue(DoorBlock.HALF, i == 0 ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER);
                ((BlockDisplayAccess) panel).mod00001$setDoorState(state);
            }
            panel.setPos(start.x, start.y + i, start.z);
            panel.setYRot(rotation);
            if (spawn && !level.addFreshEntity(panel)) panels[i] = null;
        }
    }

    // Interaction boxes are axis-aligned. Tile narrow strips along the rotating panel.
    private void updateHandles(ServerLevel level, Zombie z, Vec3 start, Vec3 axis) {
        for (int i = 0; i < handles.length; i++) {
            Interaction handle = handles[i];
            boolean spawn = handle == null || handle.isRemoved();
            if (spawn) {
                handle = new Interaction(EntityTypes.INTERACTION, level);
                handle.addTag(PANEL);
                InteractionAccess access = (InteractionAccess) handle;
                access.mod00001$setWidth(0.26F);
                access.mod00001$setHeight(2.0F);
                OWNERS.put(handle, new WeakReference<>(z));
                handles[i] = handle;
            }
            handle.setPos(start.add(axis.scale((i + 0.5) / handles.length)));
            if (spawn && !level.addFreshEntity(handle)) handles[i] = null;
        }
    }

    private static void leave(EntityLeaveLevelEvent event) {
        // Chunk tracking can stop while Minecraft is iterating the section's entities.
        // Let detached helpers discard themselves on their next tick, even after reload.
        if (event.getEntity() instanceof Zombie z && event.getLevel() instanceof ServerLevel) clear(z, false);
    }

    private static void clear(Zombie z, boolean discardNow) {
        DoorCombat c = ACTIVE.remove(z);
        if (c == null) return;
        for (Interaction handle : c.handles) {
            if (handle == null) continue;
            OWNERS.remove(handle);
            if (discardNow && !handle.isRemoved()) handle.discard();
        }
        for (Display.BlockDisplay panel : c.panels) {
            if (panel != null) {
                LIVE_PANELS.remove(panel);
                if (discardNow && !panel.isRemoved()) panel.discard();
            }
        }
    }
}
