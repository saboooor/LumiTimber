package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BedrockPrototypeTest {
    private final LumiTimberPlugin plugin = mock(LumiTimberPlugin.class);
    private final BedrockPrototype prototype = new BedrockPrototype(plugin);
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final ArmorStand carrier = mock(ArmorStand.class);
    private final BlockDisplay display = mock(BlockDisplay.class);
    private final BukkitScheduler scheduler = mock(BukkitScheduler.class);
    private final BukkitTask task = mock(BukkitTask.class);
    private final ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);

    @BeforeEach
    void setup() {
        var server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskTimer(eq(plugin), tick.capture(), eq(1L), eq(2L))).thenReturn(task);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(player.getLocation()).thenAnswer(call -> new Location(world, 0, 64, 0));
        when(display.getUniqueId()).thenReturn(UUID.randomUUID());
        when(display.isValid()).thenReturn(true);
        when(carrier.getUniqueId()).thenReturn(UUID.randomUUID());
        when(carrier.isValid()).thenReturn(true);
        when(carrier.getWorld()).thenReturn(world);
        when(world.spawn(any(Location.class), eq(BlockDisplay.class),
                ArgumentMatchers.<Consumer<BlockDisplay>>any())).thenAnswer(call -> {
            call.<Consumer<BlockDisplay>>getArgument(2).accept(display);
            return display;
        });
        when(world.spawn(any(Location.class), eq(ArmorStand.class),
                ArgumentMatchers.<Consumer<ArmorStand>>any())).thenAnswer(call -> {
            call.<Consumer<ArmorStand>>getArgument(2).accept(carrier);
            assertTrue(prototype.contains(carrier.getUniqueId()));
            prototype.acknowledge(carrier.getUniqueId());
            return carrier;
        });
    }

    private void assertRemoved() {
        prototype.acknowledge(carrier.getUniqueId());
        assertFalse(prototype.contains(carrier.getUniqueId()));
        assertFalse(prototype.contains(display.getUniqueId()));
        verify(display).remove();
        verify(carrier).remove();
    }

    @Test
    void unavailableCubeDoesNotSpawnAndAllowsImmediateRetry() {
        when(world.isChunkLoaded(0, 0)).thenReturn(false, true);
        assertFalse(prototype.spawn(player));
        verifyNoInteractions(scheduler, display, carrier);
        assertTrue(prototype.spawn(player));
        prototype.close();
        assertRemoved();
    }

    @Test
    void shutdownDuringDisplayCreationDoesNotLeaveACarrierOrTimer() {
        doAnswer(call -> {
            call.<Consumer<BlockDisplay>>getArgument(2).accept(display);
            prototype.close();
            return display;
        }).when(world).spawn(any(Location.class), eq(BlockDisplay.class), ArgumentMatchers.<Consumer<BlockDisplay>>any());
        assertFalse(prototype.spawn(player));
        verify(display).remove();
        verifyNoInteractions(carrier, scheduler);
    }

    @Test
    void rejectedScheduleReleasesBothEntitiesAndViewer() {
        doThrow(new IllegalStateException("disabled")).doReturn(task)
                .when(scheduler).runTaskTimer(eq(plugin), any(Runnable.class), eq(1L), eq(2L));
        assertFalse(prototype.spawn(player));
        assertRemoved();
        assertTrue(prototype.spawn(player));
        prototype.close();
        verify(task).cancel();
    }

    @Test
    void failedDisplayRemovalStillCleansUpTheCarrier() {
        assertTrue(prototype.spawn(player));
        doThrow(new IllegalStateException("unloaded")).when(display).remove();
        prototype.close();
        verify(task).cancel();
        assertRemoved();
    }

    @Test
    void cancelledCarrierSpawnDoesNotStartATimer() {
        when(carrier.isValid()).thenReturn(false);
        assertFalse(prototype.spawn(player));
        assertRemoved();
        verifyNoInteractions(scheduler);
    }

    @Test
    void animationFailureStopsTheTimerAndAllowsARetry() {
        assertTrue(prototype.spawn(player));
        assertFalse(prototype.spawn(player));
        doThrow(new IllegalStateException("unloaded")).when(display).setInterpolationDelay(0);
        tick.getValue().run();
        verify(task).cancel();
        assertRemoved();
        assertTrue(prototype.spawn(player));
        prototype.close();
    }

    @Test
    void leavingTheWorldEndsTheTestAndShutdownDoesNotRemoveTwice() {
        assertTrue(prototype.spawn(player));
        when(player.getWorld()).thenReturn(mock(World.class));
        tick.getValue().run();
        prototype.close();
        assertRemoved();
        verify(task).cancel();
    }

    @Test
    void disconnectReleasesTheOwnerBeforeTimeout() {
        assertTrue(prototype.spawn(player));
        when(player.isOnline()).thenReturn(false);
        tick.getValue().run();
        assertRemoved();
        verify(task).cancel();
        when(player.isOnline()).thenReturn(true);
        assertTrue(prototype.spawn(player));
        prototype.close();
    }

    @Test
    void expiresAfterTenSeconds() {
        assertTrue(prototype.spawn(player));
        for (int i = 0; i < 100; i++) tick.getValue().run();
        verify(display).setInterpolationDuration(2);
        verify(display, times(100)).setInterpolationDelay(0);
        verify(task, never()).cancel();
        tick.getValue().run();
        assertRemoved();
        verify(task).cancel();
    }
}
