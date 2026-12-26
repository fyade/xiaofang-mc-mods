package com.xiaofang404.mod00003;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** 直接识别世界里的物品，不更改堆叠、附魔或存档数据。 */
final class TntItems {
    private static final TagKey<Item> FOOD = TagKey.create(Registries.ITEM,
            Identifier.fromNamespaceAndPath(Mod00003.MODID, "blast_food"));

    private TntItems() {}

    static boolean consumable(ItemStack stack) {
        return stack.is(FOOD) || stack.has(DataComponents.CONSUMABLE) || stack.is(Items.POTION);
    }

    static boolean armor(ItemStack stack) {
        return stack.is(ItemTags.ARMOR_ENCHANTABLE) || stack.is(Items.ELYTRA);
    }

    static boolean launcher(ItemStack stack) {
        return stack != null && (stack.is(Items.BOW) || stack.is(Items.CROSSBOW));
    }

    static String throwableKind(ItemStack stack) {
        if (stack.is(Items.SNOWBALL)) return "snowball";
        if (stack.is(ItemTags.EGGS)) return "egg";
        if (stack.is(Items.ENDER_PEARL)) return "pearl";
        if (stack.is(Items.EXPERIENCE_BOTTLE)) return "experience";
        if (stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION)) return "thrown_potion";
        return null;
    }

    static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;
        if (!stack.has(Mod00003.EXPLOSIVE.get())) {
            String kind = hintKind(stack);
            if (kind != null) {
                event.getToolTip().add(Component.translatable("item.mod00003.tnt_" + kind + ".hint")
                        .withStyle(ChatFormatting.GOLD));
            }
        }
        event.getToolTip().add(Component.translatable("item.mod00003.universal.hint").withStyle(ChatFormatting.RED));
    }

    private static String hintKind(ItemStack stack) {
        if (stack.is(ItemTags.SWORDS)) return "sword";
        if (stack.is(ItemTags.AXES)) return "axe";
        if (stack.is(ItemTags.SPEARS)) return "spear";
        if (stack.is(Items.MACE)) return "mace";
        if (stack.is(Items.TRIDENT)) return "trident";
        if (stack.is(Items.SHIELD)) return "shield";
        if (armor(stack)) return stack.is(Items.ELYTRA) ? "elytra" : "armor";
        if (launcher(stack)) return stack.is(Items.BOW) ? "bow" : "crossbow";
        if (stack.is(ItemTags.ARROWS)) return stack.is(Items.ARROW) ? "arrow" : "special_arrow";
        if (stack.is(ItemTags.PICKAXES)) return "pickaxe";
        if (stack.is(ItemTags.SHOVELS)) return "shovel";
        if (stack.is(ItemTags.HOES)) return "hoe";
        if (stack.is(Items.SHEARS)) return "shears";
        if (stack.is(Items.FISHING_ROD)) return "fishing_rod";
        if (consumable(stack)) return stack.is(Items.POTION) ? "potion" : "food";
        return throwableKind(stack);
    }
}
