package com.xiaofang404.mod00003;

import java.util.function.Supplier;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Unit;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(Mod00003.MODID)
public final class Mod00003 {
    public static final String MODID = "mod00003";
    private static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, MODID);
    // 仅用于读取旧版合成物品并避免重复显示说明。实际玩法按物品类型判断。
    static final Supplier<DataComponentType<Unit>> EXPLOSIVE = COMPONENTS.register("explosive",
            () -> DataComponentType.<Unit>builder().persistent(Unit.CODEC).networkSynchronized(Unit.STREAM_CODEC).build());

    public Mod00003(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SYNCED, BlastConfig.SPEC, "mod00003-synced.toml");
        COMPONENTS.register(modBus);
        IEventBus events = NeoForge.EVENT_BUS;
        events.addListener(TntItems::onTooltip);
        events.addListener(CombatEffects::onDamage);
        events.addListener(CombatEffects::onFinishUsing);
        events.addListener(EventPriority.LOWEST, CombatEffects::onFishing);
        events.addListener(EventPriority.LOWEST, UniversalEffects::onToss);
        events.addListener(UniversalEffects::beforeItemTick);
        events.addListener(UniversalEffects::afterItemTick);
        events.addListener(EventPriority.LOWEST, ProjectileEffects::onImpact);
        events.addListener(ProjectileEffects::onTick);
        events.addListener(ProjectileEffects::afterLevelTick);
        events.addListener(ProjectileEffects::onUnload);
    }
}
