package com.xiaofang404.mod00003;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;

public final class RelayVisuals {
    private static final Map<Player, Motion> POSES = new WeakHashMap<>();
    private static final class Motion {
        boolean loaded;
        int released = -100;
        int id = -1;
        ResolvableProfile skin;
    }

    public static Player player(AvatarRenderState state) {
        var level = Minecraft.getInstance().level;
        return level != null && level.getEntity(state.id) instanceof Player p ? p : null;
    }

    private static Motion motion(Player p) {
        Motion motion = POSES.computeIfAbsent(p, key -> new Motion());
        boolean loaded = RelayAccess.pose(p) > 0;
        if (motion.loaded && !loaded) motion.released = p.tickCount;
        motion.loaded = loaded;
        return motion;
    }

    public static int sinceRelease(Player p) {
        return p.tickCount - motion(p).released;
    }

    // Only the visual copy carries a profile. Inventory stacks stay ordinary iron buckets.
    public static ItemStack hand(ItemStack stack, ItemDisplayContext context, ItemOwner owner) {
        if (stack.getItem() != Items.BUCKET || !(owner instanceof Player player)) return stack;
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        if (context != (right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND)
                && context != (right ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND : ItemDisplayContext.THIRD_PERSON_LEFT_HAND))
            return stack;
        Motion motion = motion(player);
        int t = player.tickCount - motion.released;
        if (!motion.loaded && t >= 6) return stack;
        ItemStack copy = stack.copy();
        String model;
        if (motion.loaded) {
            int id = RelayAccess.pose(player) - 1;
            if (player.level().getEntity(id) instanceof Player rider) {
                if (motion.id != id) {
                    motion.id = id;
                    motion.skin = ResolvableProfile.createResolved(rider.getGameProfile());
                }
                copy.set(DataComponents.PROFILE, motion.skin);
            }
            int charge = player.isUsingItem() ? player.getTicksUsingItem() : 0;
            int stage = charge < 4 ? 0 : charge < 20 ? 1 : charge < 45 ? 2 : charge < 80 ? 3 : 4;
            int frame = (player.tickCount / (stage < 2 ? 4 : stage < 4 ? 2 : 1)) % 4;
            model = "relay_" + stage + "_" + frame;
        } else model = "pour_" + t / 2;
        copy.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("mod00003", model));
        return copy;
    }
}
