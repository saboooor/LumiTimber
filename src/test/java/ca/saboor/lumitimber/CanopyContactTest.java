package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.Vector;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CanopyContactTest {
    private static final float MAX = (float) Math.toRadians(88);
    private final World world = mock(World.class);
    private final Location pivot = new Location(world, 1, 64, 0.5);
    private final Vector direction = new Vector(1, 0, 0);
    private final Vector3f offset = new Vector3f(0, 2, -0.5f);
    private final BlockData ground = mock(BlockData.class);

    @BeforeEach
    void setup() {
        Block block = mock(Block.class);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenReturn(block);
        when(block.getBlockData()).thenReturn(ground);
        when(ground.isFaceSturdy(BlockFace.UP, BlockSupport.FULL)).thenReturn(true);
    }

    @Test
    void cornerMeetsTheGroundAtTheProjectedColumn() {
        float angle = CanopyContact.limit(pivot, direction, offset, MAX);
        assertEquals(0, 2 * Math.cos(angle) - Math.sin(angle), 1e-6);
        verify(world).getBlockAt(3, 63, 0);
        assertEquals(angle, CanopyContact.limit(pivot, direction, new Vector3f(0, 3, -0.5f), angle));
    }

    @Test
    void checksDiagonalFallsAndKeepsLowCanopiesFromStoppingUpright() {
        var diagonal = new Vector(-1, 0, -1).normalize();
        float angle = CanopyContact.limit(pivot, diagonal, new Vector3f(-1, 2, -1), MAX);
        assertEquals(Math.atan2(2, Math.sqrt(2)), angle, 1e-6);
        assertEquals(Math.PI / 4, CanopyContact.limit(pivot, direction, new Vector3f(5, 1, 0), MAX), 1e-6);
    }

    @Test
    void ignoresUnloadedChunksAndUnsupportedCorners() {
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        assertEquals(MAX, CanopyContact.limit(pivot, direction, offset, MAX));
        verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(ground.isFaceSturdy(BlockFace.UP, BlockSupport.FULL)).thenReturn(false);
        assertEquals(MAX, CanopyContact.limit(pivot, direction, offset, MAX));
        assertEquals(MAX, CanopyContact.limit(pivot, direction, new Vector3f(-3, 1, 0), MAX));
        verify(world).getBlockAt(anyInt(), anyInt(), anyInt());
    }
}
