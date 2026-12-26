package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.persistence.PersistentDataContainer;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BedrockCarrierTest {
    private final LumiTimberPlugin plugin = mock(LumiTimberPlugin.class);
    private final BedrockTreeRenderer renderer = new BedrockTreeRenderer(plugin);
    private final World world = mock(World.class);
    private final ArmorStand carrier = mock(ArmorStand.class);
    private final BlockData data = mock(BlockData.class);
    private final UUID displayId = UUID.randomUUID();
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(plugin.namespace()).thenReturn("lumitimber");
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(data.getMaterial()).thenReturn(Material.OAK_LOG);
        when(carrier.getUniqueId()).thenReturn(id);
        when(carrier.getWorld()).thenReturn(world);
        when(carrier.isValid()).thenReturn(true);
        when(carrier.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(world.createEntity(any(Location.class), eq(ArmorStand.class))).thenReturn(carrier);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        Player viewer = mock(Player.class);
        when(viewer.getWorld()).thenReturn(world);
        when(viewer.getUniqueId()).thenReturn(UUID.randomUUID());
        when(world.getPlayers()).thenReturn(List.of(viewer));
        renderer.install((uuid, frame) -> fail("Unexpected frame"), uuid -> true, Set.of("oak_log"));
    }

    private ArmorStand spawn() {
        Location pivot = new Location(world, 0.5, 64, 0.5);
        return renderer.spawn(pivot, pivot, data, new Vector3f(-0.5f, 0, -0.5f), displayId);
    }

    private void assertRemoved() {
        assertFalse(renderer.owns(id));
        assertFalse(renderer.isJavaDisplay(displayId));
        assertNull(renderer.snapshot(id));
        verify(carrier).remove();
    }

    @Test
    void publishesBothIdsBeforeSpawnAndRollsBackCancellation() {
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenAnswer(call -> {
            assertTrue(renderer.isJavaDisplay(displayId));
            assertEquals("oak_log", renderer.snapshot(id)[0]);
            return false;
        });
        assertNull(spawn());
        assertRemoved();
    }

    @Test
    void rollsBackViewerSetupFailure() {
        Player player = mock(Player.class);
        when(player.getWorld()).thenReturn(world);
        when(world.getPlayers()).thenReturn(List.of(player));
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenReturn(true);
        doThrow(new IllegalStateException("Disconnected")).when(player).showEntity(plugin, carrier);
        assertThrows(IllegalStateException.class, this::spawn);
        assertRemoved();
    }

    @Test
    void removalDuringTeleportDoesNotResurrectTheSnapshot() {
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenReturn(true);
        when(carrier.teleport(any(Location.class))).thenAnswer(call -> {
            renderer.remove(carrier);
            return true;
        });
        assertSame(carrier, spawn());
        renderer.update(carrier, new Vector3f(), new Quaternionf().rotationX(1));
        assertRemoved();
    }

    @Test
    void rejectedTeleportDoesNotAdvanceRotationOrSendFrame() {
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenReturn(true);
        assertSame(carrier, spawn());
        renderer.update(carrier, new Vector3f(), new Quaternionf().rotationX(1));
        verify(carrier).teleport(any(Location.class));
        assertArrayEquals(new float[6], (float[]) renderer.snapshot(id)[2]);
        renderer.remove(carrier);
        renderer.remove(carrier);
        assertRemoved();
    }
}
