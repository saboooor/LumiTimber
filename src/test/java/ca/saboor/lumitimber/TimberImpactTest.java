package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.mockito.Mockito.*;

class TimberImpactTest {
    @ParameterizedTest
    @CsvSource({"true, 20, 1", "false, 20, 1", "true, 3, 0", "false, 3, 0"})
    void onlyChecksDamageAndPlaysEffectsOnActualImpact(boolean bounce, int ticksBeforeShutdown, int impacts) {
        LumiTimberPlugin plugin = mock(LumiTimberPlugin.class);
        Server server = mock(Server.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        when(plugin.namespace()).thenReturn("lumitimber");
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(plugin.bedrockTrees()).thenReturn(mock(BedrockTreeRenderer.class));
        ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);
        when(scheduler.runTaskTimer(eq(plugin), tick.capture(), eq(1L), eq(1L))).thenReturn(mock(BukkitTask.class));

        World world = mock(World.class);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        Location stump = new Location(world, 0, 64, 0);
        BlockDisplay display = mock(BlockDisplay.class);
        when(display.getUniqueId()).thenReturn(UUID.randomUUID());
        when(display.isValid()).thenReturn(true);
        when(world.spawn(any(Location.class), eq(BlockDisplay.class),
                ArgumentMatchers.<Consumer<BlockDisplay>>any())).thenReturn(display);
        Settings settings = mock(Settings.class);
        when(settings.animated()).thenReturn(true);
        when(settings.animationBounce()).thenReturn(bounce);
        when(settings.animationDurationTicks()).thenReturn(10);
        when(settings.maxEntities()).thenReturn(1);
        when(settings.damagePlayers()).thenReturn(true);
        when(settings.particles()).thenReturn(true);
        var piece = new TimberAnimation.Piece(stump, mock(BlockData.class), List.of(), true);
        Runnable complete = mock(Runnable.class);

        try (var animation = new TimberAnimation(plugin)) {
            animation.play(List.of(piece), stump, new Vector(1, 0, 0), null, settings, 0, complete);
            for (int i = 0; i < ticksBeforeShutdown; i++) tick.getValue().run();
        }

        verify(settings, times(impacts)).damagePlayers();
        verify(world, times(impacts)).spawnParticle(eq(Particle.POOF), any(Location.class),
                eq(24), eq(0.8), eq(0.3), eq(0.8), eq(0.08));
        verify(display).remove();
        verify(complete).run();
    }
}
