package com.xiaofang404.mod00003;

import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownExperienceBottle;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 相对动能 E/E₀。同种物品质量不变，½m 在比值中约去，剩下 v²/v₀²。
 * 速度单位为格/刻。没有独立运动实体的动作使用原版动作参数估算，叠加身体平移动能。
 */
record KineticEnergy(double ratio) {
    private static final double BODY_SPEED = 0.45;
    private static final double SMASH_SPEED = 1.25;
    private static final double HOOK_SPEED = 0.35;
    private static final double MINING_SPEED = 6.0;

    KineticEnergy {
        if (!Double.isFinite(ratio) || ratio < 0) ratio = 0;
    }

    static KineticEnergy projectile(Projectile shot) {
        double referenceSpeed = switch (shot) {
            case ThrownTrident ignored -> 2.5;
            case AbstractArrow ignored -> 3.0;
            case AbstractThrownPotion ignored -> 0.5;
            case ThrownExperienceBottle ignored -> 0.7;
            default -> 1.5; // 雪球、鸡蛋、末影珍珠
        };
        return new KineticEnergy(shot.getDeltaMovement().lengthSqr() / square(referenceSpeed));
    }

    static KineticEnergy strike(LivingEntity attacker, boolean smash) {
        double swing = attacker instanceof Player player ? player.getAttackStrengthScale(0.5F) : 1.0;
        return new KineticEnergy(square(swing) + motion(attacker, smash ? SMASH_SPEED : BODY_SPEED));
    }

    static KineticEnergy incoming(DamageSource source, LivingEntity attacker) {
        if (source.getDirectEntity() instanceof Projectile shot) return projectile(shot);
        return strike(attacker, source.is(DamageTypes.MACE_SMASH));
    }

    // 完成一次吃喝或收竿代表一次标准动作，静止使用时仍有原本的效果。
    static KineticEnergy action(LivingEntity user) {
        return new KineticEnergy(1 + motion(user, BODY_SPEED));
    }

    static KineticEnergy tossed(double speedSquared) {
        return new KineticEnergy(speedSquared / square(0.45));
    }

    static KineticEnergy reel(Player player, FishingHook hook) {
        return new KineticEnergy(1 + motion(player, BODY_SPEED)
                + hook.getDeltaMovement().lengthSqr() / square(HOOK_SPEED));
    }

    static KineticEnergy mining(Player player, BlockState state, BlockPos pos) {
        double speed = Math.max(0, player.getDestroySpeed(state, pos));
        return new KineticEnergy(square(speed / MINING_SPEED) + motion(player, BODY_SPEED));
    }

    private static double motion(LivingEntity entity, double referenceSpeed) {
        return entity.getKnownMovement().lengthSqr() / square(referenceSpeed);
    }

    private static double square(double value) {
        return value * value;
    }
}
