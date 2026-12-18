package com.xiaofang404.mod00003;

import net.minecraft.world.entity.player.Player;

public interface RelayAccess {
    Relay mod00003$relay();
    int mod00003$pose();
    void mod00003$pose(int pose);

    static int pose(Player player) {
        return ((RelayAccess) player).mod00003$pose();
    }

    static Relay of(Player player) {
        return ((RelayAccess) player).mod00003$relay();
    }
}
