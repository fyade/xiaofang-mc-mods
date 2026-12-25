package com.xiaofang404.danmakuportal;

import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 每只精灵独立控制飞行。角度单位为度，时间单位为客户端 tick。 */
final class SpiritFlight {
    // 编号 = 列 × 3 + 层。每侧先排内侧一只、外侧上下两只，再填补空位。
    private static final int[] PAIR_ORDER = {0, 4, 5, 1, 2, 3, 6, 10, 11, 7, 8, 9};
    private final int slot;
    private final double speed;
    private final double phase;
    private double heading, candidate, bearing;
    private int waiting, idleTicks, blocked;
    private Vec3 previous, current;
    private Vec3 velocity = Vec3.ZERO;
    private boolean visible;
    private CameraType view = CameraType.FIRST_PERSON;
    private double lastYaw, yaw, lastPitch, pitch;
    private boolean oriented;

    SpiritFlight(int slot) {
        this.slot = slot;
        speed = ThreadLocalRandom.current().nextDouble(.30, .39);
        phase = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
    }

    boolean call(float yaw, int seat) {
        heading = yaw;
        waiting = 0;
        idleTicks = 0;
        if (current == null) bearing = heading + (seat % 2 == 0 ? -1 : 1) * 52;
        return visible && (!view.isFirstPerson() || Math.abs(wrap(frontAngle(seat) - bearing)) < 9);
    }

    private double frontAngle(int seat) {
        int side = seat % 2 == 0 ? -1 : 1;
        return heading + side * (seat / 2 == 1 ? 36 : 16);
    }

    boolean visible() {
        return visible;
    }

    Vec3 position(float partial) {
        return previous.lerp(current, partial);
    }

    float yaw(float partial) {
        return (float) Math.toRadians(lastYaw + (yaw - lastYaw) * partial);
    }

    float pitch(float partial) {
        return (float) Math.toRadians(lastPitch + (pitch - lastPitch) * partial);
    }

    // 相机切换时位置会瞬变。沿最短方向逐渐转身，不把相机旋转直接套到精灵上。
    private void lookAt(Vec3 focus) {
        Vec3 direction = focus.subtract(current);
        double horizontal = Math.hypot(direction.x, direction.z);
        double targetYaw = horizontal < .001 ? yaw : Math.toDegrees(Math.atan2(direction.x, direction.z));
        double limit = view.isFirstPerson() ? 24 : 85;
        double targetPitch = Math.clamp(-Math.toDegrees(Math.atan2(direction.y, horizontal)), -limit, limit);
        if (!oriented) {
            yaw = targetYaw;
            pitch = targetPitch;
            oriented = true;
        }
        lastYaw = yaw;
        lastPitch = pitch;
        yaw += Math.clamp(wrap(targetYaw - yaw) * .35, -16.0, 16.0);
        pitch += Math.clamp((targetPitch - pitch) * .35, -9.0, 9.0);
    }

    private static double wrap(double degrees) {
        return Math.IEEEremainder(degrees, 360);
    }

    private void watch(double yaw) {
        // 只对持续的大转向作出反应。扫视中途改变目标时重新等待。
        if (Math.abs(wrap(yaw - heading)) < 60) {
            waiting = 0;
        } else if (waiting == 0 || Math.abs(wrap(yaw - candidate)) > 12) {
            candidate = yaw;
            waiting = ThreadLocalRandom.current().nextInt(10, 31);
        } else if (--waiting == 0) {
            heading = yaw;
        }
    }

    boolean tick(LocalPlayer player, int seat, int time, CameraType cameraType, Vec3 camera) {
        if (view != cameraType) {
            view = cameraType;
            heading = player.getYRot();
            waiting = 0;
            // 保留当前的方位、位置和速度，连续切换也从飞行途中转向。
        }
        boolean group = !view.isFirstPerson();
        if (!group) watch(player.getYRot());
        Vec3 eye = player.getEyePosition();
        double wave = time * .046 + phase;
        boolean front = seat >= 0;
        double goal, radius, height;
        if (group) {
            // 每侧四列、每列三层。按精灵槽位排布，发言换座时合影阵形保持稳定。
            int pair = PAIR_ORDER[slot / 2];
            int side = slot % 2 == 0 ? -1 : 1;
            int column = pair / 3;
            int row = pair % 3;
            boolean selfie = view == CameraType.THIRD_PERSON_FRONT;
            double sway = selfie ? .045 : .16;
            double lateral = 1.12 + 1.18 * column + sway * Math.cos(wave);
            // 自拍向玩家身后展开，背视向玩家身前展开，外列离镜头稍远。
            double forward = (selfie ? -1 : 1) * ((selfie ? .12 : .62) + .33 * column);
            goal = player.getYRot() + Math.toDegrees(Math.atan2(side * lateral, forward));
            radius = Math.hypot(lateral, forward);
            double level = switch (row) {
                case 0 -> -.18;
                case 1 -> -1.04;
                default -> .83;
            };
            height = Math.max(player.position().y + .57, eye.y + level) + sway * Math.sin(wave * 1.4);
        } else if (front) {
            // 左右各三席，内侧上下错开，外侧居中。俯仰只改变少量高度。
            goal = frontAngle(seat);
            radius = (seat / 2 == 1 ? 3.55 : 3.15) + .10 * Math.sin(wave);
            double tilt = Math.clamp(-player.getXRot() * .012, -.36, .36);
            double center = eye.y + (seat / 2 - 1) * 1.08 - .05 + tilt;
            height = Math.max(player.position().y + .62, center) + .08 * Math.sin(wave * 1.6);
        } else {
            idleTicks++;
            // 两只一组在侧后方游荡，分层停留。部分精灵空闲一段时间后绕行一圈。
            int pair = slot / 2;
            int side = pair % 2 == 0 ? -1 : 1;
            double drift = Math.sin(time * .019 + pair * 2.4);
            goal = heading + side * (92 + (pair / 2 % 3) * 30 + (slot % 2) * 13 + 16 * drift);
            boolean orbit = slot % 5 == 0 && idleTicks > 120 && idleTicks <= 300;
            if (orbit) goal += side * (idleTicks - 120) * 2;
            radius = 3.7 + (pair / 6) * 1.35 + .52 * Math.cos(wave * .55);
            height = eye.y + (orbit ? 1.48 : .22 + .65 * Math.sin(wave * .59)) + .1 * Math.sin(wave * 1.7);
        }

        // 沿圆弧改变方位，避免掉头时直线穿过玩家。远离玩家后允许加速追赶。
        double turn = wrap(goal - bearing);
        double step = Math.toDegrees(speed / radius) * (front || group ? 1 : .62);
        bearing = wrap(bearing + Math.clamp(turn * .22, -step, step));
        double angle = Math.toRadians(bearing + (group ? 0 : 1.4 * Math.sin(wave)));
        Vec3 target = eye.add(-Math.sin(angle) * radius, height - eye.y, Math.cos(angle) * radius);
        if (!group && !front && slot % 3 == 1 && idleTicks % 180 >= 110) {
            // 在附近的方块上短暂停留，留出翅膀和浮动空间。
            var ground = trace(player, target, target.add(0, -2.2, 0));
            if (ground.getType() == HitResult.Type.BLOCK) {
                target = ground.getLocation().add(0, .55 + .06 * Math.sin(wave), 0);
            }
        }
        Vec3 safe = findSpace(player, eye, target, angle);
        if (safe == null) {
            // 狭窄处宁可临时隐藏，也不进入方块或挤到准星上。
            visible = false;
            return false;
        }
        move(player, safe, front || group);
        lookAt(group ? camera : eye);
        visible = true;
        return waiting == 0 && Math.abs(turn) < 9 && current.distanceToSqr(safe) < 1.0;
    }

    private static HitResult trace(LocalPlayer player, Vec3 from, Vec3 to) {
        return player.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player));
    }

    private static boolean clear(LocalPlayer player, Vec3 from, Vec3 to) {
        return player.level().noBlockCollision(player, new AABB(from, to).inflate(.32, .39, .32));
    }

    private static Vec3 findSpace(LocalPlayer player, Vec3 eye, Vec3 target, double angle) {
        // 先找目标点，再尝试抬高和横向绕开。遇墙时退到玩家这一侧。
        for (int i = 0; i < 5; i++) {
            double side = i == 2 ? .95 : i == 3 ? -.95 : 0;
            double height = i == 1 ? .85 : i == 4 ? -1.15 : 0;
            Vec3 end = target.add(side * Math.cos(angle), height, side * Math.sin(angle));
            var hit = trace(player, eye, end);
            if (hit.getType() != HitResult.Type.MISS) {
                Vec3 ray = end.subtract(eye);
                double reach = eye.distanceTo(hit.getLocation()) - .55;
                if (reach < 1.25) continue;
                end = eye.add(ray.normalize().scale(reach));
            }
            if (clear(player, end, end)) return end;
        }
        return null;
    }

    private void move(LocalPlayer player, Vec3 target, boolean front) {
        if (!visible || current.distanceToSqr(player.position()) > 144 || blocked >= 12) {
            // 初次出现、传送或被墙隔断时重新定位，禁止在两个位置间插值穿墙。
            previous = current = target;
            velocity = Vec3.ZERO;
            blocked = 0;
            return;
        }
        previous = current;
        Vec3 delta = target.subtract(current);
        double distance = delta.length();
        double limit = distance > 3 ? speed * 1.6 : front ? speed : speed * .8;
        Vec3 desired = delta.scale(Math.min(front ? .26 : .17, limit / Math.max(distance, .001)));
        velocity = velocity.lerp(desired, .48);
        Vec3 next = current.add(velocity);
        if (!clear(player, current, next)) {
            // 先沿墙滑动，随后尝试越过矮障碍物。
            next = current.add(velocity.x, velocity.y, 0);
            if (next.distanceToSqr(current) < .0001 || !clear(player, current, next)) {
                next = current.add(0, velocity.y, velocity.z);
            }
            if (next.distanceToSqr(current) < .0001 || !clear(player, current, next)) {
                next = current.add(0, .15, 0);
                if (!clear(player, current, next)) next = current;
            }
            velocity = next.subtract(current);
            blocked++;
        } else {
            blocked = 0;
        }
        current = next;
    }
}
