package com.xiaofang404.mod00002.dice;

import com.xiaofang404.mod00002.Mod00002;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public final class DieItem extends Item {
    public DieItem(Properties properties) { super(properties); }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer) DiceServer.useDie(serverPlayer);
        return InteractionResult.SUCCESS;
    }

    static void issue(ServerPlayer player) {
        var inventory = player.getInventory();
        if (inventory.contains(stack -> stack.is(Mod00002.DIE.get()))) return;
        var stack = new ItemStack(Mod00002.DIE.get());
        if (!player.addItem(stack)) player.drop(stack,false,net.minecraft.util.Prediction.SERVER_ONLY);
    }
}
