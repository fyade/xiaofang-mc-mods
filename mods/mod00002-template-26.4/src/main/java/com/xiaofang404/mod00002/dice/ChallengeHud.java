package com.xiaofang404.mod00002.dice;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent.BossBarColor;
import net.minecraft.world.BossEvent.BossBarOverlay;
import net.minecraft.world.level.border.WorldBorder;

/** Each client sees its own border and timers. Never resize the saved world border. */
final class ChallengeHud {
    private final Map<UUID, View> views = new HashMap<>();

    static void title(ServerPlayer player, String message) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(3, 28, 8));
        player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(message)));
    }

    void prune(List<ServerPlayer> team) {
        for (var view : List.copyOf(views.values())) {
            if (!team.contains(view.player)) remove(view.player);
        }
    }

    void invalidateBorder(ServerPlayer player) {
        var view = views.get(player.getUUID());
        if (view != null) view.chunk = null;
    }

    void remove(ServerPlayer player) {
        View view = views.remove(player.getUUID());
        if (view == null) return;
        view.bars.values().forEach(ServerBossEvent::removeAllPlayers);
        player.connection.send(new ClientboundInitializeBorderPacket(player.level().getWorldBorder()));
    }

    View begin(ServerPlayer player, DiceGame.Chunk chunk) {
        View view = views.computeIfAbsent(player.getUUID(), id -> new View(player));
        if (!chunk.equals(view.chunk)) {
            WorldBorder wall = new WorldBorder();
            wall.setCenter(chunk.x()*16 + 8, chunk.z()*16 + 8);
            wall.setSize(16);
            wall.setWarningBlocks(0);
            player.connection.send(new ClientboundInitializeBorderPacket(wall));
            view.chunk = chunk;
        }
        view.visible.clear();
        return view;
    }

    static final class View {
        private final ServerPlayer player;
        private DiceGame.Chunk chunk;
        private final Map<String, ServerBossEvent> bars = new HashMap<>();
        private final Set<String> visible = new HashSet<>();

        View(ServerPlayer player) {
            this.player = player;
        }

        void status(DiceGame game, int clock, boolean rolling, boolean departing, boolean unclaimed) {
            var pool = game.pool();
            var rules = game.rules();
            if (game.fineTicks()>=0) timer("精细移动",300-game.fineTicks(),300);
            else if (pool.charges()<rules.capacity())
                timer("投掷恢复",rules.ticks()-pool.elapsed()-pool.discount(),rules.ticks());
            if (clock%10!=0) return;
            String line = "§6骰子 §f"+pool.charges()+"/"+rules.capacity();
            if (rolling) line+="  §e滚动中…";
            if (pool.pending()!=null) line+="  §e"+pool.pending().points()+" 点";
            if (game.fineTicks()==300) line+="  §a精细移动就绪";
            if (game.canDodge()) line+="  §a闪避就绪";
            if (departing) line+="  §f[G] 取消出发";
            else if (game.fineTicks()>=0) line+="  §b[G] 选相邻区块";
            else if (pool.pending()!=null && unclaimed) line+="  §b手持右键接手本轮点数";
            else if (pool.pending()!=null) line+="  §b[G] 选方向出发"+(game.canBet()?" / 更多操作 → 豪赌":"");
            else if (!rolling) line+="  §7手持右键投掷  [G] 面板与说明书";
            player.sendSystemMessage(Component.literal(line),true);
        }

        void timer(String name, int remaining, int total) {
            if (remaining <= 0) return;
            visible.add(name);
            int seconds = (remaining + 19) / 20;
            BossBarColor color = seconds <= 5 ? BossBarColor.RED :
                    seconds <= 10 ? BossBarColor.YELLOW : BossBarColor.BLUE;
            Component label = Component.literal(name + "  " + (seconds <= 5 ? "§c§l" : "§f") + seconds + " 秒");
            var bar = bars.computeIfAbsent(name, key ->
                    new ServerBossEvent(UUID.randomUUID(), label, color, BossBarOverlay.PROGRESS));
            bar.setName(label);
            bar.setColor(color);
            bar.setProgress(Math.min(1f, (float) remaining / total));
            bar.addPlayer(player);
        }

        void finish() {
            bars.entrySet().removeIf(entry -> {
                if (visible.contains(entry.getKey())) return false;
                entry.getValue().removeAllPlayers();
                return true;
            });
        }
    }
}
