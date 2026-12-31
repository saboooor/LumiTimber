package ca.saboor.lumitimber;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImpactTargetsTest {
    private static Player player(GameMode mode, double minX) {
        Player player = mock(Player.class);
        when(player.getGameMode()).thenReturn(mode);
        when(player.getBoundingBox()).thenReturn(new BoundingBox(minX, 64, 0, minX + 0.6, 65.8, 0.6));
        return player;
    }

    @Test
    void usesOneViewerSnapshotAndKeepsTheGapsBetweenPiecesSafe() {
        World world = mock(World.class);
        Player near = player(GameMode.SURVIVAL, -2);
        Player far = player(GameMode.ADVENTURE, 10);
        Player gap = player(GameMode.SURVIVAL, 5);
        Player touching = player(GameMode.SURVIVAL, 1.6);
        Player creative = player(GameMode.CREATIVE, 0);
        Player spectator = player(GameMode.SPECTATOR, 0);
        when(world.getPlayers()).thenReturn(List.of(near, far, gap, touching, creative, spectator));

        ImpactTargets targets = new ImpactTargets(world);
        for (int i = 0; i < 500; i++) targets.check(new Location(world, 0, 64, 0));
        targets.check(new Location(world, 10, 65, 0));
        assertEquals(List.of(near, far), targets.hits());
        assertFalse(targets.complete());
        verify(world).getPlayers();
        verify(gap).getBoundingBox();
        verifyNoMoreInteractions(world);
    }

    @Test
    void stopsAfterEveryEligiblePlayerHasBeenHit() {
        World world = mock(World.class);
        Player victim = player(GameMode.SURVIVAL, -0.1);
        when(world.getPlayers()).thenReturn(List.of(victim));
        ImpactTargets targets = new ImpactTargets(world);
        assertFalse(targets.complete());
        targets.check(new Location(world, 0, 64, 0));
        assertTrue(targets.complete());
        assertEquals(List.of(victim), targets.hits());
    }

    @Test
    void damageListenerCanTeleportTheVictimAndProtectTheNextPlayer() {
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
        when(settings.animationBounce()).thenReturn(true);
        when(settings.animationDurationTicks()).thenReturn(10);
        when(settings.maxEntities()).thenReturn(1);
        when(settings.damagePlayers()).thenReturn(true);
        when(settings.damageAmount()).thenReturn(4.0);
        Player first = player(GameMode.SURVIVAL, 0);
        Player second = player(GameMode.ADVENTURE, 0);
        when(world.getPlayers()).thenReturn(List.of(first, second));
        for (Player victim : List.of(first, second)) {
            when(victim.isValid()).thenReturn(true);
            when(victim.getWorld()).thenReturn(world);
            when(victim.getVelocity()).thenAnswer(call -> fail("Ineligible player received knockback"));
        }
        World elsewhere = mock(World.class);
        doAnswer(call -> {
            when(first.getWorld()).thenReturn(elsewhere);
            when(second.getGameMode()).thenReturn(GameMode.CREATIVE);
            return null;
        }).when(first).damage(4.0);

        var piece = new TimberAnimation.Piece(stump, mock(BlockData.class), List.of(), true);
        try (var animation = new TimberAnimation(plugin)) {
            animation.play(List.of(piece), stump, new Vector(1, 0, 0), null, settings, 0, null);
            for (int i = 0; i < 20; i++) tick.getValue().run();
        }

        verify(first).damage(4.0);
        verify(first, never()).setVelocity(any());
        verify(second, never()).damage(anyDouble());
        verify(second, never()).setVelocity(any());
    }
}
