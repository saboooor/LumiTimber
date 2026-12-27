package ca.saboor.lumitimber;

import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.plugin.PluginManager;

import java.util.Map;

/** Runs on the server thread. Listeners may change any earlier block during a later probe. */
final class TreeProtection {
    private final PluginManager events;
    private final PlacedBlocks placed;
    private boolean probing;

    TreeProtection(PluginManager events, PlacedBlocks placed) {
        this.events = events;
        this.placed = placed;
    }

    boolean probing() { return probing; }

    boolean allows(Map<Block, BlockData> snapshots, Player player, Block original) {
        probing = true;
        try {
            for (Block block : snapshots.keySet()) {
                if (block.equals(original)) continue;
                if (!loaded(block)) return false;
                BlockBreakEvent check = new BlockBreakEvent(block, player);
                events.callEvent(check);
                if (check.isCancelled()) return false;
            }
        } finally {
            probing = false;
        }

        // Check the entire set after the last callback, including the original cut.
        for (var entry : snapshots.entrySet()) {
            Block block = entry.getKey();
            if (!loaded(block) || !block.getBlockData().matches(entry.getValue()) || placed.contains(block)) {
                return false;
            }
        }
        return true;
    }

    private static boolean loaded(Block block) {
        return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }
}
