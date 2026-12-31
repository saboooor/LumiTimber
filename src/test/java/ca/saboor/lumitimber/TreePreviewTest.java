package ca.saboor.lumitimber;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TreePreviewTest {
    private final World world = mock(World.class);
    private final BlockData log = mock(BlockData.class);
    private final BlockData leaves = mock(BlockData.class);

    @Test
    void offersEveryPackLeafWithAMatchingLog() throws IOException {
        var catalog = Files.readAllLines(Path.of("bedrock-prototype/src/main/resources/tree-materials.txt"));
        var leaves = catalog.stream().filter(name -> name.endsWith("_leaves")).collect(Collectors.toSet());
        for (var species : TreePreview.SPECIES.values()) {
            assertTrue(catalog.contains(species.log().name().toLowerCase(Locale.ROOT)));
            assertTrue(leaves.remove(species.leaves().name().toLowerCase(Locale.ROOT)));
        }
        assertTrue(leaves.isEmpty(), leaves::toString);
        assertEquals(Material.OAK_LOG, TreePreview.SPECIES.get("flowering_azalea").log());
    }

    @Test
    void previewCommandAppliesTheChosenBiomeToLeavesAlone() {
        var plugin = mock(LumiTimberPlugin.class);
        var renderer = mock(BedrockTreeRenderer.class);
        var animation = mock(TimberAnimation.class);
        var player = mock(Player.class);
        var settings = mock(Settings.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        when(world.getMaxHeight()).thenReturn(100);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(plugin.bedrockTrees()).thenReturn(renderer);
        when(renderer.connected()).thenReturn(true);
        when(settings.animated()).thenReturn(true);
        when(settings.maxEntities()).thenReturn(25);
        when(settings.preview()).thenReturn(settings);
        try (var bukkit = mockStatic(Bukkit.class); var prototype = new BedrockPrototype(plugin)) {
            bukkit.when(() -> Bukkit.createBlockData(Material.OAK_LOG)).thenReturn(log);
            bukkit.when(() -> Bukkit.createBlockData(Material.OAK_LEAVES)).thenReturn(leaves);
            prototype.preview(player, new String[]{"bedrocktest", "tree", "oak", "Minecraft:Swamp"}, animation, settings);
            verify(animation).play(argThat(pieces -> pieces.size() == 25 && pieces.stream().allMatch(piece ->
                    piece.isLog() ? piece.previewTint() == null : Integer.valueOf(0x6A7039).equals(piece.previewTint()))),
                    any(), any(), eq(player), eq(settings), eq(0), any());
            verify(player).sendMessage(Component.text("Previewing oak | Bedrock swamp #6A7039 | Java uses the local biome.",
                    NamedTextColor.GREEN));
        }
    }

    @Test
    void layoutUsesUniquePositionsAndFallsAcrossTheView() {
        for (int yaw = 0; yaw < 360; yaw += 45) {
            Location viewer = new Location(world, -10.3, 64, 11.7, yaw, 15);
            TreePreview tree = TreePreview.create(viewer, log, leaves, null);
            Vector forward = viewer.getDirection().setY(0).normalize();
            assertEquals(0, tree.direction().dot(forward), 0.0001);
            assertEquals(1, tree.direction().length(), 0.0001);
            assertEquals(8, tree.origin().toVector().subtract(viewer.toVector()).dot(forward), 0.0001);
            assertEquals(25, tree.pieces().size());
            assertEquals(25, tree.pieces().stream().map(TimberAnimation.Piece::source).distinct().count());
            assertEquals(4, tree.pieces().stream().filter(TimberAnimation.Piece::isLog).count());
            for (var piece : tree.pieces()) {
                assertSame(piece.isLog() ? log : leaves, piece.data());
                assertTrue(piece.drops().isEmpty());
                assertNull(piece.previewTint());
            }
        }
    }

    @Test
    void checksHeightLoadedChunksAndSharedBudgetBeforeSpawning() {
        when(world.getMaxHeight()).thenReturn(100);
        TreePreview tree = TreePreview.create(new Location(world, 1, 64, 1), log, leaves, null);
        assertFalse(tree.fits(0, 25));
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        assertTrue(tree.fits(5, 30));
        assertFalse(tree.fits(6, 30));
        assertFalse(tree.fits(Integer.MAX_VALUE, 30));
        when(world.getMaxHeight()).thenReturn(68);
        assertFalse(tree.fits(0, 25));
    }

    @Test
    void normalAnimationTicksAndCleansUpWithoutGameplayEffects() {
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        var plugin = mock(LumiTimberPlugin.class);
        var server = mock(Server.class);
        var scheduler = mock(BukkitScheduler.class);
        when(plugin.namespace()).thenReturn("lumitimber");
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(plugin.bedrockTrees()).thenReturn(mock(BedrockTreeRenderer.class));
        var tick = ArgumentCaptor.forClass(Runnable.class);
        when(scheduler.runTaskTimer(eq(plugin), tick.capture(), eq(1L), eq(1L))).thenReturn(mock(BukkitTask.class));
        var display = mock(BlockDisplay.class);
        when(display.getUniqueId()).thenReturn(UUID.randomUUID());
        when(display.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(display.isValid()).thenReturn(true);
        when(world.spawn(any(Location.class), eq(BlockDisplay.class),
                ArgumentMatchers.<Consumer<BlockDisplay>>any())).thenAnswer(call -> {
            call.<Consumer<BlockDisplay>>getArgument(2).accept(display);
            return display;
        });

        TreePreview tree = TreePreview.create(new Location(world, 0, 64, 0), log, leaves, null);
        Settings live = new Settings(List.of(), null, Set.of(), true, Settings.ToppleMode.ALWAYS, true, true,
                true, true, 3, true, true, true, true, true, true, true, 24, 25, 20, 1, true, 14, true, 2);
        Settings preview = live.preview();
        assertFalse(preview.damagePlayers() || preview.domino() || preview.sounds() || preview.particles());
        assertEquals(0, preview.fallTowardsPlayerChance());
        var done = mock(Runnable.class);
        try (var animation = new TimberAnimation(plugin)) {
            animation.play(tree.pieces(), tree.origin(), tree.direction(), null, preview, 0, done);
            for (int i = 0; i < 24; i++) tick.getValue().run();
            assertEquals(25, animation.totalActiveBlocks());
            for (int i = 0; i < 6; i++) tick.getValue().run();
            assertEquals(0, animation.totalActiveBlocks());
        }
        verify(done).run();
        verify(display, times(25)).setInterpolationDuration(1);
        verify(display, times(25 * 29)).setInterpolationDelay(0);
        verify(display, times(25)).remove();
        verify(world, never()).getPlayers();
        verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
        verify(plugin, never()).tryDominoFell(any(), any(), any(), anyInt());
    }
}
