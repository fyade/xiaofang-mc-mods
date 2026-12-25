package com.xiaofang404.danmakuportal;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class PortalScreen extends Screen {
    private final Screen parent;
    private final DanmakuPortalClient portal;
    private boolean enabled, local, auth;
    private String port, token;
    private String notice = "";
    private int top;
    private Button authButton;

    PortalScreen(Screen parent, DanmakuPortalClient portal) {
        super(Component.literal("弹幕传送门 · Webhook 设置"));
        this.parent = parent;
        this.portal = portal;
        Config config = portal.config;
        enabled = config.enabled();
        local = config.localOnly();
        auth = config.requireToken();
        port = Integer.toString(config.port());
        token = config.token();
    }

    private Button button(int x, int y, int w, String text, Button.OnPress action) {
        return addRenderableWidget(Button.builder(Component.literal(text), action)
                .bounds(width / 2 - 148 + x, top + y, w, 20).build());
    }

    private static String label(String title, boolean value) {
        return title + (value ? "  开" : "  关");
    }

    @Override
    protected void init() {
        top = height / 2 - 104;
        button(0, 23, 144, label("Webhook 服务", enabled), b -> {
            enabled = !enabled;
            b.setMessage(Component.literal(label("Webhook 服务", enabled)));
        });
        EditBox input = addRenderableWidget(new EditBox(font, width / 2 + 67, top + 24, 80, 18,
                Component.literal("监听端口")));
        input.setMaxLength(5);
        input.setValue(port);
        input.setResponder(value -> port = value);
        button(0, 48, 144, label("仅允许本机访问", local), b -> {
            local = !local;
            if (!local) auth = true;
            b.setMessage(Component.literal(label("仅允许本机访问", local)));
            authButton.active = local;
            authButton.setMessage(Component.literal(label("令牌验证", auth)));
        });
        authButton = button(152, 48, 144, label("令牌验证", auth), b -> {
            auth = !auth;
            b.setMessage(Component.literal(label("令牌验证", auth)));
        });
        authButton.active = local;
        button(0, 88, 96, "复制地址", b -> {
            minecraft.keyboardHandler.setClipboard(address());
            notice = "已复制本机地址";
        });
        button(100, 88, 96, "复制令牌", b -> {
            minecraft.keyboardHandler.setClipboard(token);
            notice = token.equals(portal.config.token()) ? "已复制令牌" : "已复制新令牌，保存后生效";
        });
        button(200, 88, 96, "重新生成令牌", b -> {
            token = Config.newToken();
            notice = "已生成新令牌，保存后生效";
        });
        button(0, 184, 71, "测试弹幕", b -> preview(1));
        button(75, 184, 71, "测试 6 只", b -> preview(6));
        button(150, 184, 80, "保存并应用", b -> {
            try {
                if (!port.matches("[0-9]{1,5}")) throw new IllegalArgumentException();
                Config next = new Config(enabled, Integer.parseInt(port), local, auth, token);
                notice = portal.save(next) ? "设置已生效" : portal.error;
            } catch (IllegalArgumentException ex) {
                notice = "请输入 1 到 65535 之间的端口号";
            }
        });
        button(234, 184, 62, "返回", b -> onClose());
    }

    private void preview(int count) {
        if (minecraft.player == null || minecraft.level == null) {
            notice = "请先进入世界，再按 K 打开设置";
            return;
        }
        portal.spirits.preview(minecraft.player, count);
        minecraft.gui.setScreen(null);
    }

    private String address() {
        return "http://127.0.0.1:" + port + "/api/danmaku";
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        super.extractRenderState(g);
        int x = width / 2;
        g.centeredText(font, title, x, top + 4, 0xffffde94);
        g.text(font, "监听端口", x + 13, top + 29, 0xffffffff);
        g.centeredText(font, address(), x, top + 74, 0xffaeeaff);
        boolean running = portal.webhook.running();
        String state = running ? "运行中 · " + (portal.config.localOnly() ? "本机" : "所有网卡")
                + " · " + portal.config.port() : "已停止";
        g.centeredText(font, state, x, top + 116, running ? 0xff96f6bc : 0xffffab93);
        g.centeredText(font, "今日接收 " + portal.webhook.today() + "   活跃精灵 " + portal.spirits.size(),
                x, top + 132, 0xffeeeeee);
        g.centeredText(font, local ? "令牌仅在复制时写入剪贴板" : "所有网卡均可访问，请仅在可信局域网使用",
                x, top + 148, local ? 0xffbcbcbc : 0xffffbd75);
        g.centeredText(font, notice.isEmpty() ? portal.error : notice, x, top + 164, 0xffffde94);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
