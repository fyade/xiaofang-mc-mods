package com.xiaofang404.mod00003;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

// Only referenced by client mixins. Render state can be reused for a different player next frame.
public final class BucketFrames {
    public static final Set<ItemStackRenderState> COSTUMES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Identifier SUIT = Identifier.fromNamespaceAndPath("mod00003", "costume");

    public static void head(ItemStackRenderState state, ItemStack stack) {
        if (SUIT.equals(stack.get(DataComponents.ITEM_MODEL))) COSTUMES.add(state);
        else COSTUMES.remove(state);
    }

    public static ItemStack animate(ItemStack stack) {
        Identifier id = stack.get(DataComponents.ITEM_MODEL);
        if (id == null || !"mod00003".equals(id.getNamespace())) return stack;
        var viewer = Minecraft.getInstance().player;
        if (viewer == null) return stack;
        int t = viewer.tickCount;
        int frame = switch (id.getPath()) {
            case "cow_bucket", "pig_bucket", "chicken_bucket" -> pose(t % 84);
            case "sprinkler_bucket", "leak" -> t / 2 % 4;
            case "pond" -> t / 3 % 8;
            case "jet_bucket", "straw_bucket" -> t / 4 % 4;
            default -> 0;
        };
        if (frame == 0) return stack;
        ItemStack visual = stack.copy();
        visual.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("mod00003", id.getPath() + "_" + frame));
        return visual;
    }

    private static int pose(int tick) {
        if (tick < 12) return (tick / 2) % 2 == 0 ? 7 : 6;
        if (tick < 18) return 0;
        if (tick < 21) return 1;
        if (tick < 32) return 2;
        if (tick < 35) return 1;
        if (tick < 38 || tick == 72) return 5;
        if (tick < 42) return 3;
        if (tick < 56) return 4;
        if (tick < 59) return 3;
        return 0;
    }
}
