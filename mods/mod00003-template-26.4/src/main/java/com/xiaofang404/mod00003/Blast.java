package com.xiaofang404.mod00003;

import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

/** 统一管理各类改造的威力、地形影响和战利品保护。 */
enum Blast {
    SWORD(2), AXE(3, Level.ExplosionInteraction.TNT), SMASH(5), SPEAR(2.5F),
    WARHEAD(4, Level.ExplosionInteraction.TNT), LAUNCHER(2), THROWABLE(1.5F),
    SHIELD(2.5F), ARMOR(1.5F), MEAL(2), FISHING(2), MINING(8), UNIVERSAL(1.25F);

    final float referencePower;
    private final Level.ExplosionInteraction interaction;

    Blast(float power) {
        this(power, Level.ExplosionInteraction.NONE);
    }

    Blast(float power, Level.ExplosionInteraction interaction) {
        this.referencePower = power;
        this.interaction = interaction;
    }

    static boolean enabled(ServerLevel level) {
        return level.getGameRules().get(GameRules.TNT_EXPLODES);
    }

    void trigger(ServerLevel level, LivingEntity user, Vec3 position, ItemStack item, KineticEnergy energy) {
        // 吃喝共用 MEAL，只有实际吃完食物时才排除食用者。投掷、近战和喝药照常结算。
        boolean eating = this == MEAL && item.has(DataComponents.FOOD);
        detonate(level, user, position, BlastConfig.power(this, item.getItem(), energy), user.getUUID(), eating);
    }

    void detonate(ServerLevel level, Entity source, Vec3 position, float power, UUID ownerId) {
        detonate(level, source, position, power, ownerId, false);
    }

    private void detonate(ServerLevel level, Entity source, Vec3 position, float power, UUID ownerId, boolean eating) {
        if (power <= 0 || !enabled(level)) return;
        Entity actor = this == UNIVERSAL && ownerId != null ? level.getEntity(ownerId) : source;
        if (actor instanceof Player user) {
            // 交互对象和丢出的物品不受波及，伤害归属及队伍保护始终按操作者判定。
            Entity excluded = eating || source != user ? source : null;
            level.explode(excluded, level.damageSources().explosion(user, user),
                    new ProtectedDamage(user, ownerId), position, power, false, interaction);
        } else {
            level.explode(source, null, new ProtectedDamage(source, ownerId), position, power, false, interaction);
        }
    }

    // NONE 仅限制方块破坏。伤害事件结束时，死者的物品和经验可能已经在地上。
    private static final class ProtectedDamage extends EntityBasedExplosionDamageCalculator {
        private final UUID ownerId;
        private final Entity source;
        private final float selfDamage = (float) BlastConfig.SELF_DAMAGE.getAsDouble();
        private final float selfKnockback = (float) BlastConfig.SELF_KNOCKBACK.getAsDouble();

        ProtectedDamage(Entity source, UUID ownerId) {
            super(source);
            this.source = source;
            this.ownerId = ownerId;
        }

        private boolean isOwner(Entity entity) {
            return entity instanceof Player && entity.getUUID().equals(ownerId);
        }

        private static boolean isLoot(Entity entity) {
            return entity instanceof ItemEntity || entity instanceof ExperienceOrb;
        }

        @Override
        public boolean shouldDamageEntity(Explosion explosion, Entity entity) {
            return !isLoot(entity) && (isOwner(entity) ? selfDamage > 0 : source.doTeamsAllowDamage(entity))
                    && super.shouldDamageEntity(explosion, entity);
        }

        @Override
        public float getEntityDamageAmount(Explosion explosion, Entity entity, float exposure) {
            float damage = super.getEntityDamageAmount(explosion, entity, exposure);
            return isOwner(entity) ? damage * selfDamage : damage;
        }

        @Override
        public float getKnockbackMultiplier(Entity entity) {
            if (isLoot(entity)) return 0;
            return super.getKnockbackMultiplier(entity) * (isOwner(entity) ? selfKnockback : 1);
        }
    }
}
