package com.treechop;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

public class TreeChopMod implements ModInitializer {

    public static final String MOD_ID = "treechop";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    // All vanilla log blocks
    private static final Set<Block> LOG_BLOCKS = new HashSet<>(Arrays.asList(
        Blocks.OAK_LOG, Blocks.BIRCH_LOG, Blocks.SPRUCE_LOG,
        Blocks.JUNGLE_LOG, Blocks.ACACIA_LOG, Blocks.DARK_OAK_LOG,
        Blocks.MANGROVE_LOG, Blocks.CHERRY_LOG, Blocks.BAMBOO_BLOCK,
        Blocks.OAK_WOOD, Blocks.BIRCH_WOOD, Blocks.SPRUCE_WOOD,
        Blocks.JUNGLE_WOOD, Blocks.ACACIA_WOOD, Blocks.DARK_OAK_WOOD,
        Blocks.MANGROVE_WOOD, Blocks.CHERRY_WOOD
    ));

    // All vanilla leaf blocks
    private static final Set<Block> LEAF_BLOCKS = new HashSet<>(Arrays.asList(
        Blocks.OAK_LEAVES, Blocks.BIRCH_LEAVES, Blocks.SPRUCE_LEAVES,
        Blocks.JUNGLE_LEAVES, Blocks.ACACIA_LEAVES, Blocks.DARK_OAK_LEAVES,
        Blocks.MANGROVE_LEAVES, Blocks.CHERRY_LEAVES, Blocks.AZALEA_LEAVES,
        Blocks.FLOWERING_AZALEA_LEAVES
    ));

    // Track which trees are currently being processed (prevents recursion)
    private final Set<BlockPos> processing = new HashSet<>();

    @Override
    public void onInitialize() {
        LOGGER.info("TreeChop Mod loaded! Auto tree-felling enabled.");

        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (world.isClient()) return;
            if (!isLog(state)) return;
            if (processing.contains(pos)) return;

            // Only trigger if holding an axe (or empty hand for convenience)
            if (!isHoldingAxeOrEmpty(player)) return;

            // Chop the whole tree
            chopTree(world, player, pos, state.getBlock());
        });
    }

    private void chopTree(World world, PlayerEntity player, BlockPos startPos, Block logType) {
        if (processing.contains(startPos)) return;

        // BFS to find all connected logs of the same type
        Set<BlockPos> visited = new HashSet<>();
        Queue<BlockPos> queue = new LinkedList<>();
        List<BlockPos> treeLogs = new ArrayList<>();

        queue.add(startPos);
        visited.add(startPos);

        // Safety cap: don't chop more than 512 logs (giant modded trees)
        while (!queue.isEmpty() && treeLogs.size() < 512) {
            BlockPos current = queue.poll();
            treeLogs.add(current);

            // Check all 6 faces + diagonals in same Y / Y+1 / Y-1
            for (BlockPos neighbor : getNeighbors(current)) {
                if (!visited.contains(neighbor)) {
                    BlockState neighborState = world.getBlockState(neighbor);
                    if (neighborState.getBlock() == logType || isLog(neighborState) && sameTreeFamily(neighborState.getBlock(), logType)) {
                        visited.add(neighbor);
                        queue.add(neighbor);
                    }
                }
            }
        }

        // Mark all positions as processing
        processing.addAll(treeLogs);

        // Break all logs (drop items, apply tool durability)
        ServerWorld serverWorld = (ServerWorld) world;
        ItemStack tool = player.getMainHandStack();

        for (BlockPos logPos : treeLogs) {
            if (logPos.equals(startPos)) continue; // Already broken by the player event
            BlockState logState = world.getBlockState(logPos);
            if (isLog(logState)) {
                // Drop the log as item
                Block.dropStacks(logState, serverWorld, logPos, null, player, tool);
                world.breakBlock(logPos, false, player);
                // Damage the tool
                tool.damage(1, player, player.getPreferredEquipmentSlot(tool));
                if (tool.isEmpty()) break; // Tool broke
            }
        }

        // Remove from processing after a short delay (use removal after loop)
        processing.removeAll(treeLogs);
    }

    /**
     * Get all 26 neighbors (6 faces + 12 edges + 8 corners) 
     * but limit vertical reach to +2/-1 for realistic tree shape BFS.
     */
    private List<BlockPos> getNeighbors(BlockPos pos) {
        List<BlockPos> neighbors = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    neighbors.add(pos.add(dx, dy, dz));
                }
            }
        }
        return neighbors;
    }

    private boolean isLog(BlockState state) {
        return LOG_BLOCKS.contains(state.getBlock());
    }

    /**
     * Simple family check: oak/birch/spruce/jungle/acacia/dark_oak/mangrove/cherry
     * This prevents mixed-tree detection when two trees are touching.
     */
    private boolean sameTreeFamily(Block a, Block b) {
        return getFamily(a).equals(getFamily(b));
    }

    private String getFamily(Block block) {
        if (block == Blocks.OAK_LOG || block == Blocks.OAK_WOOD) return "oak";
        if (block == Blocks.BIRCH_LOG || block == Blocks.BIRCH_WOOD) return "birch";
        if (block == Blocks.SPRUCE_LOG || block == Blocks.SPRUCE_WOOD) return "spruce";
        if (block == Blocks.JUNGLE_LOG || block == Blocks.JUNGLE_WOOD) return "jungle";
        if (block == Blocks.ACACIA_LOG || block == Blocks.ACACIA_WOOD) return "acacia";
        if (block == Blocks.DARK_OAK_LOG || block == Blocks.DARK_OAK_WOOD) return "dark_oak";
        if (block == Blocks.MANGROVE_LOG || block == Blocks.MANGROVE_WOOD) return "mangrove";
        if (block == Blocks.CHERRY_LOG || block == Blocks.CHERRY_WOOD) return "cherry";
        if (block == Blocks.BAMBOO_BLOCK) return "bamboo";
        return "unknown";
    }

    private boolean isHoldingAxeOrEmpty(PlayerEntity player) {
        ItemStack held = player.getMainHandStack();
        if (held.isEmpty()) return true;
        Item item = held.getItem();
        return item == Items.WOODEN_AXE || item == Items.STONE_AXE ||
               item == Items.IRON_AXE || item == Items.GOLDEN_AXE ||
               item == Items.DIAMOND_AXE || item == Items.NETHERITE_AXE;
    }
}
