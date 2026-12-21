package com.xiaofang404.mod00003;

import java.util.function.Supplier;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

@Mod(Mod00003.MODID)
public class Mod00003 {
    public static final String MODID = "mod00003";

    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, MODID);
    public static final Supplier<AttachmentType<Integer>> RELAY_POSE = ATTACHMENTS.register(
            "relay_pose", () -> AttachmentType.builder(() -> 0).sync(ByteBufCodecs.VAR_INT).build());

    public Mod00003(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
    }
}
