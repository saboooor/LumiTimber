package ca.saboor.lumitimber;

import ca.saboor.lumitimber.TreeDetector.Pos;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
            assertEquals(List.of(cut), Replanting.sites(cut, logs, SOIL, false));
            assertEquals(Set.copyOf(base.values()), Set.copyOf(Replanting.sites(cut, logs, SOIL, true)));
        }
    }

    @Test
    void avoidsPlantingOutsideIncompleteOrIrregularTrunks() {
        var cut = base.get(CORNER);
        var line = Set.of(CORNER, CORNER.add(1, 0, 0), CORNER.add(2, 0, 0), CORNER.add(3, 0, 0));
        assertEquals(List.of(cut), Replanting.sites(cut, line, SOIL, true));
        assertEquals(List.of(cut), Replanting.sites(cut, Set.of(CORNER), SOIL, true));
        verify(world, times(2)).getBlockAt(-1, 64, -1);
        verify(world, never()).getBlockAt(0, 64, 0);
    }

    @Test
    void oneUnavailableSitePreventsPartialPlantingOrChunkLoads() {
        Block cut = base.get(CORNER);
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        assertTrue(Replanting.sites(cut, base.keySet(), SOIL, true).isEmpty());
        verify(world, never()).getBlockAt(0, 64, 0);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        Block site = base.get(new Pos(0, 64, 0));
        when(site.isEmpty()).thenReturn(false);
        assertTrue(Replanting.sites(cut, base.keySet(), SOIL, true).isEmpty());
        assertTrue(Replanting.sites(site, base.keySet(), SOIL, false).isEmpty());
        when(site.isEmpty()).thenReturn(true);
        when(site.getRelative(BlockFace.DOWN).getType()).thenReturn(Material.STONE);
        assertTrue(Replanting.sites(cut, base.keySet(), SOIL, true).isEmpty());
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
        assertTrue(Replanting.plant(List.copyOf(base.values()), List.of(a, b), SAPLING, false));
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
        assertFalse(Replanting.plant(List.copyOf(base.values()), List.of(piece), SAPLING, false));
        for (Block site : base.values()) verify(site, never()).setType(any(), anyBoolean());
        assertEquals(List.of(a, b), piece.drops());
        verify(b, never()).setAmount(anyInt());
        assertTrue(Replanting.plant(List.of(base.get(CORNER)), List.of(piece), SAPLING, false));
        assertEquals(List.of(b), piece.drops());
    }

    @Test
    void partialPlacementChargesOnlyForSuccessfulSites() {
        var sites = List.copyOf(base.values());
        var stack = stack(SAPLING, 4);
        var piece = piece(stack);
        doThrow(new IllegalStateException("update")).when(sites.get(1)).setType(SAPLING, true);
        assertThrows(IllegalStateException.class, () -> Replanting.plant(sites, List.of(piece), SAPLING, false));
        verify(sites.getFirst()).setType(SAPLING, true);
        verify(stack).setAmount(3);
        assertEquals(List.of(stack), piece.drops());
        verify(sites.get(2), never()).setType(any(), anyBoolean());
    }

    @Test
    void freePlantingNeverInspectsOrConsumesDrops() {
        var stack = mock(ItemStack.class);
        assertTrue(Replanting.plant(List.copyOf(base.values()), List.of(piece(stack)), SAPLING, true));
        verifyNoInteractions(stack);
        for (Block site : base.values()) verify(site).setType(SAPLING, true);
    }
}
