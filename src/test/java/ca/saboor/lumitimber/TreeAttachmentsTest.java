package ca.saboor.lumitimber;

import ca.saboor.lumitimber.TreeDetector.Pos;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TreeAttachmentsTest {
    private final Pos log = new Pos(15, 2, 0);
    private final TreeDetector.Tree tree = new TreeDetector.Tree(new TreeDetector.Definition(
            "jungle", Set.of("JUNGLE_LOG"), Set.of("JUNGLE_LEAVES", "VINE"), "JUNGLE_SAPLING", 6, 6, false),
            Set.of(log), Set.of());
    private final Map<Pos, String> blocks = new HashMap<>();
    private final Set<Pos> placed = new HashSet<>();
    private final TreeDetector.Access world = new TreeDetector.Access() {
        public boolean available(Pos pos) { return pos.x() < 16 && pos.y() >= 0 && pos.y() < 4; }
        public String material(Pos pos) {
            assertTrue(available(pos));
            return blocks.getOrDefault(pos, "AIR");
        }
        public boolean placed(Pos pos) {
            assertTrue(available(pos));
            return placed.contains(pos);
        }
    };

    @Test
    void onlyTakesUnplacedSnowRestingOnTheTree() {
        Pos top = log.add(0, 1, 0);
        blocks.put(top, "SNOW");
        blocks.put(log.add(-1, 0, 0), "SNOW_BLOCK");
        blocks.put(log.add(0, -1, 0), "POWDER_SNOW");
        assertEquals(Set.of(log, top), TreeAttachments.blocks(world, tree, true));
        placed.add(top);
        assertEquals(Set.of(log), TreeAttachments.blocks(world, tree, true));
    }

    @Test
    void stopsAtPlacedVinesAndHonorsDisabledLeafRemoval() {
        Pos side = log.add(-1, 0, 0);
        for (int y = 0; y <= 2; y++) blocks.put(side.add(0, -y, 0), "VINE");
        placed.add(side.add(0, -1, 0));
        assertEquals(Set.of(log, side), TreeAttachments.blocks(world, tree, true));
        assertEquals(Set.of(log), TreeAttachments.blocks(world, tree, false));
        placed.add(side);
        assertEquals(Set.of(log), TreeAttachments.blocks(world, tree, true));
    }

    @Test
    void includesHangingTipWithoutReadingBelowWorldOrAcrossChunkBoundary() {
        Pos stem = log.add(0, -1, 0);
        Pos tip = log.add(0, -2, 0);
        blocks.put(stem, "WEEPING_VINES_PLANT");
        blocks.put(tip, "WEEPING_VINES");
        blocks.put(log.add(1, 0, 0), "VINE");
        assertEquals(Set.of(log, stem, tip), TreeAttachments.blocks(world, tree, true));
    }
}
