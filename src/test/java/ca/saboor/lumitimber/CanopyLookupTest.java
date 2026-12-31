package ca.saboor.lumitimber;

import ca.saboor.lumitimber.TreeDetector.Pos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CanopyLookupTest {
    private static final Pos START = new Pos(0, 0, 0);
    private static final TreeDetector.Definition OAK = new TreeDetector.Definition(
            "oak", Set.of("LOG"), Set.of("LEAF"), "SAPLING", 6, 7, true);
    private static final TreeDetector.Options OPTIONS = new TreeDetector.Options(150, 5, true, true, false, Set.of());

    private static class Canopy implements TreeDetector.Access {
        int reads;
        int placementChecks;
        Pos otherTrunk;

        @Override
        public boolean available(Pos p) {
            return true;
        }

        @Override
        public String material(Pos p) {
            reads++;
            if (p.equals(otherTrunk)) return "LOG";
            if (p.x() == 0 && p.z() == 0 && p.y() >= 0 && p.y() < 12) return "LOG";
            return p.y() >= 7 && p.y() <= 14 && p.x() * p.x() + p.z() * p.z() <= 36 ? "LEAF" : "AIR";
        }

        @Override
        public boolean placed(Pos p) {
            placementChecks++;
            return false;
        }
    }

    @Test
    void overlappingLeafBordersShareNegativeLookups() {
        Canopy world = new Canopy();
        var tree = new TreeDetector().detect(world, START, List.of(OAK), OPTIONS);

        assertNotNull(tree);
        assertEquals(12, tree.logs().size());
        assertEquals(899, tree.leaves().size());
        assertEquals(911, world.placementChecks);
        assertTrue(world.reads < 1_800, "Too many material reads for the same canopy");
    }

    @Test
    void aRejectedLeafCannotOpenAPathThroughAnotherTreesBorder() {
        var world = new Canopy() {
            @Override public String material(Pos p) {
                if (p.equals(START) || p.equals(new Pos(1, 1, 0))) return "LOG";
                if (p.y() == 0 && p.z() == 0 && p.x() > 0 && p.x() <= 6) return "LEAF";
                return "AIR";
            }
        };
        var narrow = new TreeDetector.Definition("tree", Set.of("LOG"), Set.of("LEAF"), "SAPLING", 0, 7, false);
        var options = new TreeDetector.Options(20, 1, true, true, false, Set.of());
        assertNull(new TreeDetector().detect(world, START, List.of(narrow), options));
    }

    @Test
    void aNewTreeNextToTheCanopyIsVisibleOnTheNextSearch() {
        Canopy world = new Canopy();
        TreeDetector detector = new TreeDetector();
        Pos edge = new Pos(6, 10, 0);
        assertTrue(detector.detect(world, START, List.of(OAK), OPTIONS).leaves().contains(edge));

        world.otherTrunk = edge.add(1, 0, 0);
        var tree = detector.detect(world, START, List.of(OAK), OPTIONS);
        assertFalse(tree.logs().contains(world.otherTrunk));
        assertFalse(tree.leaves().contains(edge));
    }

    @Test
    void aBranchBetweenTallRowsOfLogsCannotTriggerUnboundedSupportScans() {
        var world = new Canopy() {
            @Override public String material(Pos p) {
                reads++;
                if (p.equals(new Pos(0, 70, 0))) return "LEAF";
                if (p.y() == -1) return "DIRT";
                if (p.y() < 0 || p.y() >= 70 || p.x() < 0 || p.x() > 50) return "AIR";
                if (p.z() == 0 && (p.x() == 0 || p.y() == 69)) return "LOG";
                return Math.abs(p.z()) == 1 && p.x() >= 2 ? "LOG" : "AIR";
            }
        };
        var wide = new TreeDetector.Definition("tree", Set.of("LOG"), Set.of("LEAF"), "SAPLING", 60, 6, false);
        var options = new TreeDetector.Options(120, 1, true, true, false, Set.of("DIRT"));
        assertNull(new TreeDetector().detect(world, START, List.of(wide), options));
        assertTrue(world.reads < 4_000, "Excessive support search: " + world.reads);
    }
}
