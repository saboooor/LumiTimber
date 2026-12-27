package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.mockito.Mockito.*;

class TimberDropTest {
    private final LumiTimberPlugin plugin = mock(LumiTimberPlugin.class);
    private final Settings settings = mock(Settings.class);
    private final World forest = mock(World.class);
    private final Location origin = new Location(forest, 2, 64, 4);
    private final Location branch = new Location(forest, 7, 80, 5);
    private final ItemStack loot = mock(ItemStack.class);

    @BeforeEach
    void setup() {
        Server server = mock(Server.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        when(plugin.namespace()).thenReturn("lumitimber");
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), eq(1L), eq(1L))).thenReturn(mock(BukkitTask.class));
        when(forest.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
    }

    private void drop(Player player) {
        var piece = new TimberAnimation.Piece(branch, mock(BlockData.class), List.of(loot), true);
        try (var animation = new TimberAnimation(plugin)) {
            animation.play(List.of(piece), origin, new Vector(1, 0, 0), player, settings, 0, null);
        }
    }

    @ParameterizedTest
    @CsvSource({"false, false", "false, true", "true, false", "true, true"})
    void respectsDropLocationWhenAnimationIsDisabledOrAtCapacity(boolean animated, boolean realistic) {
        when(settings.animated()).thenReturn(animated);
        when(settings.maxEntities()).thenReturn(0);
        when(settings.realisticDrops()).thenReturn(realistic);
        drop(null);
        verify(forest).dropItemNaturally(realistic ? branch : new Location(forest, 2.5, 64, 4.5), loot);
    }

    @Test
    void detachedOriginStillDeliversSourceLootAndCompletes() {
        var piece = new TimberAnimation.Piece(branch, mock(BlockData.class), List.of(loot), true);
        var complete = mock(Runnable.class);
        when(settings.sounds()).thenReturn(true);
        try (var animation = new TimberAnimation(plugin)) {
            animation.play(List.of(piece), new Location(null, 0, 64, 0), null, null, settings, 0, complete);
        }
        verify(forest).dropItemNaturally(branch, loot);
        verify(complete).run();
    }

    @Test
    void immediateSoundFailureStillDeliversLootAndCompletes() {
        when(settings.sounds()).thenReturn(true);
        when(settings.realisticDrops()).thenReturn(true);
        when(plugin.getLogger()).thenReturn(mock(Logger.class));
        var data = mock(BlockData.class);
        when(data.getSoundGroup()).thenThrow(new IllegalStateException("sound"));
        var piece = new TimberAnimation.Piece(branch, data, List.of(loot), true);
        var complete = mock(Runnable.class);
        try (var animation = new TimberAnimation(plugin)) {
            animation.play(List.of(piece), origin, null, null, settings, 0, complete);
        }
        verify(forest).dropItemNaturally(branch, loot);
        verify(complete).run();
    }

    @Test
    void inventoryOverflowUsesPlayerWorldAfterTeleport() {
        World destination = mock(World.class);
        Player player = mock(Player.class);
        Location feet = new Location(destination, -72, 20, 44);
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(settings.addItemsToInventory()).thenReturn(true);
        when(player.isOnline()).thenReturn(true);
        when(player.getLocation()).thenReturn(feet);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.addItem(loot)).thenReturn(new HashMap<>(Map.of(0, loot)));
        drop(player);
        verify(destination).dropItemNaturally(feet, loot);
        verify(forest, never()).dropItemNaturally(any(), any());
    }
}
