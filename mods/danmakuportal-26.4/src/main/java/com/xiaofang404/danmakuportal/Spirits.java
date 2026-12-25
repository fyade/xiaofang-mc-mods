package com.xiaofang404.danmakuportal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;

final class Spirits implements AutoCloseable {
    static final ContextKey<List<Frame>> FRAMES = new ContextKey<>(
            Identifier.fromNamespaceAndPath(DanmakuPortal.MODID, "spirits"));
    private static final int LIMIT = 24;
    private static final int FRONT = 6;
    private static final int SHORT_TICKS = 160;
    private static final int PAGE_TICKS = 65;
    private static final int LIFE = 600;
    private static final int[] COLORS = {0xfffea544, 0xff7abcdc, 0xffff91bb, 0xff63dea4, 0xffb49afa};
    private final LinkedHashMap<String, Spirit> active = new LinkedHashMap<>();
    private final Avatars avatars = new Avatars();
    private int ticks;
    private long nextPreview;

    record Line(FormattedCharSequence text, int width) {}
    record Frame(Vec3 position, Avatars.Face face, float phase, float scale, float yaw, float pitch, float reaction,
                 FormattedCharSequence name, int nameWidth, List<Line> lines, int width) {}

    private static final class Spirit {
        final int slot;
        final SpiritFlight flight;
        int preview = -1;
        int seat = -1;
        int shown = -1;
        String url;
        Avatars.Face face;
        int age, sinceMessage;
        FormattedCharSequence name;
        int nameWidth;
        List<Line> lines;

        Spirit(int slot) {
            this.slot = slot;
            flight = new SpiritFlight(slot);
        }

        void leaveFront() {
            seat = -1;
            shown = -1;
        }

        int duration() {
            return lines.size() <= 3 ? SHORT_TICKS : ((lines.size() + 2) / 3) * PAGE_TICKS;
        }
    }

    // active 按最后发言时间排列。只替换最早的发言者，其余精灵不换位。
    private int reserveSeat() {
        boolean[] used = new boolean[FRONT];
        Spirit oldest = null;
        for (Spirit other : active.values()) {
            if (other.seat < 0) continue;
            used[other.seat] = true;
            if (oldest == null) oldest = other;
        }
        for (int i = 0; i < FRONT; i++) if (!used[i]) return i;
        int seat = oldest.seat;
        oldest.leaveFront();
        return seat;
    }

    void preview(LocalPlayer player, int count) {
        for (int i = 0; i < count; i++) {
            long sequence = nextPreview++;
            int index = (int) (sequence % PreviewProfiles.COUNT);
            Danmaku message = PreviewProfiles.message(sequence, index);
            receive(message, player);
            active.get(message.userId()).preview = index;
        }
    }

    void receive(Danmaku message, LocalPlayer player) {
        Spirit spirit = active.remove(message.userId());
        if (spirit == null) {
            if (active.size() >= LIMIT) active.pollFirstEntry();
            boolean[] taken = new boolean[LIMIT];
            for (Spirit other : active.values()) taken[other.slot] = true;
            int slot = 0;
            while (taken[slot]) slot++;
            spirit = new Spirit(slot);
        }
        if (spirit.seat < 0) spirit.seat = reserveSeat();
        // 新弹幕以此刻的视野为准，连发保留座位和当前飞行进度。
        spirit.shown = spirit.flight.call(player.getYRot(), spirit.seat) ? 0 : -1;
        if (!message.avatar().isBlank() || spirit.url == null) spirit.url = message.avatar();
        var font = Minecraft.getInstance().font;
        String nickname = font.plainSubstrByWidth(message.nickname(), 92);
        spirit.name = Component.literal(nickname).getVisualOrderText();
        spirit.nameWidth = font.width(spirit.name);
        spirit.lines = font.split(Component.literal(message.content()), 108).stream()
                .map(line -> new Line(line, font.width(line))).toList();
        spirit.sinceMessage = 0;
        active.put(message.userId(), spirit);
    }

    void tick(LocalPlayer player) {
        ticks++;
        Minecraft mc = Minecraft.getInstance();
        var view = mc.options.getCameraType();
        Vec3 camera = mc.gameRenderer.mainCamera().position();
        active.values().removeIf(s -> ++s.sinceMessage >= LIFE);
        for (Spirit s : active.values()) {
            s.age++;
            s.face = s.preview >= 0 ? avatars.preview(s.preview) : avatars.resolve(s.url, COLORS[s.slot % COLORS.length]);
            if (s.shown >= 0 && ++s.shown >= s.duration()) s.leaveFront();
            boolean arrived = s.flight.tick(player, s.seat, ticks, view, camera);
            if (s.seat >= 0 && s.shown < 0 && s.flight.visible() && (arrived || s.sinceMessage >= 45)) {
                s.shown = 0;
            }
        }
    }

    void extract(ExtractLevelRenderStateEvent event) {
        float partial = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || player.level() != event.getLevel()) {
            event.getRenderState().setRenderData(FRAMES, List.of());
            return;
        }
        List<Frame> frames = new ArrayList<>(active.size());
        for (Spirit s : active.values()) {
            if (s.face == null || !s.flight.visible()) continue;
            float elapsed = s.sinceMessage + partial;
            float phase = (s.age + partial) * (.26f + (s.slot * 7 % 11) * .006f) + s.slot * 1.7f;
            float entry = Math.min(1, (s.age + partial) / 10) - 1;
            float exit = Math.clamp((LIFE - elapsed) / 20, 0f, 1f);
            float scale = (1 + entry * entry * (2.3f * entry + 1.3f)) * exit * exit * (3 - 2 * exit);
            if (scale < .01f) continue;
            float speaking = s.shown < 0 ? -1 : s.shown + partial;
            float reaction = speaking < 0 ? 0 : Math.max(0, 1 - speaking / 16);
            float bounce = .16f * reaction * (float) Math.sin(speaking * Math.PI / 9);
            Vec3 pos = s.flight.position(partial).add(0, bounce, 0);
            if (pos.distanceToSqr(event.getCamera().position()) < .64) continue;
            int start = speaking < 0 ? s.lines.size() : (int) (speaking / PAGE_TICKS) * 3;
            if (speaking >= 0 && s.lines.size() <= 3) start = 0;
            var lines = start >= s.lines.size() ? List.<Line>of()
                    : s.lines.subList(start, Math.min(start + 3, s.lines.size()));
            int pageWidth = 0;
            for (Line line : lines) pageWidth = Math.max(pageWidth, line.width());
            frames.add(new Frame(pos, s.face, phase, scale, s.flight.yaw(partial), s.flight.pitch(partial), reaction,
                    s.name, s.nameWidth, lines, pageWidth));
        }
        event.getRenderState().setRenderData(FRAMES, List.copyOf(frames));
    }

    int size() {
        return active.size();
    }

    void clear() {
        active.clear();
    }

    @Override
    public void close() {
        clear();
        avatars.close();
    }
}
