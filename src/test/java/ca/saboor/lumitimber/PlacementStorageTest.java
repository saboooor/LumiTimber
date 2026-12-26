package ca.saboor.lumitimber;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

class PlacementStorageTest {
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
