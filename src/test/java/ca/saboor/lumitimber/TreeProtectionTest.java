package ca.saboor.lumitimber;

import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TreeProtectionTest {
    private final PluginManager events = mock(PluginManager.class);
    private final PlacedBlocks placed = mock(PlacedBlocks.class);
    private final TreeProtection protection = new TreeProtection(events, placed);
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final Map<Block, BlockData> snapshots = new LinkedHashMap<>();
    private final Block cut = mock(Block.class);
    private final BlockBreakEvent original = new BlockBreakEvent(cut, player);
    private final Block branch = mock(Block.class);
    private final Block leaf = mock(Block.class);

    @BeforeEach
    void setup() {
        when(placed.lookup()).thenReturn(placed::contains);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(cut.getX()).thenReturn(-1);
        for (Block block : List.of(cut, branch, leaf)) {
            var data = mock(BlockData.class);
            when(block.getWorld()).thenReturn(world);
            when(block.getBlockData()).thenReturn(data);
            when(data.matches(data)).thenReturn(true);
            snapshots.put(block, data);
        }
    }

    @Test
    void skipsOnlyTheOriginalBreakAndChecksEveryDominoBlock() {
        assertNotNull(protection.check(snapshots, player, original));
        assertNotNull(protection.check(snapshots, player, null));
        var checks = ArgumentCaptor.forClass(BlockBreakEvent.class);
        verify(events, times(5)).callEvent(checks.capture());
        assertEquals(List.of(branch, leaf, cut, branch, leaf),
                checks.getAllValues().stream().map(BlockBreakEvent::getBlock).toList());
        assertFalse(protection.probing());
    }

    @Test
    void remembersSuppressedDropsOnTheCutAndOnIndividualProbes() {
        original.setDropItems(false);
        doAnswer(call -> {
            var event = call.<BlockBreakEvent>getArgument(0);
            if (event.getBlock() == leaf) event.setDropItems(false);
            return null;
        }).when(events).callEvent(any());
        var direct = protection.check(snapshots, player, original);
        assertEquals(Set.of(cut, leaf), direct.suppressedDrops());
        var domino = protection.check(snapshots, player, null);
        assertEquals(Set.of(leaf), domino.suppressedDrops());
    }

    @Test
    void lastListenerCanInvalidateAnEarlierBlock() {
        doAnswer(call -> {
            assertTrue(protection.probing());
            if (call.<BlockBreakEvent>getArgument(0).getBlock() == leaf) {
                when(branch.getBlockData()).thenReturn(mock(BlockData.class));
            }
            return null;
        }).when(events).callEvent(any());
        assertNull(protection.check(snapshots, player, original));
        assertFalse(protection.probing());
    }

    @Test
    void replacementAtTheCutIsProtectedEvenWithIdenticalBlockData() {
        doAnswer(call -> {
            when(placed.contains(cut)).thenReturn(true);
            return null;
        }).when(events).callEvent(any());
        assertNull(protection.check(snapshots, player, original));
    }

    @Test
    void avoidsReadingUnloadedChunksAfterACallback() {
        doAnswer(call -> {
            when(world.isChunkLoaded(-1, 0)).thenReturn(false);
            return null;
        }).when(events).callEvent(any());
        assertNull(protection.check(snapshots, player, original));
        verify(cut, never()).getBlockData();
        verify(placed, never()).contains(any());
    }

    @Test
    void cancellationOrExceptionDoesNotLeaveProbingSet() {
        doAnswer(call -> {
            call.<BlockBreakEvent>getArgument(0).setCancelled(true);
            return null;
        }).doThrow(new IllegalStateException("listener")).when(events).callEvent(any());
        assertNull(protection.check(snapshots, player, null));
        assertFalse(protection.probing());
        assertThrows(IllegalStateException.class, () -> protection.check(snapshots, player, null));
        assertFalse(protection.probing());
        verify(events, times(2)).callEvent(any());
    }
}
