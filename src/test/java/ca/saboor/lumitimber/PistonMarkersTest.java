package ca.saboor.lumitimber;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.PistonMoveReaction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class PistonMarkersTest {
    private final Set<Block> marked = new HashSet<>();
    private final PlacedBlocks markers = mock(PlacedBlocks.class, CALLS_REAL_METHODS);

    PistonMarkersTest() {
        doAnswer(call -> marked.contains(call.getArgument(0, Block.class))).when(markers).contains(any());
        doAnswer(call -> {
            Block block = call.getArgument(0);
            if (call.getArgument(1, Boolean.class)) marked.add(block);
            else marked.remove(block);
            return null;
        }).when(markers).set(any(), anyBoolean());
    }

    @ParameterizedTest
    @EnumSource(value = BlockFace.class, names = {"EAST", "WEST", "UP", "DOWN"})
    void mixedChainMovesOnlyThePlacedMarkers(BlockFace direction) {
        List<Block> line = List.of(mock(), mock(), mock(), mock(), mock());
        for (int i = 0; i < 4; i++) {
            when(line.get(i).getRelative(direction)).thenReturn(line.get(i + 1));
            when(line.get(i).getPistonMoveReaction()).thenReturn(PistonMoveReaction.MOVE);
        }
        marked.addAll(List.of(line.get(0), line.get(1), line.get(3)));
        markers.move(line.subList(0, 4).reversed(), direction);
        assertEquals(Set.of(line.get(1), line.get(2), line.get(4)), marked);
    }

    @Test
    void brokenAttachmentLosesItsMarkerWithoutMarkingAnotherBlock() {
        Block vine = mock(Block.class);
        marked.add(vine);
        when(vine.getPistonMoveReaction()).thenReturn(PistonMoveReaction.BREAK);
        markers.move(List.of(vine), BlockFace.NORTH);
        assertEquals(Set.of(), marked);
        verify(vine, never()).getRelative(any(BlockFace.class));
    }
}
