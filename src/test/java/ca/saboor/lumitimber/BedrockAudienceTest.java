package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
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
        for (int i = 0; i < 100; i++) {
            assertNull(renderer.spawn(stump, stump, data, new Vector3f(), UUID.randomUUID()));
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
        when(renderer.spawn(any(), any(), any(), any(), eq(id))).thenReturn(null, carrier);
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
            verify(renderer, times(2)).spawn(any(), eq(source), eq(data), spawns.capture(), eq(id));
            Vector3f expected = BedrockTreeRenderer.center(offset.getValue(), rotation.getValue());
            assertTrue(expected.x > offset.getValue().x + 0.5f);
            assertTrue(expected.equals(spawns.getValue().add(0.5f, 0.5f, 0.5f), 0.0001f));
            tick.getValue().run();
            verify(renderer, times(2)).spawn(any(), any(), any(), any(), eq(id));
        }
    }
}
