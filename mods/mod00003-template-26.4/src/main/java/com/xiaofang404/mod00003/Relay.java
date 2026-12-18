package com.xiaofang404.mod00003;

import com.xiaofang404.mod00003.mixin.SeatMarker;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static com.xiaofang404.mod00003.RelayAccess.of;
import static com.xiaofang404.mod00003.RelayAccess.pose;

// A live connection owns the session. Never put a player or an inventory into item NBT.
public final class Relay {
    public static final int PACKED = -1, DURATION = 72000;
    private boolean optedIn, lastSneak;
    private int catchTicks, presses, escapeTicks, flightTicks, boostTicks;
    private ServerPlayer carrier, passenger;
    private ArmorStand seat;
    private ItemStack handle;
    private Vec3 previous;
    private ServerLevel flightLevel;

    private static void show(Player p, String key, Object... args) {
        p.sendOverlayMessage(Component.translatable("bucket.mod00003." + key, args));
    }

    private static void mark(Player p, int value) {
        ((RelayAccess)p).mod00003$pose(value);
    }

    private static boolean freeBucket(Player p) {
        ItemStack stack = p.getMainHandItem();
        return stack.getItem() == Items.BUCKET && stack.getCount() == 1 && !BucketActions.modified(stack);
    }

    private static boolean valid(ServerPlayer p) {
        return p.isAlive() && !p.isRemoved() && !p.hasDisconnected() && !p.isSpectator() && !p.isSleeping();
    }

    public static InteractionResult interact(Player player, Player target, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !freeBucket(player) || player.isSpectator())
            return InteractionResult.PASS;
        if (pose(player) != 0) return InteractionResult.FAIL;
        if (!player.isShiftKeyDown() && pose(target) >= PACKED) return InteractionResult.PASS;
        if (player instanceof ServerPlayer holder && target instanceof ServerPlayer guest)
            of(holder).pack(holder, guest);
        return InteractionResult.SUCCESS;
    }

    public static InteractionResult use(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !freeBucket(player)) return InteractionResult.PASS;
        if (pose(player) > 0) {
            player.startUsingItem(hand);
            return InteractionResult.CONSUME;
        }
        if (player.isShiftKeyDown() && player.getOffhandItem().getItem() == Items.SLIME_BALL) {
            if (player instanceof ServerPlayer server) {
                Relay state = of(server);
                state.optedIn = !state.optedIn;
                if (!state.optedIn) state.reset(server);
                show(server, state.optedIn ? "join" : "leave");
                server.getCooldowns().addCooldown(server.getMainHandItem(), 20);
            }
            return InteractionResult.SUCCESS;
        }
        if (pose(player) != 0 || player.isShiftKeyDown()) return InteractionResult.PASS;
        // Keep normal water collection available even while somebody is flying nearby.
        if (player.level().players().stream().anyMatch(p -> pose(p) < PACKED && p.distanceToSqr(player) < 48 * 48)) {
            var hit = net.minecraft.world.item.Item.getPlayerPOVHitResult(player.level(), player, ClipContext.Fluid.SOURCE_ONLY);
            if (hit.getType() == HitResult.Type.BLOCK && player.level().getFluidState(hit.getBlockPos()).isSource())
                return InteractionResult.PASS;
            if (player instanceof ServerPlayer server) {
                of(server).catchTicks = 16;
                show(server, "ready");
            }
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    private boolean pack(ServerPlayer holder, ServerPlayer guest) {
        Relay other = of(guest);
        if (!other.optedIn) {
            show(holder, "consent");
            return false;
        }
        if (holder == guest || !valid(holder) || !valid(guest) || !freeBucket(holder) || pose(holder) != 0
                || holder.level() != guest.level() || holder.isPassenger() || guest.isPassenger() || guest.isVehicle()
                || holder.isVehicle() || pose(guest) > 0 || pose(guest) == PACKED || holder.getCooldowns().isOnCooldown(holder.getMainHandItem()))
            return false;
        boolean caught = pose(guest) < PACKED;
        ServerLevel level = holder.level();
        Vec3 pos = anchor(holder);
        ArmorStand mount = new ArmorStand(level, pos.x, pos.y, pos.z) {
            @Override public boolean saveAsPassenger(ValueOutput output) { return false; }
        };
        ((SeatMarker)mount).mod00003$marker(true);
        mount.setNoGravity(true);
        mount.setInvisible(true);
        if (!level.addFreshEntity(mount) || !guest.startRiding(mount, true, false)) {
            mount.discard();
            return false;
        }
        guest.stopUsingItem();
        guest.setDeltaMovement(Vec3.ZERO);
        guest.syncVelocity = true;
        guest.resetFallDistance();
        catchTicks = 0;
        passenger = guest;
        seat = mount;
        handle = holder.getMainHandItem();
        other.carrier = holder;
        other.flightLevel = null;
        other.presses = other.escapeTicks = 0;
        other.lastSneak = guest.getLastClientInput().shift();
        mark(holder, guest.getId() + 1);
        mark(guest, PACKED);
        level.playSound(null, holder.blockPosition(), caught ? SoundEvents.SLIME_JUMP : SoundEvents.BUCKET_FILL,
                SoundSource.PLAYERS, 1, caught ? 1.55f : .75f);
        burst(level, holder.position().add(0, 1, 0), caught ? 48 : 22);
        show(holder, caught ? "caught_player" : "packed", guest.getName());
        show(guest, "escape");
        holder.getCooldowns().addCooldown(handle, 5);
        return true;
    }

    private static Vec3 anchor(ServerPlayer holder) {
        double yaw = Math.toRadians(holder.getYRot());
        double side = holder.getMainArm() == HumanoidArm.RIGHT ? .48 : -.48;
        Vec3 offset = new Vec3(-Math.cos(yaw) * side - Math.sin(yaw) * .5, 0,
                -Math.sin(yaw) * side + Math.cos(yaw) * .5);
        Vec3 pos = holder.position().add(offset);
        // Avatar's vehicle attachment is 0.6 above its feet, the marker's seat has zero height.
        return (holder.level().noCollision(holder, holder.getBoundingBox().move(offset)) ? pos : holder.position())
                .add(0, .6, 0);
    }

    private boolean linked(ServerPlayer holder) {
        return passenger != null && valid(holder) && valid(passenger) && holder.level() == passenger.level()
                && seat != null && !seat.isRemoved() && seat.level() == holder.level()
                && passenger.getVehicle() == seat && holder.getMainHandItem() == handle && freeBucket(holder)
                && !holder.isPassenger() && of(passenger).optedIn;
    }

    private void unlink(ServerPlayer holder) {
        ServerPlayer guest = passenger;
        ArmorStand mount = seat;
        passenger = null;
        seat = null;
        handle = null;
        mark(holder, 0);
        if (guest != null) {
            of(guest).carrier = null;
            mark(guest, 0);
            if (mount != null && guest.getVehicle() == mount) guest.stopRiding();
            guest.resetFallDistance();
        }
        if (mount != null) mount.discard();
    }

    private void cancel(ServerPlayer holder) {
        if (holder.isUsingItem() && holder.getUseItem() == handle) holder.stopUsingItem();
        unlink(holder);
    }

    public void reset(ServerPlayer player) {
        if (carrier != null) of(carrier).cancel(carrier);
        if (passenger != null) cancel(player);
        flightLevel = null;
        catchTicks = 0;
        mark(player, 0);
    }

    public void tick(ServerPlayer p) {
        if (!valid(p)) {
            reset(p);
            return;
        }
        if (catchTicks > 0) catchTicks = freeBucket(p) ? catchTicks - 1 : 0;
        if (passenger != null) {
            if (!linked(p)) {
                cancel(p);
                return;
            }
            Vec3 anchor = anchor(p);
            if (seat.distanceToSqr(anchor) > 144) {
                cancel(p);
                return;
            }
            seat.setPos(anchor);
            passenger.resetFallDistance();
            if (p.isUsingItem() && p.getUseItem() == handle) {
                int t = Math.min(100, p.getTicksUsingItem());
                if (t % 10 == 1 || p.getTicksUsingItem() == 100)
                    p.level().playSound(null, p.blockPosition(), SoundEvents.BOTTLE_FILL, SoundSource.PLAYERS, .42f, .55f + t * .014f);
                if ((t > 50 && t % 3 == 0) || t == 100)
                    p.level().sendParticles(ParticleTypes.SPLASH, seat.getX(), seat.getY() + .75, seat.getZ(), 4, .16, .2, .16, .06);
            }
        } else if (carrier != null) {
            boolean sneak = p.getLastClientInput().shift();
            if (escapeTicks > 0 && --escapeTicks == 0) presses = 0;
            if (sneak && !lastSneak) {
                escapeTicks = 32;
                if (++presses >= 3) {
                    reset(p);
                    show(p, "escaped");
                } else show(p, "press", presses);
            }
            lastSneak = sneak;
            if (carrier != null && (!of(carrier).linked(carrier) || p.isInWall())) reset(p);
        } else if (flightLevel != null) fly(p);
    }

    public void pour(ServerPlayer holder, ItemStack stack, int ticks) {
        if (stack != handle || !linked(holder)) {
            if (passenger != null) unlink(holder);
            return;
        }
        ServerPlayer guest = passenger;
        unlink(holder);
        if (guest.isPassenger()) return;
        int t = Math.clamp(ticks, 0, 100);
        Vec3 look = holder.getLookAngle();
        Vec3 origin = holder.position().add(0, .38, 0);
        if (holder.level().noCollision(guest, guest.getBoundingBox().move(origin.subtract(guest.position()))))
            guest.teleportTo(origin.x, origin.y, origin.z);
        double speed = t < 10 ? .19 + t * .056 : t < 20 ? .75 + (t-10)*.045
                : t < 40 ? 1.2 + (t-20)*.035 : t < 60 ? 1.9 + (t-40)*.04 : 2.7 + (t-60)*.02;
        double lift = .21 + Math.sqrt(t / 100.0) * 3.19;
        Vec3 velocity = look.scale(speed);
        double up = Math.clamp(velocity.y + lift * (1 - Math.abs(look.y)), -3.7, 3.7);
        Relay other = of(guest);
        other.flightLevel = guest.level();
        other.flightTicks = 0;
        other.boostTicks = t < 20 ? 0 : (int)(t * .63);

        other.previous = guest.position();
        mark(guest, -2 - 256 * other.boostTicks);
        guest.setOnGround(false);
        guest.setDeltaMovement(velocity.x, up, velocity.z);
        guest.syncVelocity = true;
        holder.getCooldowns().addCooldown(stack, 9);
        if (t == 100) {
            holder.setDeltaMovement(look.scale(-1.05).add(0, .4, 0));
            holder.syncVelocity = true;
        }
        burst(holder.level(), origin.add(0, .7, 0), 50);
        holder.level().playSound(null, holder.blockPosition(), SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1, .75f);
        if (t >= 60) holder.level().playSound(null, holder.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, .9f, 1.25f);
    }

    private void fly(ServerPlayer p) {
        if (flightLevel != p.level() || p.isPassenger() || ++flightTicks > 160 || p.isFallFlying()) {
            reset(p);
            return;
        }
        Vec3 point = p.position();
        Vec3 delta = point.subtract(previous);
        if (delta.lengthSqr() > 144) { reset(p); return; }
        if (flightTicks > 2 && p.horizontalCollision) boostTicks = 0;
        mark(p, -2 - flightTicks - 256 * boostTicks);
        p.resetFallDistance();
        for (ServerPlayer catcher : flightLevel.players()) {
            if (catcher == p || of(catcher).catchTicks <= 0 || catcher.distanceToSqr(p) > 100) continue;
            Vec3 eye = catcher.getEyePosition();
            Vec3 start = previous.add(0, .85, 0);
            double t = Math.clamp(eye.subtract(start).dot(delta) / Math.max(.001, delta.lengthSqr()), 0, 1);
            Vec3 hit = start.add(delta.scale(t));
            if (hit.distanceToSqr(eye) > 12.25 || hit.subtract(eye).dot(catcher.getLookAngle()) < -.35) continue;
            if (flightLevel.clip(new ClipContext(eye, hit, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, catcher)).getType() == HitResult.Type.MISS && of(catcher).pack(catcher, p)) return;
        }
        for (int i = 0; i < 4; i++) {
            Vec3 trail = previous.add(delta.scale(i * .25));
            flightLevel.sendParticles(ParticleTypes.FALLING_WATER, trail.x, trail.y + .75, trail.z, 4, .15, .18, .15, .03);
        }
        if (flightTicks > 2 && (p.onGround() || p.isInWater() || p.isInLava())) {
            burst(flightLevel, point, 84);
            flightLevel.playSound(null, p.blockPosition(), SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1, .64f);
            reset(p);
            return;
        }
        previous = point;
    }

    // Player travel is integrated by the owning client. Offset horizontal drag for a
    // limited number of ticks without ever replacing vanilla vertical gravity.
    public static void glide(Player p, int pose) {
        int data = -pose - 2;
        int age = data & 255;
        if (age >= (data >>> 8) || p.onGround() || p.isInWater() || p.horizontalCollision || p.isFallFlying()) return;
        Vec3 v = p.getDeltaMovement();
        double horizontal = v.horizontalDistance();
        if (horizontal < .05) return;
        double scale = Math.min(1 / .91, 3.7 / horizontal);
        p.setDeltaMovement(v.x * scale, v.y, v.z * scale);
    }

    private static void burst(ServerLevel level, Vec3 pos, int count) {
        level.sendParticles(ParticleTypes.SPLASH, pos.x, pos.y + .2, pos.z, count, .55, .28, .55, .32);
        level.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y + .3, pos.z, count / 5, .34, .19, .34, .05);
    }
}
