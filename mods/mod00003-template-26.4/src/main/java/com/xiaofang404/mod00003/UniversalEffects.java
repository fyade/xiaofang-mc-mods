package com.xiaofang404.mod00003;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileItem;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** 通用爆破入口不依赖物品清单。只跟踪玩家主动丢出的实体，避免掉落物连锁。 */
public final class UniversalEffects {
    private static final Map<ItemEntity, Toss> THROWS = new WeakHashMap<>();

    private UniversalEffects() {}

    private static final class Toss {
        final UUID owner;
        double speedSquared;

        Toss(UUID owner) {
            this.owner = owner;
        }
    }

    public static void used(ServerPlayer player, ItemStack stack, Vec3 position, boolean onBlock) {
        if (stack.isEmpty() || player.isSpectator() || player.isUsingItem()) return;
        // 蓄力、进食、远程投射和钓鱼由原有事件在实际完成时结算。
        if (!onBlock && (stack.getItem() instanceof ProjectileItem || TntItems.throwableKind(stack) != null
                || stack.is(Items.FISHING_ROD) || TntItems.launcher(stack) || stack.is(Items.TRIDENT))) return;
        Blast.UNIVERSAL.trigger(player.level(), player, position, stack, KineticEnergy.action(player));
    }

    static void onToss(ItemTossEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && player.isAlive()
                && event.getEntity().getOwner() == player && Blast.enabled(player.level())) {
            THROWS.put(event.getEntity(), new Toss(player.getUUID()));
        }
    }

    public static void interacted(ServerPlayer player, ItemStack used, Entity target) {
        if (used.isEmpty() || player.isSpectator() || player.level() != target.level()) return;
        // 把交互对象排除在冲击波外，避免刚喂养、命名或剪毛的动物被直接炸死。
        float power = BlastConfig.power(Blast.UNIVERSAL, used.getItem(), KineticEnergy.action(player));
        Blast.UNIVERSAL.detonate(player.level(), target, target.position(), power, player.getUUID());
    }

    static void beforeItemTick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ItemEntity item) || !(item.level() instanceof ServerLevel)) return;
        Toss toss = THROWS.get(item);
        if (toss != null) toss.speedSquared = item.getDeltaMovement().lengthSqr();
    }

    static void afterItemTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof ItemEntity item) || !(item.level() instanceof ServerLevel level)) return;
        if (THROWS.isEmpty() || (!item.onGround() && !item.horizontalCollision && !item.verticalCollision
                && !item.isInWater() && !item.isInLava())) return;
        Toss toss = THROWS.remove(item);
        if (toss == null || item.isRemoved() || item.getItem().isEmpty() || !Blast.enabled(level)) return;
        float power = BlastConfig.power(Blast.UNIVERSAL, item.getItem().getItem(), KineticEnergy.tossed(toss.speedSquared));
        Blast.UNIVERSAL.detonate(level, item, item.position(), power, toss.owner);
    }
}
