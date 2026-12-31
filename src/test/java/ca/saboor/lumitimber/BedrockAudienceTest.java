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
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BedrockAudienceTest {
    private final LumiTimberPlugin plugin = mock(LumiTimberPlugin.class);
    private final World world = mock(World.class);
    private final Location stump = new Location(world, 0, 64, 0);

    @Test
    void skipsEveryCarrierAndChecksJavaOnlyAudienceOncePerWorldTick() {
        var renderer = new BedrockTreeRenderer(plugin);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        Player java = mock(Player.class);
        Player bedrock = mock(Player.class);
        UUID bedrockId = UUID.randomUUID();
        when(java.getUniqueId()).thenReturn(UUID.randomUUID());
        when(bedrock.getUniqueId()).thenReturn(bedrockId);
        when(world.getPlayers()).thenReturn(List.of(java));
        renderer.install((uuid, frame) -> fail(), bedrockId::equals, Set.of("oak_log"));

        BlockData data = mock(BlockData.class);
        var piece = new TimberAnimation.Piece(stump, data, List.of(), true);
        for (int i = 0; i < 100; i++) {
            assertNull(renderer.spawn(stump, piece, new Vector3f(), UUID.randomUUID()));
        }
        verify(world).getPlayers();
        verifyNoInteractions(data);
        assertTrue(renderer.waitingForViewer(world));
        when(world.getGameTime()).thenReturn(1L);
        when(world.getPlayers()).thenReturn(List.of(java, bedrock));
        assertFalse(renderer.waitingForViewer(world));
        verify(world, times(2)).getPlayers();
    }

    @Test
    void failedLookupIsCachedOnlyUntilTheNextTick() {
        var renderer = new BedrockTreeRenderer(plugin);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        Player viewer = mock(Player.class);
        when(viewer.getUniqueId()).thenReturn(UUID.randomUUID());
        when(world.getPlayers()).thenReturn(List.of(viewer));
        var lookups = new AtomicInteger();
        renderer.install((uuid, frame) -> fail(), uuid -> {
            if (lookups.incrementAndGet() == 1) throw new IllegalStateException("session not ready");
            return true;
        }, Set.of("oak_log"));

        assertTrue(renderer.waitingForViewer(world));
        assertTrue(renderer.waitingForViewer(world));
        assertEquals(1, lookups.get());
        when(world.getGameTime()).thenReturn(1L);
        assertFalse(renderer.waitingForViewer(world));
        assertEquals(2, lookups.get());
    }

    @Test
    void oneFailedSessionDoesNotHideOtherViewers() {
        var renderer = new BedrockTreeRenderer(plugin);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        Player joining = mock(Player.class);
        Player ready = mock(Player.class);
        UUID joiningId = UUID.randomUUID();
        when(joining.getUniqueId()).thenReturn(joiningId);
        when(ready.getUniqueId()).thenReturn(UUID.randomUUID());
        when(world.getPlayers()).thenReturn(List.of(joining, ready));
        renderer.install((uuid, frame) -> fail(), uuid -> {
            if (joiningId.equals(uuid)) throw new IllegalStateException("session not ready");
            return true;
        }, Set.of("oak_log"));

        assertFalse(renderer.waitingForViewer(world));
        verify(ready).getUniqueId();
    }

    @Test
    void mixedWorldChecksEachSessionOnceAcrossAllPieces() {
        var renderer = new BedrockTreeRenderer(plugin);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(plugin.namespace()).thenReturn("lumitimber");
        var java = mock(Player.class);
        var bedrock = mock(Player.class);
        for (Player player : List.of(java, bedrock)) {
            when(player.getWorld()).thenReturn(world);
            when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        }
        when(world.getPlayers()).thenReturn(List.of(java, bedrock));
        var lookups = new AtomicInteger();
        UUID bedrockId = bedrock.getUniqueId();
        renderer.install((uuid, frame) -> fail(), uuid -> {
            lookups.incrementAndGet();
            return uuid.equals(bedrockId);
        }, Set.of("oak_log"));

        var data = mock(BlockData.class);
        when(data.getMaterial()).thenReturn(Material.OAK_LOG);
        var carrier = mock(ArmorStand.class);
        when(carrier.getWorld()).thenReturn(world);
        when(carrier.getUniqueId()).thenReturn(UUID.randomUUID());
        when(carrier.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(world.spawn(any(Location.class), eq(ArmorStand.class),
                org.mockito.ArgumentMatchers.<Consumer<ArmorStand>>any())).thenAnswer(call -> {
            call.<Consumer<ArmorStand>>getArgument(2).accept(carrier);
            return carrier;
        });
        when(world.createEntity(any(Location.class), eq(ArmorStand.class))).thenReturn(carrier);
        when(carrier.spawnAt(any(), eq(SpawnReason.CUSTOM))).thenReturn(true);

        var piece = new TimberAnimation.Piece(stump, data, List.of(), true);
        for (int i = 0; i < 100; i++) {
            assertSame(carrier, renderer.spawn(stump, piece, new Vector3f(), UUID.randomUUID()));
        }
        verify(bedrock, times(100)).showEntity(plugin, carrier);
        verify(java, never()).showEntity(eq(plugin), any());
        verify(world).getPlayers();
        verify(java).getUniqueId();
        assertEquals(2, lookups.get());
        when(world.getGameTime()).thenReturn(1L);
        when(world.getPlayers()).thenReturn(List.of(java));
        assertTrue(renderer.waitingForViewer(world));
        assertEquals(3, lookups.get());
        when(world.getPlayers()).thenReturn(List.of(java, bedrock));
        renderer.show(bedrock);
        verify(bedrock, times(101)).showEntity(plugin, carrier);
        assertFalse(renderer.waitingForViewer(world));
        assertEquals(5, lookups.get());
        renderer.close();
    }

    @Test
    void lateViewerGetsOneCarrierAtTheCurrentRotatedCenter() {
        var renderer = mock(BedrockTreeRenderer.class);
        var server = mock(Server.class);
        var scheduler = mock(BukkitScheduler.class);
        when(plugin.namespace()).thenReturn("lumitimber");
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(plugin.bedrockTrees()).thenReturn(renderer);
        ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);
        when(scheduler.runTaskTimer(eq(plugin), tick.capture(), eq(1L), eq(1L))).thenReturn(mock(BukkitTask.class));

        var display = mock(BlockDisplay.class);
        var carrier = mock(ArmorStand.class);
        var data = mock(BlockData.class);
        var id = UUID.randomUUID();
        when(display.getUniqueId()).thenReturn(id);
        when(display.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(display.isValid()).thenReturn(true);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(world.spawn(any(Location.class), eq(BlockDisplay.class),
                org.mockito.ArgumentMatchers.<Consumer<BlockDisplay>>any())).thenAnswer(call -> {
            call.<Consumer<BlockDisplay>>getArgument(2).accept(display);
            return display;
        });
        when(renderer.waitingForViewer(world)).thenReturn(true, true, false);
        when(renderer.spawn(any(), any(), any(), eq(id))).thenReturn(null, carrier);
        var settings = mock(Settings.class);
        when(settings.animated()).thenReturn(true);
        when(settings.animationDurationTicks()).thenReturn(10);
        when(settings.maxEntities()).thenReturn(1);
        var source = stump.clone().add(0, 6, 0);
        var piece = new TimberAnimation.Piece(source, data, List.of(), true);

        try (var animation = new TimberAnimation(plugin)) {
            animation.play(List.of(piece), stump, new Vector(1, 0, 0), null, settings, 0, null);
            tick.getValue().run();
            verify(renderer, never()).update(any(), any(), any());
            tick.getValue().run();
            var rotation = ArgumentCaptor.forClass(Quaternionf.class);
            var offset = ArgumentCaptor.forClass(Vector3f.class);
            verify(renderer).update(eq(carrier), offset.capture(), rotation.capture());
            var spawns = ArgumentCaptor.forClass(Vector3f.class);
            verify(renderer, times(2)).spawn(any(), same(piece), spawns.capture(), eq(id));
            Vector3f expected = BedrockTreeRenderer.center(offset.getValue(), rotation.getValue());
            assertTrue(expected.x > offset.getValue().x + 0.5f);
            assertTrue(expected.equals(spawns.getValue().add(0.5f, 0.5f, 0.5f), 0.0001f));
            tick.getValue().run();
            verify(renderer, times(2)).spawn(any(), any(), any(), eq(id));
        }
    }
}
