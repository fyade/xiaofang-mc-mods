package com.xiaofang404.mod00003;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.ItemFishedEvent;

final class CombatEffects {
    private static final String ATTACK_READY = Mod00003.MODID + ":ready_at";
    private static final String DEFENSE_READY = Mod00003.MODID + ":defense_ready_at";
    private static final EquipmentSlot[] ARMOR = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private CombatEffects() {}

    static void onDamage(LivingDamageEvent.Post event) {
        DamageSource source = event.getSource();
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel level) || !Blast.enabled(level)
                || source.is(DamageTypeTags.IS_EXPLOSION)) return;

        if (source.getDirectEntity() instanceof LivingEntity attacker && event.getInflictedDamage() > 0) {
            ItemStack weapon = attacker.getMainHandItem();
            Blast attack = attackFor(weapon, source);
            if (attack != null) {
                float power = BlastConfig.power(attack, weapon.getItem(), KineticEnergy.strike(attacker, attack == Blast.SMASH));
                if (power > 0 && ready(attacker, ATTACK_READY, 20)) {
                    attack.detonate(level, attacker, target.position(), power, attacker.getUUID());
                }
            }
        }

        if (target.isAlive() && source.getEntity() instanceof LivingEntity enemy && enemy != target) {
            boolean blocked = event.getBlockedDamage() > 0 && target.getUseItem().is(Items.SHIELD);
            if (!blocked && event.getInflictedDamage() <= 0) return;
            KineticEnergy incoming = KineticEnergy.incoming(source, enemy);
            Blast defense = blocked ? Blast.SHIELD : Blast.ARMOR;
            float power = blocked ? BlastConfig.power(defense, Items.SHIELD, incoming) : armorPower(target, incoming);
            if (power > 0 && ready(target, DEFENSE_READY, blocked ? 20 : 60)) {
                defense.detonate(level, target, target.position(), power, target.getUUID());
            }
        }
    }

    private static Blast attackFor(ItemStack weapon, DamageSource source) {
        if (weapon.isEmpty()) return null;
        if (source.is(DamageTypes.MACE_SMASH) && weapon.is(Items.MACE)) return Blast.SMASH;
        if (!source.is(DamageTypes.PLAYER_ATTACK) && !source.is(DamageTypes.SPEAR)
                && !source.is(DamageTypes.MOB_ATTACK) && !source.is(DamageTypes.MOB_ATTACK_NO_AGGRO)) return null;
        if (weapon.is(ItemTags.SPEARS)) return Blast.SPEAR;
        if (weapon.is(ItemTags.AXES)) return Blast.AXE;
        return weapon.is(ItemTags.SWORDS) ? Blast.SWORD : Blast.UNIVERSAL;
    }

    // 按本次来袭动能选择实际威力最高的一件，沿用多件不叠加规则。
    private static float armorPower(LivingEntity wearer, KineticEnergy energy) {
        float strongest = 0;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack gear = wearer.getItemBySlot(slot);
            if (TntItems.armor(gear)) {
                strongest = Math.max(strongest, BlastConfig.power(Blast.ARMOR, gear.getItem(), energy));
            }
        }
        return strongest;
    }

    // 先记冷却再引爆，横扫和多件护甲都只结算一次。
    private static boolean ready(LivingEntity user, String key, int ticks) {
        long now = user.level().getGameTime();
        var data = user.getPersistentData();
        if (now < data.getLongOr(key, 0L)) return false;
        data.putLong(key, now + ticks);
        return true;
    }

    static void onFinishUsing(LivingEntityUseItemEvent.Finish event) {
        ItemStack used = event.getItem();
        LivingEntity user = event.getEntity();
        if (TntItems.consumable(used) && user.level() instanceof ServerLevel level) {
            Blast.MEAL.trigger(level, user, user.position(), used, KineticEnergy.action(user));
        }
    }

    static void onFishing(ItemFishedEvent event) {
        Player player = event.getEntity();
        if (player.level() instanceof ServerLevel level) {
            ItemStack rod = player.getMainHandItem();
            if (!rod.is(Items.FISHING_ROD)) rod = player.getOffhandItem();
            if (rod.is(Items.FISHING_ROD)) {
                var hook = event.getHookEntity();
                Blast.FISHING.trigger(level, player, hook.position(), rod, KineticEnergy.reel(player, hook));
            }
        }
    }
}
