package ca.saboor.lumitimber;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.List;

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
}
