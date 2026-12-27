package ca.saboor.lumitimber;

import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.plugin.PluginManager;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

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

    record Harvest(Map<Block, BlockData> blocks, Set<Block> suppressedDrops) {}

    Harvest check(Map<Block, BlockData> snapshots, Player player, BlockBreakEvent original) {
        Set<Block> suppressed = new HashSet<>();
        if (original != null && !original.isDropItems()) suppressed.add(original.getBlock());
        probing = true;
        try {
            for (Block block : snapshots.keySet()) {
                if (original != null && block.equals(original.getBlock())) continue;
                if (!loaded(block)) return null;
                BlockBreakEvent check = new BlockBreakEvent(block, player);
                events.callEvent(check);
                if (check.isCancelled()) return null;
                if (!check.isDropItems()) suppressed.add(block);
            }
        } finally {
            probing = false;
        }

        // Check the entire set after the last callback, including the original cut.
        var markers = placed.lookup();
        for (var entry : snapshots.entrySet()) {
            Block block = entry.getKey();
            if (!loaded(block) || !block.getBlockData().matches(entry.getValue()) || markers.test(block)) {
                return null;
            }
        }
        return new Harvest(snapshots, suppressed);
    }

    private static boolean loaded(Block block) {
        return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }
}
