package com.xiaofang404.mod00002.dice;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent.BossBarColor;
import net.minecraft.world.BossEvent.BossBarOverlay;
import net.minecraft.world.level.border.WorldBorder;

/** Each client sees its own border and timers. Never resize the saved world border. */
final class ChallengeHud {
    private final Map<UUID, View> views = new HashMap<>();
    // Send a private objective only. Never register it on the world's scoreboard.
    private static final Objective RECOVERY = new Scoreboard().addObjective("mod00002_roll",
            ObjectiveCriteria.DUMMY, Component.literal("§6§l全队投掷恢复"),
            ObjectiveCriteria.RenderType.INTEGER, false, BlankFormat.INSTANCE);

    static String seconds(int ticks) {
        return java.math.BigDecimal.valueOf(ticks * 5L, 2).stripTrailingZeros().toPlainString() + "秒";
    }

    static void title(ServerPlayer player, String message) {
        title(player, message, 28, 8);
    }

    static void departureTitle(ServerPlayer player, int seconds) {
        title(player, "§6传送倒计时 §e§l" + seconds, 14, 3);
    }

    private static void title(ServerPlayer player, String message, int stay, int fadeOut) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(3, stay, fadeOut));
        player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(message)));
    }

    static void clearTitle(ServerPlayer player) {
        player.connection.send(new ClientboundClearTitlesPacket(true));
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
        view.hideRecovery();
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
        private List<String> rows = List.of();

        private void hideRecovery() {
            if (rows.isEmpty()) return;
            player.connection.send(new ClientboundSetObjectivePacket(RECOVERY, ClientboundSetObjectivePacket.METHOD_REMOVE));
            rows = List.of();
        }

        void recovery(DiceGame game, int stones, int challenge, List<String> notices) {
            var pool = game.pool();
            var rules = game.rules();
            var board = player.level().getScoreboard();
            if (board.getDisplayObjective(DisplaySlot.SIDEBAR) != null || board.getObjective(RECOVERY.getName()) != null) {
                hideRecovery();
                return;
            }
            var lines = new ArrayList<String>();
            if (game.fineTicks() >= 0) lines.add("§7精细模式 · 普通恢复暂停");
            else if (pool.charges() == rules.capacity()) {
                if (!notices.isEmpty() || challenge > 0) lines.add("§a次数已满 · 计时暂停");
            } else {
                lines.add("§f" + pool.charges() + "/" + rules.capacity() + "  §e" +
                        (pool.remaining(rules) + 19) / 20 + "秒后 +1次");
                if (game.scene() == DiceGame.Scene.NORMAL) {
                    int limit = rules.ticks() / 2;
                    lines.add("§b已减 " + seconds(pool.discount()) + " / " + seconds(limit));
                    if (pool.discount() >= limit) lines.add("§7本次减免已达上限");
                    else for (var action : DiceGame.Action.values()) {
                        String count = action == DiceGame.Action.TEN_STONES ? " " + stones + "/10" : "";
                        int available = Math.min(limit - pool.discount(), pool.remaining(rules));
                        lines.add("§f" + action.label + count + "  §a−" + seconds(Math.min(action.ticks, available)));
                    }
                } else if (game.scene() == DiceGame.Scene.ISLAND && !game.defeated()) {
                    lines.add("§f摧毁末地水晶  §a+1次");
                }
            }
            if (challenge > 0) lines.add("§e留在本区块生存 " + (challenge + 19) / 20 + "秒 §a+1次");
            for (String notice : notices) lines.add("§a" + notice);
            if (lines.isEmpty()) {
                hideRecovery();
                return;
            }
            if (rows.isEmpty()) {
                player.connection.send(new ClientboundSetObjectivePacket(RECOVERY, ClientboundSetObjectivePacket.METHOD_ADD));
                player.connection.send(new ClientboundSetDisplayObjectivePacket(DisplaySlot.SIDEBAR, RECOVERY));
            }
            for (int i = 0; i < lines.size(); i++) {
                if (i < rows.size() && rows.get(i).equals(lines.get(i))) continue;
                player.connection.send(new ClientboundSetScorePacket("m2_roll_" + i, RECOVERY.getName(),
                        15 - i, Optional.of(Component.literal(lines.get(i))), Optional.empty()));
            }
            for (int i = lines.size(); i < rows.size(); i++)
                player.connection.send(new ClientboundResetScorePacket("m2_roll_" + i, RECOVERY.getName()));
            rows = lines;
        }

        View(ServerPlayer player) {
            this.player = player;
        }

        void status(DiceGame game, int clock, boolean rolling, boolean departing, boolean unclaimed) {
            var pool = game.pool();
            var rules = game.rules();
            if (game.fineTicks()>=0) timer("精细移动",300-game.fineTicks(),300);
            else if (pool.charges()<rules.capacity())
                timer("投掷恢复",pool.remaining(rules),rules.ticks());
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
