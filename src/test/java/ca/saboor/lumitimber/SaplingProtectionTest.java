package ca.saboor.lumitimber;

import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SaplingProtectionTest {
    private final SaplingProtection protection = new SaplingProtection();
    private final Plugin plugin = mock(Plugin.class);
    private final BukkitScheduler scheduler = mock(BukkitScheduler.class);
    private final World world = mock(World.class);
    private final Block site = mock(Block.class);

    @BeforeEach
    void setup() {
        var server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(site.getWorld()).thenReturn(world);
        when(site.getType()).thenReturn(Material.OAK_SAPLING);
    }

    @Test
    void expiredTimerCannotExposeANewerPlantingAtTheSameSite() {
        var other = mock(Block.class);
        when(other.getWorld()).thenReturn(world);
        when(other.getZ()).thenReturn(1);
        when(other.getType()).thenReturn(Material.OAK_SAPLING);
        protection.protect(plugin, List.of(site, other), Material.OAK_SAPLING, 3);
        protection.protect(plugin, List.of(site), Material.OAK_SAPLING, 3);
        var timers = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler, times(2)).runTaskLater(eq(plugin), timers.capture(), eq(60L));
        timers.getAllValues().getFirst().run();
        assertFalse(protection.protects(other));
        assertTrue(protection.protects(site));
        timers.getValue().run();
        assertFalse(protection.protects(site));
    }

    @Test
    void protectionDoesNotFollowGrowthOrPlayerReplacements() {
        protection.protect(plugin, List.of(site), Material.OAK_SAPLING, 3);
        when(site.getType()).thenReturn(Material.OAK_LOG);
        assertFalse(protection.protects(site));
        when(site.getType()).thenReturn(Material.OAK_SAPLING);
        assertFalse(protection.protects(site));
        protection.protect(plugin, List.of(site), Material.OAK_SAPLING, 3);
        protection.replaced(site);
        assertFalse(protection.protects(site));
    }

    @Test
    void identicalCoordinatesInAnotherWorldAreNotProtected() {
        var other = mock(World.class);
        when(other.getUID()).thenReturn(UUID.randomUUID());
        protection.protect(plugin, List.of(site), Material.OAK_SAPLING, 3);
        when(site.getWorld()).thenReturn(other);
        assertFalse(protection.protects(site));
        when(site.getWorld()).thenReturn(world);
        assertTrue(protection.protects(site));
    }

    @Test
    void failedTimerDoesNotLeavePermanentProtection() {
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), eq(60L)))
                .thenThrow(new IllegalStateException("disabled"));
        assertThrows(IllegalStateException.class,
                () -> protection.protect(plugin, List.of(site), Material.OAK_SAPLING, 3));
        assertFalse(protection.protects(site));
    }
}
