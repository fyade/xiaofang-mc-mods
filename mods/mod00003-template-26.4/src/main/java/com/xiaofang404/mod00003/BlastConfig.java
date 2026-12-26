package com.xiaofang404.mod00003;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.ModConfigSpec.ConfigValue;

/** 每个物品注册独立的配置项。只缓存配置句柄，数值随服务器配置重载。 */
final class BlastConfig {
    private static final Map<Identifier, Settings> ITEMS = new HashMap<>();
    private static final Map<Blast, Settings> FALLBACK = new EnumMap<>(Blast.class);
    private static final ConfigValue<List<? extends String>> EXTRA_ITEMS;
    private static final Map<Identifier, Settings> EXTRA_SETTINGS = new HashMap<>();
    private static List<? extends String> lastEntries = List.of();
    static final ModConfigSpec SPEC;
    static final ModConfigSpec.DoubleValue SELF_DAMAGE;
    static final ModConfigSpec.DoubleValue SELF_KNOCKBACK;

    static {
        var builder = new ModConfigSpec.Builder();
        builder.push("safety");
        SELF_DAMAGE = builder.comment("自己触发的爆炸伤害比例，0 为免伤，1 为原伤害。")
                .defineInRange("selfDamageMultiplier", 0.25, 0.0, 1.0);
        SELF_KNOCKBACK = builder.comment("自己触发的爆炸击退比例，0 为免击退，1 为原击退。")
                .defineInRange("selfKnockbackMultiplier", 0.0, 0.0, 1.0);
        builder.pop();

        builder.comment("每个物品单独设置。威力 = min(maxPower, basePower × kineticMultiplier × 相对动能)。",
                "三个数均为非负数，任一为 0 可关闭该物品的增强。过高的上限会导致卡顿。",
                "采集工具的威力表示额外开采格数，受 3×3 范围限制。").push("items");
        register(builder, Blast.WARHEAD, "arrow", "spectral_arrow", "tipped_arrow", "trident");
        register(builder, Blast.LAUNCHER, "bow", "crossbow");
        register(builder, Blast.THROWABLE, "snowball", "egg", "brown_egg", "blue_egg", "ender_pearl",
                "experience_bottle", "splash_potion", "lingering_potion");
        register(builder, Blast.SMASH, "mace");
        register(builder, Blast.SHIELD, "shield");
        register(builder, Blast.FISHING, "fishing_rod");
        register(builder, Blast.MINING, "shears");
        for (String material : new String[]{"wooden", "stone", "copper", "iron", "golden", "diamond", "netherite"}) {
            register(builder, Blast.SWORD, material + "_sword");
            register(builder, Blast.AXE, material + "_axe");
            register(builder, Blast.SPEAR, material + "_spear");
            register(builder, Blast.MINING, material + "_pickaxe", material + "_shovel", material + "_hoe");
        }
        register(builder, Blast.ARMOR, "elytra", "turtle_helmet");
        for (String material : new String[]{"leather", "chainmail", "copper", "iron", "golden", "diamond", "netherite"}) {
            register(builder, Blast.ARMOR, material + "_helmet", material + "_chestplate",
                    material + "_leggings", material + "_boots");
        }
        register(builder, Blast.MEAL, "potion", "apple", "baked_potato", "beef", "beetroot", "beetroot_soup",
                "bread", "carrot", "chicken", "chorus_fruit", "cod", "cooked_beef", "cooked_chicken", "cooked_cod",
                "cooked_mutton", "cooked_porkchop", "cooked_rabbit", "cooked_salmon", "cookie", "dried_kelp",
                "enchanted_golden_apple", "glow_berries", "golden_apple", "golden_carrot", "melon_slice",
                "mushroom_stew", "mutton", "poisonous_potato", "porkchop", "potato", "pufferfish", "pumpkin_pie",
                "rabbit", "rabbit_stew", "rotten_flesh", "salmon", "spider_eye", "suspicious_stew", "sweet_berries",
                "tropical_fish");
        builder.pop();
        // 数据包通过标签添加的其他物品使用对应类别的可配置默认值。
        builder.push("fallback");
        for (Blast type : Blast.values()) {
            FALLBACK.put(type, settings(builder, type.name().toLowerCase(Locale.ROOT), type));
        }
        builder.pop();
        builder.push("extra");
        EXTRA_ITEMS = builder.comment("清单外物品按 ID 单独设定，每项格式为 物品ID,基础威力,动能倍率,威力上限",
                        "例如 [\"minecraft:stick,2,1,5\", \"minecraft:dirt,1,0.5,3\"]")
                .defineListAllowEmpty("items", List.<String>of(), () -> "minecraft:stick,2,1,5",
                        value -> value instanceof String line && parseEntry(line) != null);
        builder.pop();
        SPEC = builder.build();
    }

    private BlastConfig() {}

    private record Settings(Supplier<Number> basePower, Supplier<Number> kineticMultiplier,
                            Supplier<Number> maxPower, boolean miningUnits) {
        float power(KineticEnergy energy) {
            double scaled = basePower.get().doubleValue() * kineticMultiplier.get().doubleValue() * energy.ratio();
            return (float) Math.min(maxPower.get().doubleValue(), scaled);
        }
    }

    private static void register(ModConfigSpec.Builder builder, Blast type, String... names) {
        for (String name : names) {
            ITEMS.put(Identifier.withDefaultNamespace(name), settings(builder, name, type));
        }
    }

    private static Settings settings(ModConfigSpec.Builder builder, String name, Blast type) {
        builder.push(name);
        Settings settings = new Settings(number(builder, "basePower", type.referencePower),
                number(builder, "kineticMultiplier", 1.0), number(builder, "maxPower", type == Blast.MINING ? 8.0 : 12.0),
                type == Blast.MINING);
        builder.pop();
        return settings;
    }

    private static ConfigValue<Number> number(ModConfigSpec.Builder builder, String name, double initial) {
        return builder.<Number>define(name, initial, value -> value instanceof Number n && valid(n.doubleValue()));
    }

    static float power(Blast type, Item item, KineticEnergy energy) {
        Settings settings = settingsFor(type, item);
        // 采集工具的基础值是格数，不能直接把 8 格当成强度 8 的贴身爆炸。
        float power = settings.power(energy);
        return type == Blast.UNIVERSAL && settings.miningUnits() ? power * 0.25F : power;
    }

    // 箭决定最终上限，弓弩只贡献一次加成。禁用箭时发射器不能绕过该开关。
    static float arrowPower(Item ammo, Item launcher, KineticEnergy energy) {
        Settings arrow = settingsFor(Blast.WARHEAD, ammo);
        float base = arrow.power(energy);
        if (base <= 0 || launcher == null) return base;
        float bonus = power(Blast.LAUNCHER, launcher, energy);
        return (float) Math.min(arrow.maxPower().get().doubleValue(), (double) base + bonus);
    }

    private static Map.Entry<Identifier, Settings> parseEntry(String line) {
        String[] parts = line.split(",", -1);
        if (parts.length != 4) return null;
        Identifier id = Identifier.tryParse(parts[0].trim());
        if (id == null) return null;
        try {
            double base = Double.parseDouble(parts[1]);
            double multiplier = Double.parseDouble(parts[2]);
            double cap = Double.parseDouble(parts[3]);
            if (!valid(base) || !valid(multiplier) || !valid(cap)) return null;
            return Map.entry(id, new Settings(() -> base, () -> multiplier, () -> cap, false));
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static boolean valid(double value) {
        return value >= 0 && value <= Float.MAX_VALUE;
    }

    private static Settings settingsFor(Blast type, Item item) {
        Identifier id = BuiltInRegistries.ITEM.getKey(item);
        Settings explicit = ITEMS.get(id);
        if (explicit != null) return explicit;
        // 只在服务端结算威力。配置重载后重建索引，不在每次命中时解析字符串。
        List<? extends String> entries = EXTRA_ITEMS.get();
        if (entries != lastEntries) {
            EXTRA_SETTINGS.clear();
            for (String line : entries) {
                var entry = parseEntry(line);
                if (entry != null) EXTRA_SETTINGS.put(entry.getKey(), entry.getValue());
            }
            lastEntries = entries;
        }
        return EXTRA_SETTINGS.getOrDefault(id, FALLBACK.get(type));
    }
}
