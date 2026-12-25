package com.xiaofang404.danmakuportal;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.lifecycle.ClientStartedEvent;
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = DanmakuPortal.MODID, dist = Dist.CLIENT)
public final class DanmakuPortalClient {
    private final Path path = FMLPaths.CONFIGDIR.get().resolve("danmakuportal.properties");
    final Webhook webhook = new Webhook();
    final Spirits spirits = new Spirits();
    private KeyMapping settings;
    private ClientLevel world;
    Config config = Config.defaults();
    String error = "";

    public DanmakuPortalClient(IEventBus bus, ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (mod, parent) -> new PortalScreen(parent, this));
        bus.addListener(this::keys);
        NeoForge.EVENT_BUS.addListener(this::start);
        NeoForge.EVENT_BUS.addListener(this::stop);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(spirits::extract);
        NeoForge.EVENT_BUS.addListener(SpiritRenderer::submit);
    }

    private void keys(RegisterKeyMappingsEvent event) {
        settings = new KeyMapping("key.danmakuportal.settings", InputConstants.KEY_K, KeyMapping.Category.MISC);
        event.register(settings);
    }

    private void start(ClientStartedEvent event) {
        try {
            config = Config.load(path);
        } catch (IOException | IllegalArgumentException e) {
            error = "配置无效或不可读，服务已关闭，请检查配置文件";
            return;
        }
        try {
            webhook.apply(config);
        } catch (IOException e) {
            error = "监听失败，请检查端口 " + config.port() + " 是否被占用";
        }
    }

    boolean save(Config next) {
        boolean restore = webhook.running();
        try {
            webhook.apply(next);
            next.save(path);
            config = next;
            error = "";
            return true;
        } catch (IOException e) {
            error = "保存或监听失败，请检查端口和配置目录";
            try {
                if (restore) webhook.apply(config);
                else webhook.stopListener();
            } catch (IOException ignored) {
                error = "监听失败且旧端口不可用，请更换端口";
            }
            return false;
        }
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel current = mc.player == null ? null : mc.level;
        if (world != current) {
            world = current;
            webhook.worldChanged(world != null);
            spirits.clear();
        }
        if (world == null) return;
        while (settings.consumeClick()) {
            if (mc.gui.screen() == null) mc.gui.setScreen(new PortalScreen(null, this));
        }
        if (mc.isPaused()) return;
        for (int i = 0; i < 10; i++) {
            Danmaku message = webhook.poll();
            if (message == null) break;
            spirits.receive(message, mc.player);
        }
        spirits.tick(mc.player);
        webhook.active(spirits.size());
    }

    private void stop(ClientStoppingEvent event) {
        webhook.close();
        spirits.close();
    }
}
