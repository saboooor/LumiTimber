package ca.saboor.lumitimber;

import ca.saboor.lumitimber.TreeDetector.Pos;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReplantingTest {
    private static final Material SAPLING = Material.DARK_OAK_SAPLING;
    private static final Pos CORNER = new Pos(-1, 64, -1);
    private static final Set<String> SOIL = Set.of("DIRT");
    private final Replanting replanting = new Replanting(SOIL, false);
    private final List<Block> planted = new ArrayList<>();
    private final World world = mock(World.class);
    private final Map<Pos, Block> base = new LinkedHashMap<>();

    @BeforeEach
    void setup() {
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        for (int x = -1; x <= 0; x++) {
            for (int z = -1; z <= 0; z++) {
                Block site = mock(Block.class);
                when(site.getX()).thenReturn(x);
                when(site.getY()).thenReturn(64);
                when(site.getZ()).thenReturn(z);
                when(site.getWorld()).thenReturn(world);
                when(site.isEmpty()).thenReturn(true);
                Block below = mock(Block.class);
                when(below.getType()).thenReturn(Material.DIRT);
                when(site.getRelative(BlockFace.DOWN)).thenReturn(below);
                when(world.getBlockAt(x, 64, z)).thenReturn(site);
                base.put(new Pos(x, 64, z), site);
            }
        }
    }

    @Test
    void anyCutCornerFindsTheWholeBaseOnlyWhenEnabled() {
        var logs = new java.util.HashSet<>(base.keySet());
        logs.add(CORNER.add(0, 1, 0));
        for (Block cut : base.values()) {
            assertEquals(List.of(cut), replanting.sites(cut, logs, false));
            assertEquals(Set.copyOf(base.values()), Set.copyOf(replanting.sites(cut, logs, true)));
        }
    }

    @Test
    void avoidsPlantingOutsideIncompleteOrIrregularTrunks() {
        var cut = base.get(CORNER);
        var line = Set.of(CORNER, CORNER.add(1, 0, 0), CORNER.add(2, 0, 0), CORNER.add(3, 0, 0));
        assertEquals(List.of(cut), replanting.sites(cut, line, true));
        assertEquals(List.of(cut), replanting.sites(cut, Set.of(CORNER), true));
        verify(world, times(2)).getBlockAt(-1, 64, -1);
        verify(world, never()).getBlockAt(0, 64, 0);
    }

    @Test
    void oneUnavailableSitePreventsPartialPlantingOrChunkLoads() {
        Block cut = base.get(CORNER);
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        assertTrue(replanting.sites(cut, base.keySet(), true).isEmpty());
        verify(world, never()).getBlockAt(0, 64, 0);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        Block site = base.get(new Pos(0, 64, 0));
        when(site.isEmpty()).thenReturn(false);
        assertTrue(replanting.sites(cut, base.keySet(), true).isEmpty());
        assertTrue(replanting.sites(site, base.keySet(), false).isEmpty());
        when(site.isEmpty()).thenReturn(true);
        when(site.getRelative(BlockFace.DOWN).getType()).thenReturn(Material.STONE);
        assertTrue(replanting.sites(cut, base.keySet(), true).isEmpty());
    }

    private static ItemStack stack(Material type, int amount) {
        var stack = mock(ItemStack.class);
        when(stack.getType()).thenReturn(type);
        when(stack.getAmount()).thenReturn(amount);
        return stack;
    }

    private static TimberAnimation.Piece piece(ItemStack... drops) {
        return new TimberAnimation.Piece(null, null, new ArrayList<>(List.of(drops)), false);
    }

    @Test
    void consumesExactlyFourMatchingDropsAcrossPieces() {
        var other = stack(Material.OAK_SAPLING, 12);
        var extra = stack(SAPLING, 5);
        var a = piece(other, stack(SAPLING, 2));
        var b = piece(extra);
        replanting.plant(List.copyOf(base.values()), List.of(a, b), SAPLING, planted::addAll);
        assertEquals(List.copyOf(base.values()), planted);
        for (Block site : base.values()) verify(site).setType(SAPLING, true);
        assertEquals(List.of(other), a.drops());
        assertEquals(List.of(extra), b.drops());
        verify(extra).setAmount(3);
        verify(other, never()).setAmount(anyInt());
    }

    @Test
    void insufficientDropsStayAvailableForLootOrASingleReplant() {
        var a = stack(SAPLING, 1);
        var b = stack(SAPLING, 2);
        var piece = piece(a, b);
        replanting.plant(List.copyOf(base.values()), List.of(piece), SAPLING, planted::addAll);
        assertTrue(planted.isEmpty());
        for (Block site : base.values()) verify(site, never()).setType(any(), anyBoolean());
        assertEquals(List.of(a, b), piece.drops());
        verify(b, never()).setAmount(anyInt());
        replanting.plant(List.of(base.get(CORNER)), List.of(piece), SAPLING, planted::addAll);
        assertEquals(List.of(base.get(CORNER)), planted);
        assertEquals(List.of(b), piece.drops());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    void partialPlacementChargesOnlyForSuccessfulSites(int successful) {
        var sites = List.copyOf(base.values());
        var stack = stack(SAPLING, 4);
        var piece = piece(stack);
        doThrow(new IllegalStateException("update")).when(sites.get(successful)).setType(SAPLING, true);
        assertThrows(IllegalStateException.class, () -> replanting.plant(sites, List.of(piece), SAPLING, planted::addAll));
        assertEquals(sites.subList(0, successful), planted);
        for (Block site : planted) verify(site).setType(SAPLING, true);
        if (successful == 0) verify(stack, never()).setAmount(anyInt());
        else verify(stack).setAmount(4 - successful);
        assertEquals(List.of(stack), piece.drops());
        for (Block site : sites.subList(successful + 1, sites.size())) verify(site, never()).setType(any(), anyBoolean());
    }

    private enum Interruption { OCCUPIED, SOIL_CHANGED, UNLOADED, FAILED_UPDATE }

    @ParameterizedTest
    @EnumSource(Interruption.class)
    void interruptedSquareProtectsOnlyThePlantedSiteAndReturnsTheRest(Interruption change, @TempDir Path dir)
            throws IOException {
        var cut = base.get(CORNER);
        var next = base.get(CORNER.add(1, 0, 0));
        var saplings = stack(SAPLING, 4);
        when(cut.getDrops()).thenReturn(List.of(saplings));
        var player = mock(Player.class);
        doAnswer(call -> {
            // Planting uses physics, so another listener can change the next site.
            switch (change) {
                case OCCUPIED -> when(next.isEmpty()).thenReturn(false);
                case SOIL_CHANGED -> when(next.getRelative(BlockFace.DOWN).getType()).thenReturn(Material.STONE);
                case UNLOADED -> when(world.isChunkLoaded(0, -1)).thenReturn(false);
                case FAILED_UPDATE -> doThrow(new IllegalStateException("update")).when(next).setType(SAPLING, true);
            }
            return null;
        }).when(cut).setType(SAPLING, true);

        var plugin = fellSquare(dir, player);

        verify(cut).setType(SAPLING, true);
        if (change != Interruption.FAILED_UPDATE) verify(next, never()).setType(SAPLING, true);
        if (change == Interruption.UNLOADED) verify(next).isEmpty(); // Preflight only
        verify(base.get(CORNER.add(0, 0, 1)), never()).setType(SAPLING, true);
        verify(saplings).setAmount(3);
        verify(world).dropItemNaturally(cut.getLocation(), saplings);

        when(world.isChunkLoaded(0, -1)).thenReturn(true);
        when(cut.getType()).thenReturn(SAPLING);
        when(next.getType()).thenReturn(SAPLING);
        var protectedBreak = new BlockBreakEvent(cut, player);
        var unrelated = new BlockBreakEvent(next, player);
        plugin.onChop(protectedBreak);
        plugin.onChop(unrelated);
        assertTrue(protectedBreak.isCancelled());
        assertFalse(unrelated.isCancelled());
    }

    private LumiTimberPlugin fellSquare(Path dir, Player player) throws IOException {
        var blocks = new LinkedHashMap<Block, BlockData>();
        base.forEach((pos, block) -> {
            when(block.getLocation()).thenReturn(new Location(world, pos.x(), pos.y(), pos.z()));
            blocks.put(block, mock(BlockData.class));
        });
        var oak = new TreeDetector.Definition("dark_oak", Set.of("DARK_OAK_LOG"), Set.of("DARK_OAK_LEAVES"),
                SAPLING.name(), 4, 5, false);
        var tree = new TreeDetector.Tree(oak, base.keySet(), Set.of());
        try (var materials = mockStatic(Material.class)) {
            var dirt = mock(Material.class);
            when(dirt.name()).thenReturn("DIRT");
            when(dirt.isBlock()).thenReturn(true);
            materials.when(() -> Material.matchMaterial("DIRT")).thenReturn(dirt);
            materials.when(() -> Material.matchMaterial("DARK_OAK_SAPLING")).thenReturn(SAPLING);
            var plugin = PluginTestSupport.enable(dir, """
                    trees: {}
                    effects: {sounds: false, particles: false}
                    animation: {enabled: false}
                    replant: {match-square-trunks: true, soil: [DIRT]}
                    """);
            var harvest = new TreeProtection.Harvest(blocks, Set.of());
            plugin.fellTree(base.get(CORNER), tree, harvest, null, player, null, 1);
            return plugin;
        }
    }

    @Test
    void freePlantingNeverInspectsOrConsumesDrops() {
        var stack = mock(ItemStack.class);
        new Replanting(SOIL, true).plant(List.copyOf(base.values()), List.of(piece(stack)), SAPLING, planted::addAll);
        assertEquals(List.copyOf(base.values()), planted);
        verifyNoInteractions(stack);
        for (Block site : base.values()) verify(site).setType(SAPLING, true);
    }
}
