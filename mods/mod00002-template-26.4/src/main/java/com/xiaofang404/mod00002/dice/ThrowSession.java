package com.xiaofang404.mod00002.dice;

import com.xiaofang404.mod00002.Mod00002;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Holds one team throw until all dice rest. No charge is spent on a failed throw. */
final class ThrowSession {
    static final int LIMIT = 160;
    final ServerPlayer player;
    final DiceGame.Chunk chunk;
    final DiceGame.Rules rules;
    private final ThrownDie first, second;
    private final int slot;
    private final ItemStack held;
    private int age, resting;

    ThrowSession(ServerPlayer player, DiceGame.Chunk chunk, DiceGame.Rules rules) {
        this.player = player;
        this.chunk = chunk;
        this.rules = rules;
        Inventory inventory = player.getInventory();
        int selected = inventory.getSelectedSlot();
        slot = inventory.getSelectedItem().is(Mod00002.DIE.get()) ? selected : Inventory.SLOT_OFFHAND;
        held = inventory.getItem(slot).is(Mod00002.DIE.get()) ? inventory.removeItem(slot,1) : ItemStack.EMPTY;
        boolean pair = rules.max() > 6;
        first = new ThrownDie(player,pair ? -.27 : 0);
        second = pair ? new ThrownDie(player,.27) : null;
        player.level().playSound(null,player.getX(),player.getY(),player.getZ(),
                SoundEvents.SNOWBALL_THROW,SoundSource.PLAYERS,.55f,1.25f);
    }

    boolean failed() {
        return (!displayed() && age >= LIMIT) || first.isRemoved() || second != null && second.isRemoved();
    }

    boolean advance() {
        age++;
        boolean done = first.advance(chunk,second);
        if (second != null) done &= second.advance(chunk,first);
        // Allow one network interpolation tick before showing the result.
        return done && ++resting == 3;
    }

    boolean displayed() { return resting >= 3; }
    boolean finished() { return resting >= 25; }

    int points() {
        if (second == null) return first.face();
        int sum = first.face() + second.face();
        return rules.min() + Math.round((sum-2)*(rules.max()-rules.min())/10f);
    }

    String result() {
        if (second == null) return "§6掷出了 §e§l" + points() + " §6点";
        return "§f" + first.face() + " + " + second.face() + " §7→ §e§l" + points() + " 点";
    }

    void close() {
        first.discard();
        if (second != null) second.discard();
        if (held.isEmpty()) return;
        var inventory = player.getInventory();
        if (inventory.getItem(slot).isEmpty()) inventory.setItem(slot,held);
        else if (!player.addItem(held)) player.drop(held,false,net.minecraft.util.Prediction.SERVER_ONLY);
    }
}
