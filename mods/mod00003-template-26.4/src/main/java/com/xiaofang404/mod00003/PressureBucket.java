package com.xiaofang404.mod00003;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class PressureBucket {
    enum Mode { STRAW, REVERSE, JET, SPRINKLER }

    static InteractionResult use(Level world, Player player, InteractionHand hand, Mode mode) {
        if (!(world instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        double side = (player.getMainArm() == HumanoidArm.RIGHT) == (hand == InteractionHand.MAIN_HAND) ? .29 : -.29;
        Vec3 nozzle = eye.add(look.scale(.7)).add(look.cross(new Vec3(0, 1, 0)).normalize().scale(side)).add(0, -.28, 0);
        var hit = level.clip(new ClipContext(eye, eye.add(look.scale(16)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.SOURCE_ONLY, player));
        Vec3 end = hit.getLocation();
        switch (mode) {
            case REVERSE -> {
                if (hit.getType() == HitResult.Type.MISS) return InteractionResult.PASS;
                stream(level, end, nozzle);
                level.playSound(null, player.blockPosition(), SoundEvents.PISTON_CONTRACT, SoundSource.PLAYERS, .85f, .68f);
                launch(player, look.scale(Math.min(2.1, eye.distanceTo(end) * 0.25)).add(0, 0.32, 0));
            }
            case JET -> {
                stream(level, nozzle, end);
                level.sendParticles(ParticleTypes.CLOUD, nozzle.x, nozzle.y, nozzle.z, 9, .12, .12, .12, .045);
                level.sendParticles(ParticleTypes.SPLASH, end.x, end.y, end.z, 36, .28, .19, .28, .18);
                level.playSound(null, player.blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.PLAYERS, 1, .78f);
                launch(player, look.scale(-1.15).add(0, 0.18, 0));
                affectNearby(level, player, look, false);
            }
            case STRAW -> {
                stream(level, end, nozzle);
                level.playSound(null, player.blockPosition(), SoundEvents.SPONGE_ABSORB, SoundSource.PLAYERS, .85f, 1.35f);
                affectNearby(level, player, look, true);
            }
            case SPRINKLER -> {
                Vec3 center = player.position().add(0, 0.8, 0);
                for (int i = 0; i < 16; i++) {
                    double angle = i * Math.PI / 8 + player.tickCount * .08;
                    Vec3 velocity = new Vec3(Math.cos(angle), .25, Math.sin(angle));
                    for (int step = 1; step <= 9; step++) {
                        double radius = step * .67;
                        Vec3 point = center.add(velocity.scale(radius)).add(0, -.046 * radius * radius, 0);
                        level.sendParticles(ParticleTypes.SPLASH, point.x, point.y, point.z, 3, .07, .08, .07, .03);
                    }
                }
                level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1, .82f);
                affectNearby(level, player, null, false);
            }
        }
        player.getCooldowns().addCooldown(player.getItemInHand(hand), mode == Mode.SPRINKLER ? 14 : 6);
        level.playSound(null, player.blockPosition(), mode == Mode.STRAW ? SoundEvents.BUCKET_FILL :
                SoundEvents.BUCKET_EMPTY, SoundSource.PLAYERS, 1, 0.85f);
        return InteractionResult.SUCCESS;
    }

    private static void affectNearby(ServerLevel level, Player player, Vec3 axis, boolean pull) {
        double range = axis == null ? 6 : 16;
        Vec3 eye = player.getEyePosition();
        int trails = 0;
        for (Entity target : level.getEntities(player, player.getBoundingBox().inflate(range),
                e -> e instanceof Mob || e instanceof ItemEntity)) {
            Vec3 center = target.getBoundingBox().getCenter();
            Vec3 offset = center.subtract(eye);
            if (offset.length() > range || target.isPassenger() || target.isVehicle()) continue;
            if (axis != null && (offset.dot(axis) < 0 || offset.cross(axis).length() > 1.6)) continue;
            if (level.clip(new ClipContext(eye, center, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) continue;
            Vec3 direction = offset.normalize();
            if (pull) {
                if (trails++ < 5) stream(level, center, eye);
                launch(target, direction.scale(-Math.min(1.8, offset.length() * 0.19)).add(0, 0.18, 0));
            } else {
                launch(target, direction.scale(1.45).add(0, 0.65, 0));
            }
        }
    }

    private static void launch(Entity entity, Vec3 velocity) {
        entity.setDeltaMovement(velocity);
        entity.syncVelocity = true;
        entity.resetFallDistance();
    }

    private static void stream(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 delta = to.subtract(from);
        Vec3 speed = delta.normalize().scale(0.32);
        int count = (int) Math.ceil(delta.length() * 3);
        for (int i = 0; i < count; i++) {
            Vec3 p = from.add(delta.scale((double) i / count));
            level.sendParticles(ParticleTypes.SPLASH, p.x, p.y, p.z, 0, speed.x, speed.y, speed.z, 1);
            if (i % 3 == 0) level.sendParticles(ParticleTypes.FALLING_WATER, p.x, p.y, p.z, 5, .06, .06, .06, .01);
        }
    }
}
