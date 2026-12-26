package com.xiaofang404.mod00003;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** 中心方块成功移除后才扩挖。额外方块逐个走原版破坏流程，保留权限、附魔和耐久。 */
public final class AreaMining {
    private static final Set<ServerPlayer> MINING = new HashSet<>();
    private static final int[][] OFFSETS = {
            {0, 1}, {0, -1}, {-1, 0}, {1, 0},
            {-1, 1}, {1, 1}, {-1, -1}, {1, -1}
    };

    private AreaMining() {}

    public static void onRemoved(ServerPlayer player, BlockPos origin, BlockState center,
                                 ItemStack original, boolean harvested) {
        ServerLevel level = player.level();
        if (player.isShiftKeyDown() || !player.mayBuild() || MINING.contains(player)
                || !Blast.enabled(level)) return;

        ItemStack tool = player.getMainHandItem();
        ItemStack used = original.isEmpty() ? new ItemStack(center.getBlock()) : original;
        boolean expand = (harvested || player.hasInfiniteMaterials()) && !tool.isEmpty()
                && ItemStack.isSameItem(tool, original) && matches(tool, center);
        KineticEnergy energy = expand ? KineticEnergy.mining(player, center, origin) : KineticEnergy.action(player);
        // 木斧的挖掘速度只有 2，补上完成一次挥砍的动能，避免额外格数舍入为零。
        if (expand && (tool.is(ItemTags.AXES) || tool.is(ItemTags.SWORDS) || center.getBlock() instanceof CropBlock)) {
            energy = new KineticEnergy(1 + energy.ratio());
        }

        float power = BlastConfig.power(expand ? Blast.MINING : Blast.UNIVERSAL, used.getItem(), energy);
        if (power <= 0) return;
        if (expand) {
            int budget = Math.min(OFFSETS.length, Math.round(power));
            expand(player, level, origin, center, tool, budget);
        }

        // 范围破坏只走上面的逐格采收。冲击波不再拆除周围的建筑或容器。
        if (player.level() == level) {
            Blast.UNIVERSAL.detonate(level, player, Vec3.atCenterOf(origin),
                    expand ? power * 0.25F : power, player.getUUID());
        }
    }

    private static void expand(ServerPlayer player, ServerLevel level, BlockPos origin,
                               BlockState center, ItemStack tool, int budget) {
        boolean trunk = tool.is(ItemTags.AXES) && center.is(BlockTags.LOGS);
        boolean crops = center.getBlock() instanceof CropBlock;
        Direction.Axis axis = crops ? Direction.Axis.Y : Direction.getApproximateNearest(player.getLookAngle()).getAxis();
        float hardness = center.getDestroySpeed(level, origin);
        MINING.add(player);
        try {
            for (int i = 0; i < OFFSETS.length && budget > 0; i++) {
                if (tool.isEmpty() || player.getMainHandItem() != tool || player.level() != level) break;
                BlockPos pos = trunk ? origin.above(i + 1) : neighbor(origin, axis, OFFSETS[i]);
                if (!level.isInWorldBounds(pos) || !level.hasChunkAt(pos) || !level.mayInteract(player, pos)
                        || !player.isWithinBlockInteractionRange(pos, 0)) {
                    if (trunk) break;
                    continue;
                }
                BlockState state = level.getBlockState(pos);
                if (crops != (state.getBlock() instanceof CropBlock)) continue;
                float neighborHardness = state.getDestroySpeed(level, pos);
                if (trunk && state.getBlock() != center.getBlock()) break;
                if (!state.hasBlockEntity() && neighborHardness >= 0 && neighborHardness <= hardness
                        && matches(tool, state) && state.canHarvestBlock(level, pos, player)
                        && player.gameMode.destroyBlock(pos)) {
                    budget--;
                } else if (trunk) break;
            }
        } finally {
            MINING.remove(player);
        }
    }

    private static BlockPos neighbor(BlockPos origin, Direction.Axis axis, int[] offset) {
        int u = offset[0], v = offset[1];
        return switch (axis) {
            case X -> origin.offset(0, u, v);
            case Y -> origin.offset(u, 0, v);
            case Z -> origin.offset(u, v, 0);
        };
    }

    private static boolean matches(ItemStack tool, BlockState block) {
        if (block.getBlock() instanceof CropBlock crop) return tool.is(ItemTags.HOES) && crop.isMaxAge(block);
        if (tool.is(ItemTags.SWORDS)) return block.is(BlockTags.SWORD_EFFICIENT) || block.is(Blocks.COBWEB);
        if (tool.is(ItemTags.AXES)) return block.is(BlockTags.MINEABLE_WITH_AXE);
        if (tool.is(ItemTags.PICKAXES)) return block.is(BlockTags.MINEABLE_WITH_PICKAXE);
        if (tool.is(ItemTags.SHOVELS)) return block.is(BlockTags.MINEABLE_WITH_SHOVEL);
        if (tool.is(ItemTags.HOES)) return block.is(BlockTags.MINEABLE_WITH_HOE);
        return tool.is(Items.SHEARS) && (block.is(BlockTags.LEAVES) || block.is(BlockTags.WOOL)
                || block.is(Blocks.COBWEB) || block.is(Blocks.VINE));
    }
}
