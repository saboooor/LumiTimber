package ca.saboor.lumitimber;

import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.PistonMoveReaction;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Persists player-placed tree blocks directly in Paper Chunk PDC (PersistentDataContainer).
 * This eliminates the need for an external database or memory-leaking global cache.
 * Chunk PDC unloads when chunks unload and saves natively in Minecraft anvil chunk data.
 */
final class PlacedBlocks {
    private final NamespacedKey key;

    PlacedBlocks(Plugin plugin) {
        this.key = new NamespacedKey(plugin, "placed_blocks");
    }

    void move(List<Block> affected, BlockFace direction) {
        // Snapshot the whole chain before writing. A destination may itself be a
        // source, and the next tick can still expose a moving-piston block.
        Set<Block> sources = new HashSet<>();
        Set<Block> targets = new HashSet<>();
        for (Block source : affected) {
            if (!contains(source)) continue;
            sources.add(source);
            if (source.getPistonMoveReaction() != PistonMoveReaction.BREAK) {
                targets.add(source.getRelative(direction));
            }
        }
        for (Block source : sources) {
            if (!targets.contains(source)) set(source, false);
        }
        for (Block target : targets) {
            if (!sources.contains(target)) set(target, true);
        }
    }

    private int position(Block b) {
        int yOffset = b.getY() - b.getWorld().getMinHeight();
        return (yOffset << 8) | ((b.getX() & 15) << 4) | (b.getZ() & 15);
    }

    boolean contains(Block b) {
        int[] values = b.getChunk().getPersistentDataContainer().get(key, PersistentDataType.INTEGER_ARRAY);
        return values != null && Arrays.binarySearch(values, position(b)) >= 0;
    }

    void set(Block b, boolean placed) {
        var pdc = b.getChunk().getPersistentDataContainer();
        int[] values = pdc.get(key, PersistentDataType.INTEGER_ARRAY);
        TreeSet<Integer> positions = new TreeSet<>();
        if (values != null) {
            for (int value : values) {
                positions.add(value);
            }
        }
        int pos = position(b);
        if (placed) {
            positions.add(pos);
        } else {
            positions.remove(pos);
        }

        if (positions.isEmpty()) {
            pdc.remove(key);
        } else {
            pdc.set(key, PersistentDataType.INTEGER_ARRAY, positions.stream().mapToInt(Integer::intValue).toArray());
        }
    }
}

