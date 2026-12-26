package com.xiaofang404.mod00003;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

final class ProjectileEffects {
    private static final String SPENT = Mod00003.MODID + ":spent";
    // 仅服务端线程访问。等本刻原版命中结算完毕，再处理爆炸，避免打断附魔、传送和药效。
    private static final Map<ServerLevel, List<Impact>> PENDING = new IdentityHashMap<>();

    private ProjectileEffects() {}

    private record Impact(Blast blast, Projectile shot, Vec3 position, float power, UUID ownerId, boolean consumeArrow) {
        void detonate(ServerLevel level) {
            if (consumeArrow && !shot.isRemoved()) shot.discard();
            blast.detonate(level, shot, position, power, ownerId);
        }
    }

    static void onImpact(ProjectileImpactEvent event) {
        Projectile shot = event.getProjectile();
        if (!(shot.level() instanceof ServerLevel level) || shot.isRemoved() || !Blast.enabled(level)) return;

        var data = shot.getPersistentData();
        if (data.getBooleanOr(SPENT, false)) return;
        // 插地、反弹和忠诚返回都会改变速度，不能延迟到刻末采样。
        KineticEnergy energy = KineticEnergy.projectile(shot);
        Blast blast;
        float power;
        boolean consumeArrow = false;
        if (shot instanceof AbstractArrow arrow) {
            if (!supported(arrow)) return;
            blast = Blast.WARHEAD;
            consumeArrow = !(arrow instanceof ThrownTrident);
            ItemStack weapon = arrow.getWeaponItem();
            power = BlastConfig.arrowPower(arrow.getPickupItemStackOrigin().getItem(),
                    TntItems.launcher(weapon) ? weapon.getItem() : null, energy);
        } else if (shot instanceof ItemSupplier thrown && !thrown.getItem().isEmpty()) {
            blast = Blast.THROWABLE;
            power = BlastConfig.power(blast, thrown.getItem().getItem(), energy);
        } else if (shot instanceof WindCharge) {
            blast = Blast.THROWABLE;
            power = BlastConfig.power(blast, Items.WIND_CHARGE, energy);
        } else return;

        // 穿透和三叉戟回程不重复引爆。
        if (power <= 0) return;
        data.putBoolean(SPENT, true);
        // 原版处理命中后可能移除投射物或改变所有者，在碰撞时固定本次保护对象。
        Entity owner = shot.getOwner();
        Impact impact = new Impact(blast, shot, event.getRayTraceResult().getLocation(), power,
                owner == null ? null : owner.getUUID(), consumeArrow);
        PENDING.computeIfAbsent(level, ignored -> new ArrayList<>()).add(impact);
    }

    private static boolean supported(AbstractArrow arrow) {
        return arrow instanceof ThrownTrident || arrow.getPickupItemStackOrigin().is(ItemTags.ARROWS);
    }

    static void afterLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            List<Impact> impacts = PENDING.remove(level);
            if (impacts != null) impacts.forEach(impact -> impact.detonate(level));
        }
    }

    static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) PENDING.remove(level);
    }

    static void onTick(EntityTickEvent.Post event) {
        if (event.getEntity() instanceof AbstractArrow arrow && arrow.level() instanceof ServerLevel level
                && arrow.tickCount % 2 == 0 && !arrow.isRemoved() && arrow.getDeltaMovement().lengthSqr() > 0.01
                && supported(arrow)
                && !arrow.getPersistentData().getBooleanOr(SPENT, false) && Blast.enabled(level)) {
            level.sendParticles(ParticleTypes.FLAME, arrow.getX(), arrow.getY(), arrow.getZ(), 2, 0.04, 0.04, 0.04, 0.01);
        }
    }
}
