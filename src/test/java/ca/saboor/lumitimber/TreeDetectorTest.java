package ca.saboor.lumitimber;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class TreeDetectorTest {

    private TreeDetector detector;
    private List<TreeDetector.Definition> definitions;
    private TreeDetector.Options defaultOptions;

    @BeforeEach
    void setup() {
        detector = new TreeDetector();
        definitions = List.of(
                new TreeDetector.Definition(
                        "oak",
                        Set.of("OAK_LOG"),
                        Set.of("OAK_LEAVES"),
                        "OAK_SAPLING",
                        6.0,
                        6,
                        false
                ),
                new TreeDetector.Definition(
                        "birch",
                        Set.of("BIRCH_LOG"),
                        Set.of("BIRCH_LEAVES"),
                        "BIRCH_SAPLING",
                        1.0,
                        4,
                        false
                )
        );
        defaultOptions = new TreeDetector.Options(
                150,
                5,
                true,
                true,
                false,
                Set.of("DIRT", "GRASS_BLOCK")
        );
    }

    private static class MockWorld implements TreeDetector.Access {
        final Map<TreeDetector.Pos, String> blocks = new HashMap<>();
        final Set<TreeDetector.Pos> placedBlocks = new HashSet<>();

        void set(int x, int y, int z, String material) {
            blocks.put(new TreeDetector.Pos(x, y, z), material);
        }

        void setPlaced(int x, int y, int z, boolean placed) {
            TreeDetector.Pos p = new TreeDetector.Pos(x, y, z);
            if (placed) placedBlocks.add(p);
            else placedBlocks.remove(p);
        }

        @Override
        public String material(TreeDetector.Pos pos) {
            return blocks.getOrDefault(pos, "AIR");
        }

        @Override
        public boolean placed(TreeDetector.Pos pos) {
            return placedBlocks.contains(pos);
        }

        @Override
        public boolean available(TreeDetector.Pos pos) {
            return true;
        }
    }

    @Test
    void detectsSimpleOakTree() {
        MockWorld world = new MockWorld();
        // Trunk from y=64 to y=68
        for (int y = 64; y <= 68; y++) {
            world.set(0, y, 0, "OAK_LOG");
        }
        // Canopy of 8 leaves at y=68 around the top
        world.set(1, 68, 0, "OAK_LEAVES");
        world.set(-1, 68, 0, "OAK_LEAVES");
        world.set(0, 68, 1, "OAK_LEAVES");
        world.set(0, 68, -1, "OAK_LEAVES");
        world.set(1, 69, 0, "OAK_LEAVES");
        world.set(-1, 69, 0, "OAK_LEAVES");
        world.set(0, 69, 1, "OAK_LEAVES");
        world.set(0, 69, -1, "OAK_LEAVES");

        TreeDetector.Tree result = detector.detect(
                world, new TreeDetector.Pos(0, 64, 0), definitions, defaultOptions
        );

        assertNotNull(result);
        assertEquals("oak", result.definition().name());
        assertEquals(5, result.logs().size());
        assertEquals(8, result.leaves().size());
    }

    @Test
    void rejectsTreeWithInsufficientLeaves() {
        MockWorld world = new MockWorld();
        for (int y = 64; y <= 68; y++) {
            world.set(0, y, 0, "OAK_LOG");
        }
        // Only 2 leaves, minimum is 5
        world.set(1, 68, 0, "OAK_LEAVES");
        world.set(-1, 68, 0, "OAK_LEAVES");

        TreeDetector.Tree result = detector.detect(
                world, new TreeDetector.Pos(0, 64, 0), definitions, defaultOptions
        );

        assertNull(result, "Tree with fewer leaves than minimum-leaves must be rejected");
    }

    @Test
    void ignoresPlayerPlacedLogs() {
        MockWorld world = new MockWorld();
        for (int y = 64; y <= 68; y++) {
            world.set(0, y, 0, "OAK_LOG");
        }
        for (int i = 1; i <= 6; i++) {
            world.set(i, 68, 0, "OAK_LEAVES");
        }
        // Mark chopped log as player-placed
        world.setPlaced(0, 64, 0, true);

        TreeDetector.Tree result = detector.detect(
                world, new TreeDetector.Pos(0, 64, 0), definitions, defaultOptions
        );

        assertNull(result, "Player-placed initial block must not trigger timber");
    }

    @Test
    void stopsBeforeExceedingMaxLogs() {
        MockWorld world = new MockWorld();
        // 10 logs
        for (int y = 64; y <= 73; y++) {
            world.set(0, y, 0, "OAK_LOG");
        }
        for (int i = 1; i <= 6; i++) {
            world.set(0, 74, i, "OAK_LEAVES");
        }

        // Limit max-logs to 5
        TreeDetector.Options restrictedOptions = new TreeDetector.Options(
                5, 5, true, true, false, Set.of("DIRT")
        );

        TreeDetector.Tree result = detector.detect(
                world, new TreeDetector.Pos(0, 64, 0), definitions, restrictedOptions
        );

        assertNull(result, "Log structure exceeding max-logs must be rejected");
    }

    @Test
    void doesNotFellNeighboringTree() {
        MockWorld world = new MockWorld();
        // Tree A at x=0
        for (int y = 64; y <= 68; y++) {
            world.set(0, y, 0, "OAK_LOG");
        }
        for (int i = 1; i <= 5; i++) {
            world.set(0, 68, i, "OAK_LEAVES");
        }

        // Neighbor Tree B at x=4
        for (int y = 64; y <= 68; y++) {
            world.set(4, y, 0, "OAK_LOG");
        }
        // Leaf between trees touching Tree B's log at x=3
        world.set(3, 68, 0, "OAK_LEAVES");

        TreeDetector.Tree result = detector.detect(
                world, new TreeDetector.Pos(0, 64, 0), definitions, defaultOptions
        );

        assertNotNull(result);
        // Ensure Tree B's logs were NOT included in Tree A's felling
        assertFalse(result.logs().contains(new TreeDetector.Pos(4, 64, 0)));
        assertFalse(result.logs().contains(new TreeDetector.Pos(4, 68, 0)));
    }

    private MockWorld tallOak() {
        MockWorld world = new MockWorld();
        for (int y = 64; y <= 72; y++) world.set(0, y, 0, "OAK_LOG");
        for (int z = 1; z <= 5; z++) world.set(0, 72, z, "OAK_LEAVES");
        return world;
    }

    private MockWorld touchingOaks(int neighborBase) {
        MockWorld world = tallOak();
        world.set(0, 63, 0, "DIRT");
        for (int x = 1; x <= 3; x++) world.set(x, 68, 0, "OAK_LOG");
        world.set(4, neighborBase - 1, 0, "GRASS_BLOCK");
        for (int y = neighborBase; y <= 72; y++) world.set(4, y, 0, "OAK_LOG");
        for (int z = 1; z <= 5; z++) world.set(4, 72, z, "OAK_LEAVES");
        return world;
    }

    @Test
    void aBranchTouchingAnotherTrunkDoesNotTakeItsLogsOrCrown() {
        var cut = new TreeDetector.Pos(0, 64, 0);
        for (int base : new int[]{62, 64, 66}) {
            var world = touchingOaks(base);
            for (boolean upwards : new boolean[]{true, false}) {
                var options = new TreeDetector.Options(150, 5, upwards, true, false, defaultOptions.soil());
                var tree = detector.detect(world, cut, definitions, options);
                assertNotNull(tree);
                assertEquals(12, tree.logs().size(), "Nine trunk logs and three branch logs");
                assertTrue(tree.logs().contains(new TreeDetector.Pos(3, 68, 0)));
                assertTrue(tree.logs().stream().noneMatch(p -> p.x() == 4));
                assertEquals(5, tree.leaves().size());
                assertEquals(tree, detector.detectDomino(world, cut.add(0, 6, 0), definitions, options));
            }
        }
    }

    @Test
    void aNeighborDoesNotCountAgainstTheLogBudget() {
        var world = touchingOaks(64);
        var cut = new TreeDetector.Pos(0, 64, 0);
        var exact = new TreeDetector.Options(12, 5, true, true, false, defaultOptions.soil());
        assertNotNull(detector.detect(world, cut, definitions, exact));
    }

    @Test
    void aContinuousWallCannotBeSplitToBypassTheLogLimit() {
        var world = tallOak();
        for (int x = 0; x < 3; x++) {
            world.set(x, 63, 0, "DIRT");
            for (int y = 64; y <= 72; y++) world.set(x, y, 0, "OAK_LOG");
        }
        var limit = new TreeDetector.Options(18, 5, true, true, false, defaultOptions.soil());
        assertNull(detector.detect(world, new TreeDetector.Pos(0, 64, 0), definitions, limit));
        assertNull(detector.detect(world, new TreeDetector.Pos(0, 66, 0), definitions, limit));
    }

    @Test
    void aPlayerPlacedLogCannotConnectTheBasesAcrossAGap() {
        var world = touchingOaks(64);
        for (int x = 1; x <= 3; x++) {
            world.set(x, 64, 0, "OAK_LOG");
            world.set(x, 63, 0, "DIRT");
        }
        world.setPlaced(2, 64, 0, true);
        var tree = detector.detect(world, new TreeDetector.Pos(0, 64, 0), definitions, defaultOptions);
        assertNotNull(tree);
        assertTrue(tree.logs().contains(new TreeDetector.Pos(1, 64, 0)));
        assertFalse(tree.logs().contains(new TreeDetector.Pos(2, 64, 0)));
        assertTrue(tree.logs().stream().noneMatch(p -> p.x() == 4));
    }

    @Test
    void aNeighborsCrownCannotQualifyABareTree() {
        var world = touchingOaks(64);
        for (int z = 1; z <= 5; z++) world.set(0, 72, z, "AIR");
        assertNull(detector.detect(world, new TreeDetector.Pos(0, 64, 0), definitions, defaultOptions));
    }

    @Test
    void aHighCutKeepsAnUprightBranchWithoutAContinuousSupportBelowIt() {
        var world = touchingOaks(64);
        world.set(2, 69, 0, "OAK_LOG");
        world.set(2, 70, 0, "OAK_LOG");
        world.set(2, 66, 0, "OAK_LOG"); // Air at y=67 separates this from the branch.
        var tree = detector.detect(world, new TreeDetector.Pos(0, 68, 0), definitions, defaultOptions);
        assertNotNull(tree);
        assertEquals(10, tree.logs().size());
        assertTrue(tree.logs().contains(new TreeDetector.Pos(2, 70, 0)));
        assertTrue(tree.logs().stream().noneMatch(p -> p.x() == 4 || p.y() < 68));
    }

    @Test
    void logsUnderTheSoilDoNotJoinAnElevatedTrunkToTheBase() {
        var world = touchingOaks(66);
        for (int x = 1; x <= 4; x++) {
            world.set(x, 64, 0, "OAK_LOG");
            world.set(x, 63, 0, "DIRT");
        }
        var tree = detector.detect(world, new TreeDetector.Pos(0, 64, 0), definitions, defaultOptions);
        assertNotNull(tree);
        assertTrue(tree.logs().contains(new TreeDetector.Pos(4, 64, 0)));
        assertTrue(tree.logs().stream().noneMatch(p -> p.x() == 4 && p.y() >= 66));
    }

    @Test
    void squareTrunksStillShareTheirBaseAndRespectTheCutRequirement() {
        var world = tallOak();
        var strict = new TreeDetector.Options(150, 5, true, true, true, defaultOptions.soil());
        for (int x = -1; x <= 0; x++) {
            for (int z = -1; z <= 0; z++) {
                world.set(x, 63, z, "DIRT");
                for (int y = 64; y <= 72; y++) world.set(x, y, z, "OAK_LOG");
            }
        }
        for (int x = -1; x <= 0; x++) {
            for (int z = -1; z <= 0; z++) {
                var cut = new TreeDetector.Pos(x, 64, z);
                assertEquals(36, detector.detect(world, cut, definitions, defaultOptions).logs().size());
                assertNull(detector.detect(world, cut, definitions, strict));
            }
        }
    }

    @Test
    void highDominoStrikeFindsRootWhilePlayerCutLeavesStump() {
        MockWorld world = tallOak();
        var contact = new TreeDetector.Pos(0, 70, 0);
        var hit = detector.detectDomino(world, contact, definitions, defaultOptions);
        assertNotNull(hit);
        assertEquals(9, hit.logs().size());
        assertTrue(hit.logs().contains(new TreeDetector.Pos(0, 64, 0)));
        assertEquals(3, detector.detect(world, contact, definitions, defaultOptions).logs().size());
    }

    @Test
    void highDominoStrikeCannotBypassLogBudget() {
        var options = new TreeDetector.Options(5, 5, true, true, false, Set.of("DIRT"));
        assertNull(detector.detectDomino(tallOak(), new TreeDetector.Pos(0, 70, 0), definitions, options));
        assertNull(detector.detectDomino(tallOak(), new TreeDetector.Pos(0, 67, 0), definitions, options));
    }

    @Test
    void dominoDescentStopsAtPlacedAndUnrelatedLogs() {
        for (boolean placed : new boolean[]{true, false}) {
            MockWorld world = tallOak();
            if (placed) world.setPlaced(0, 66, 0, true);
            else world.set(0, 66, 0, "BIRCH_LOG");
            var hit = detector.detectDomino(world, new TreeDetector.Pos(0, 70, 0), definitions, defaultOptions);
            assertNotNull(hit);
            assertEquals(6, hit.logs().size());
            assertTrue(hit.logs().stream().allMatch(p -> p.y() > 66));
        }
    }

    @Test
    void radiusUsesNearestTrunkHeightAndIncludesLeavesOnOutlyingBranches() {
        var world = new MockWorld();
        for (int y = 60; y <= 70; y++) world.set(0, y, 0, "LOG");
        world.set(1, 60, 0, "LOG");
        world.set(1, 59, 0, "LOG"); // Beyond the lower end of the trunk.
        world.set(1, 70, 0, "LOG");
        world.set(2, 70, 0, "LEAF"); // Within one block of the branch only.
        world.set(0, 71, 0, "LEAF");
        world.set(0, 72, 0, "LEAF"); // Beyond the upper end of the trunk.
        var def = new TreeDetector.Definition("tree", Set.of("LOG"), Set.of("LEAF"), "SAPLING", 1, 1, false);
        var options = new TreeDetector.Options(20, 1, false, true, false, Set.of());
        var tree = detector.detect(world, new TreeDetector.Pos(0, 64, 0), List.of(def), options);
        assertNotNull(tree);
        assertEquals(13, tree.logs().size());
        assertFalse(tree.logs().contains(new TreeDetector.Pos(1, 59, 0)));
        assertEquals(Set.of(new TreeDetector.Pos(2, 70, 0), new TreeDetector.Pos(0, 71, 0)), tree.leaves());
    }

    @Test
    void sharedOakLogsDoNotGiveAzaleasOakBranchAndLeafRadii() {
        var azalea = new TreeDetector.Definition("azalea", Set.of("OAK_LOG"), Set.of("AZALEA_LEAVES"),
                "AZALEA", 3, 4, false);
        var shared = List.of(definitions.getFirst(), azalea);
        var world = new MockWorld();
        for (int y = 64; y <= 68; y++) world.set(0, y, 0, "OAK_LOG");
        for (int x = 1; x <= 4; x++) world.set(x, 68, 0, "OAK_LOG");
        for (int z = 1; z <= 6; z++) world.set(0, 68, z, "AZALEA_LEAVES");
        world.set(-1, 68, 0, "AZALEA_LEAVES");
        var cut = new TreeDetector.Pos(0, 64, 0);
        var tree = detector.detect(world, cut, shared, defaultOptions);
        assertNotNull(tree);
        assertEquals(azalea, tree.definition());
        assertEquals(8, tree.logs().size());
        assertEquals(5, tree.leaves().size());
        assertFalse(tree.logs().contains(new TreeDetector.Pos(4, 68, 0)));
        assertFalse(tree.leaves().contains(new TreeDetector.Pos(0, 68, 5)));
        assertEquals(tree, detector.detectDomino(world, cut.add(0, 3, 0), shared, defaultOptions));
    }

    @Test
    void sharedLogsCannotEnableDiagonalLeavesForAnotherDefinition() {
        var diagonal = new TreeDetector.Definition("diagonal", Set.of("OAK_LOG"), Set.of("OTHER_LEAVES"),
                "OTHER", 6, 6, true);
        var world = new MockWorld();
        world.set(0, 64, 0, "OAK_LOG");
        for (int z = 1; z <= 5; z++) world.set(1, 64, z, "OAK_LEAVES");
        assertNull(detector.detect(world, new TreeDetector.Pos(0, 64, 0),
                List.of(definitions.getFirst(), diagonal), defaultOptions));
    }

    @Test
    void detectsPoplarTree() {
        List<TreeDetector.Definition> treeDefs = List.of(
                new TreeDetector.Definition(
                        "poplar",
                        Set.of("POPLAR_LOG", "STRIPPED_POPLAR_LOG", "POPLAR_WOOD", "STRIPPED_POPLAR_WOOD"),
                        Set.of("YELLOW_POPLAR_LEAVES", "ORANGE_POPLAR_LEAVES", "RED_POPLAR_LEAVES"),
                        "POPLAR_SAPLING",
                        2.0,
                        4,
                        false
                )
        );

        MockWorld world = new MockWorld();
        // Tall slender Poplar trunk
        for (int y = 64; y <= 72; y++) {
            world.set(0, y, 0, "POPLAR_LOG");
        }
        // Columnar canopy
        for (int y = 68; y <= 73; y++) {
            world.set(1, y, 0, "YELLOW_POPLAR_LEAVES");
            world.set(-1, y, 0, "ORANGE_POPLAR_LEAVES");
            world.set(0, y, 1, "RED_POPLAR_LEAVES");
            world.set(0, y, -1, "YELLOW_POPLAR_LEAVES");
        }

        TreeDetector.Tree result = detector.detect(
                world, new TreeDetector.Pos(0, 64, 0), treeDefs, defaultOptions
        );

        assertNotNull(result);
        assertEquals("poplar", result.definition().name());
        assertEquals(9, result.logs().size());
        assertTrue(result.leaves().size() >= 5);
    }
}

