package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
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
        var piece = new TimberAnimation.Piece(pivot, data, List.of(), true);
        return renderer.spawn(pivot, piece, new Vector3f(-0.5f, 0, -0.5f), displayId);
    }

    @Test
    void previewTintReachesTheCarrierWithoutSamplingTheWorld() {
        when(data.getMaterial()).thenReturn(Material.OAK_LEAVES);
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenReturn(true);
        renderer.install((uuid, frame) -> fail(), uuid -> true, Set.of("oak_leaves"));
        var pivot = new Location(world, 0, 64, 0);
        var piece = new TimberAnimation.Piece(pivot, data, List.of(), false, 0x6A7039);
        assertSame(carrier, renderer.spawn(pivot, piece, new Vector3f(), displayId));
        assertArrayEquals(FoliageTint.channels(0x6A7039), (float[]) renderer.snapshot(id)[3]);
        verify(world, never()).getBlockAt(any(Location.class));
        renderer.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unavailableSourceOrDestinationSkipsCarrierWithoutLoadingChunks(boolean sourceUnavailable) {
        when(world.isChunkLoaded(-1, 0)).thenReturn(false);
        var pivot = new Location(world, 0.5, 64, 0.5);
        var source = new Location(world, sourceUnavailable ? -1 : 0, 64, 0);
        var offset = new Vector3f(sourceUnavailable ? -0.5f : -1.5f, 0, -0.5f);
        if (sourceUnavailable) {
            when(data.getMaterial()).thenReturn(Material.OAK_LEAVES);
            renderer.install((uuid, frame) -> fail(), uuid -> true, Set.of("oak_leaves"));
        }
        var piece = new TimberAnimation.Piece(source, data, List.of(), false);

        assertNull(renderer.spawn(pivot, piece, offset, displayId));

        verify(world, never()).getBlockAt(any(Location.class));
        verify(world, never()).createEntity(any(Location.class), eq(ArmorStand.class));
        assertFalse(renderer.isJavaDisplay(displayId));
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
    void oneDisconnectedViewerCannotRollBackAHealthyPlayersCarrier() {
        Player ready = world.getPlayers().getFirst();
        Player disconnected = mock(Player.class);
        when(disconnected.getWorld()).thenReturn(world);
        when(disconnected.getUniqueId()).thenReturn(UUID.randomUUID());
        when(world.getPlayers()).thenReturn(List.of(disconnected, ready));
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenReturn(true);
        doThrow(new IllegalStateException("Disconnected")).when(disconnected).showEntity(plugin, carrier);
        assertSame(carrier, spawn());
        verify(ready).showEntity(plugin, carrier);
        assertTrue(renderer.isJavaDisplay(displayId));
        renderer.close();
        assertRemoved();
    }

    @Test
    void rollsBackViewerSetupFailure() {
        Player player = mock(Player.class);
        when(player.getWorld()).thenReturn(world);
        when(world.getPlayers()).thenReturn(List.of(player));
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenReturn(true);
        doThrow(new IllegalStateException("Disconnected")).when(player).showEntity(plugin, carrier);
        assertNull(spawn());
        verify(player).showEntity(plugin, carrier);
        assertRemoved();
    }

    @Test
    void failedEntityRemovalStillReleasesBothIdsAndCompletesTheFall() {
        var server = mock(Server.class);
        var scheduler = mock(BukkitScheduler.class);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.bedrockTrees()).thenReturn(renderer);
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), eq(1L), eq(1L))).thenReturn(mock(BukkitTask.class));
        var display = mock(BlockDisplay.class);
        when(display.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(display.getUniqueId()).thenReturn(displayId);
        when(display.isValid()).thenReturn(true);
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenReturn(true);
        when(world.spawn(any(Location.class), eq(BlockDisplay.class),
                ArgumentMatchers.<Consumer<BlockDisplay>>any())).thenAnswer(call -> {
            call.<Consumer<BlockDisplay>>getArgument(2).accept(display);
            assertTrue(renderer.isJavaDisplay(displayId));
            return display;
        });
        doThrow(new IllegalStateException("display")).when(display).remove();
        doThrow(new IllegalStateException("carrier")).when(carrier).remove();
        var settings = mock(Settings.class);
        when(settings.animated()).thenReturn(true);
        when(settings.maxEntities()).thenReturn(1);
        var stump = new Location(world, 0, 64, 0);
        var piece = new TimberAnimation.Piece(stump, data, List.of(), true);
        var complete = mock(Runnable.class);
        try (var animation = new TimberAnimation(plugin)) {
            animation.play(List.of(piece), stump, new Vector(1, 0, 0), null, settings, 0, complete);
            assertTrue(renderer.owns(id));
        }
        verify(display).remove();
        verify(complete).run();
        assertRemoved();
    }

    @Test
    void shutdownClearsUnfinishedRegistrationsEvenIfRemovalFails() {
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenReturn(true);
        assertSame(carrier, spawn());
        doThrow(new IllegalStateException("unloaded")).when(carrier).remove();
        renderer.close();
        renderer.close();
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
    void transientFrameFailuresDoNotDisableTheBridgeOrFloodTheLog() {
        var logger = mock(Logger.class);
        when(plugin.getLogger()).thenReturn(logger);
        var attempts = new AtomicInteger();
        renderer.install((uuid, frame) -> {
            if (attempts.incrementAndGet() < 3) throw new IllegalStateException("Geyser reconnecting");
            assertEquals(id, uuid);
            assertEquals(9, frame.length);
        }, uuid -> true, Set.of("oak_log"));
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenReturn(true);
        when(carrier.teleport(any(Location.class))).thenReturn(true);
        assertSame(carrier, spawn());
        for (int i = 1; i <= 3; i++) {
            renderer.update(carrier, new Vector3f(), new Quaternionf().rotationX(i * 0.1f));
        }
        assertTrue(renderer.connected());
        assertEquals(3, attempts.get());
        verify(logger).warning(anyString());
        renderer.close();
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
