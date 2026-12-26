package ca.saboor.lumitimber;

import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.*;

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
