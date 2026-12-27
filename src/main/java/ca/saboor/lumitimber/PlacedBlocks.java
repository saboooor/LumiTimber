package ca.saboor.lumitimber;

import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.PistonMoveReaction;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.*;
import java.util.function.Predicate;

/**
 * Persists player-placed tree blocks directly in Paper Chunk PDC (PersistentDataContainer).
 * This eliminates the need for an external database or memory-leaking global cache.
 * Chunk PDC unloads when chunks unload and saves natively in Minecraft anvil chunk data.
 */
final class PlacedBlocks {
    private static final int[] EMPTY = new int[0];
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

    /** One read-only pass in a single world. Never reuse across listener callbacks. */
    Predicate<Block> lookup() {
        Map<Long, int[]> chunks = new HashMap<>();
        return block -> {
            long chunk = Chunk.getChunkKey(block.getX() >> 4, block.getZ() >> 4);
            int[] values = chunks.get(chunk);
            if (values == null) {
                values = block.getChunk().getPersistentDataContainer().get(key, PersistentDataType.INTEGER_ARRAY);
                if (values == null) values = EMPTY;
                chunks.put(chunk, values);
            }
            return values.length != 0 && Arrays.binarySearch(values, position(block)) >= 0;
        };
    }

    void set(Block b, boolean placed) {
        var pdc = b.getChunk().getPersistentDataContainer();
        int[] values = pdc.get(key, PersistentDataType.INTEGER_ARRAY);
        if (values == null && !placed) return;
        int[] updated = update(values, position(b), placed);
        if (updated == values) return;
        if (updated == null) {
            pdc.remove(key);
        } else {
            pdc.set(key, PersistentDataType.INTEGER_ARRAY, updated);
        }
    }

    // Chunk data is sorted for contains(). Reuse the input on a no-op so ordinary
    // breaks do not dirty the chunk or copy every marker back into the PDC.
    static int[] update(int[] values, int pos, boolean placed) {
        if (values == null) return placed ? new int[]{pos} : null;
        int index = Arrays.binarySearch(values, pos);
        if (placed == (index >= 0)) return values;
        if (!placed && values.length == 1) return null;

        int split = placed ? -index - 1 : index;
        int[] result = new int[values.length + (placed ? 1 : -1)];
        System.arraycopy(values, 0, result, 0, split);
        if (placed) {
            result[split] = pos;
            System.arraycopy(values, split, result, split + 1, values.length - split);
        } else {
            System.arraycopy(values, split + 1, result, split, result.length - split);
        }
        return result;
    }
}
