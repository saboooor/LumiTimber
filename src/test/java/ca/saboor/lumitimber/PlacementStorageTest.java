package ca.saboor.lumitimber;

import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlacementStorageTest {
    @Test
    void eachPassReadsEmptyAndMarkedChunksOnlyOnceAndSeesLaterChanges() {
        var plugin = mock(Plugin.class);
        when(plugin.namespace()).thenReturn("lumitimber");
        var markers = new PlacedBlocks(plugin);
        var world = mock(World.class);
        var west = mock(Block.class);
        var east = mock(Block.class);
        when(west.getX()).thenReturn(-1);
        when(west.getWorld()).thenReturn(world);
        when(east.getWorld()).thenReturn(world);
        var empty = mock(PersistentDataContainer.class);
        var marked = mock(PersistentDataContainer.class);
        var left = mock(Chunk.class);
        var right = mock(Chunk.class);
        when(left.getPersistentDataContainer()).thenReturn(empty);
        when(right.getPersistentDataContainer()).thenReturn(marked);
        when(west.getChunk()).thenReturn(left);
        when(east.getChunk()).thenReturn(right);
        when(marked.get(any(), eq(PersistentDataType.INTEGER_ARRAY))).thenReturn(new int[]{0});

        var lookup = markers.lookup();
        for (int i = 0; i < 100; i++) {
            assertFalse(lookup.test(west));
            assertTrue(lookup.test(east));
        }
        verify(west).getChunk();
        verify(east).getChunk();

        when(empty.get(any(), eq(PersistentDataType.INTEGER_ARRAY))).thenReturn(new int[]{15 << 4});
        assertTrue(markers.lookup().test(west));
    }

    @Test
    void reusesUnchangedArraysAndClearsTheLastMarker() {
        int[] values = {0, 16, 255};
        assertSame(values, PlacedBlocks.update(values, 16, true));
        assertSame(values, PlacedBlocks.update(values, 15, false));
        assertNull(PlacedBlocks.update(null, 0, false));
        assertNull(PlacedBlocks.update(new int[]{255}, 255, false));
    }

    @Test
    void preservesSortedUniqueChunkDataAcrossMixedEdits() {
        Random random = new Random(3);
        TreeSet<Integer> reference = new TreeSet<>();
        int[] actual = null;
        for (int i = 0; i < 2_000; i++) {
            int pos = random.nextInt(512);
            boolean place = random.nextBoolean();
            boolean changed = place ? reference.add(pos) : reference.remove(pos);
            int[] before = actual;
            actual = PlacedBlocks.update(before, pos, place);
            if (!changed) assertSame(before, actual);
            int[] expected = reference.isEmpty() ? null : reference.stream().mapToInt(Integer::intValue).toArray();
            assertArrayEquals(expected, actual);
        }
    }
}
