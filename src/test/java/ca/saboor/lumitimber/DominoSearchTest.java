package ca.saboor.lumitimber;

import ca.saboor.lumitimber.TreeDetector.Pos;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class DominoSearchTest {
    private static final List<TreeDetector.Definition> TREES = List.of(
            new TreeDetector.Definition("oak", Set.of("LOG"), Set.of("LEAF"), "SAPLING", 6, 6, true));

    @Test
    void everyPositionInOverlappingCanopySearchesIsReadOnce() {
        Set<Pos> reads = new HashSet<>();
        DominoSearch search = new DominoSearch(TREES, p -> {
            assertTrue(reads.add(p), () -> "Repeated world lookup at " + p);
            return "LEAF";
        });
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 4; z++) search.checkPiece(x, y, z);
            }
        }
        assertEquals(12 * 12 * 12, reads.size());
        assertNull(search.closest(0.5, 0, 0.5));
    }

    @Test
    void canopyContactsPreserveTopDownFirstHitOrderAndIgnoreUnavailableNeighbors() {
        Pos high = new Pos(18, 12, -3);
        Pos low = new Pos(17, 10, 0);
        Map<Pos, String> blocks = Map.of(
                new Pos(16, 10, 0), "PALE_HANGING_MOSS", high, "LOG", low, "LOG");
        DominoSearch search = new DominoSearch(TREES, blocks::get);
        search.checkPiece(15, 10, 0);
        assertEquals(high, search.closest(15.5, 10, 0.5));
    }

    @Test
    void choosesClosestDirectHitAcrossAllPiecesAndKeepsFirstOnTies() {
        Pos far = new Pos(-6, 0, 0);
        Pos first = new Pos(2, 0, 0);
        Pos second = new Pos(-1, 0, 0);
        Map<Pos, String> blocks = Map.of(far, "LOG", first, "LOG", second, "LOG");
        DominoSearch search = new DominoSearch(TREES, blocks::get);
        search.checkPiece(-6, 0, 0);
        search.checkPiece(2, 0, 0);
        search.checkPiece(-1, 0, 0);
        assertEquals(first, search.closest(0.5, 0, 0.5));
        assertEquals(second, search.closest(0, 0, 0));
    }
}
