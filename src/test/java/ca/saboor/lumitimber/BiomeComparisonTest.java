package ca.saboor.lumitimber;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BiomeComparisonTest {
    private final LumiTimberPlugin plugin = mock(LumiTimberPlugin.class);
    private final BedrockTintDiagnostic diagnostic = new BedrockTintDiagnostic(plugin);
    private final Player player = mock(Player.class);
    private final World world = mock(World.class); // Location only holds a weak reference.
    private final List<ArmorStand> stands = new ArrayList<>();
    private boolean valid = true;

    @BeforeEach
    void setup() {
        var renderer = mock(BedrockTreeRenderer.class);
        var server = mock(Server.class);
        var scheduler = mock(BukkitScheduler.class);
        when(plugin.bedrockTrees()).thenReturn(renderer);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), anyLong())).thenReturn(mock(BukkitTask.class));
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(renderer.isBedrockPlayer(player.getUniqueId())).thenReturn(true);
        when(world.spawn(any(Location.class), eq(ArmorStand.class),
                ArgumentMatchers.<Consumer<ArmorStand>>any())).thenAnswer(call -> {
            var stand = mock(ArmorStand.class);
            when(stand.getUniqueId()).thenReturn(UUID.randomUUID());
            when(stand.isValid()).thenReturn(valid);
            stands.add(stand);
            call.<Consumer<ArmorStand>>getArgument(2).accept(stand);
            assertNotNull(diagnostic.snapshot(stand.getUniqueId()));
            return stand;
        });
    }

    @Test
    void comparesProductionOakModelsWithIndependentSourceColorsAndCleansUp() {
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare"});
        assertEquals(3, stands.size());
        int[] expected = {0x6A7039, 0x30BB0B, 0xAEA42A};
        for (int i = 0; i < stands.size(); i++) {
            var stand = stands.get(i);
            var id = stand.getUniqueId();
            Object[] state = diagnostic.snapshot(id);
            assertEquals("oak_leaves", state[0]);
            assertArrayEquals(FoliageTint.channels(expected[i]), (float[]) state[3]);
            ((float[]) state[3])[0] = 0;
            diagnostic.acknowledge(id);
            assertArrayEquals(FoliageTint.channels(expected[i]), (float[]) diagnostic.snapshot(id)[3]);
            verify(stand).setVisibleByDefault(false);
            verify(player).showEntity(plugin, stand);
        }
        diagnostic.remove(player.getUniqueId());
        for (var stand : stands) {
            verify(stand).remove();
            diagnostic.acknowledge(stand.getUniqueId());
            assertNull(diagnostic.snapshot(stand.getUniqueId()));
        }
    }

    @Test
    void clearStillWorksWhenGeyserIsUnavailableAndOnlyRemovesTheCallersSamples() {
        var other = mock(Player.class);
        when(other.getUniqueId()).thenReturn(UUID.randomUUID());
        when(other.getLocation()).thenReturn(new Location(world, 0, 64, 1));
        when(plugin.bedrockTrees().isBedrockPlayer(other.getUniqueId())).thenReturn(true);
        String[] command = {"bedrocktinttest", "compare", "swamp"};
        diagnostic.spawn(player, command);
        diagnostic.spawn(other, command);
        when(plugin.bedrockTrees().isBedrockPlayer(player.getUniqueId())).thenThrow(new IllegalStateException("offline"));
        diagnostic.spawn(player, command);
        assertNotNull(diagnostic.snapshot(stands.getFirst().getUniqueId()));
        assertEquals(List.of("clear"), BedrockTintDiagnostic.suggestions(new String[]{"bedrocktinttest", "Cl"}));
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "CLEAR"});
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "clear"});
        verify(stands.getFirst()).remove();
        assertNull(diagnostic.snapshot(stands.getFirst().getUniqueId()));
        assertNotNull(diagnostic.snapshot(stands.getLast().getUniqueId()));
        diagnostic.close();
        verify(stands.getLast()).remove();
    }

    @Test
    void oldCleanupCannotRemoveANewerComparison() {
        String[] command = {"bedrocktinttest", "compare", "swamp"};
        diagnostic.spawn(player, command);
        var timer = ArgumentCaptor.forClass(Runnable.class);
        verify(plugin.getServer().getScheduler()).runTaskLater(eq(plugin), timer.capture(), eq(1200L));
        diagnostic.spawn(player, command);
        timer.getValue().run();
        verify(stands.getFirst()).remove();
        assertNotNull(diagnostic.snapshot(stands.getLast().getUniqueId()));
        diagnostic.close();
    }

    @Test
    void clearingDuringVisibilityCallbackDoesNotScheduleAnOrphanTimer() {
        doAnswer(call -> diagnostic.remove(player.getUniqueId())).when(player).showEntity(eq(plugin), any());
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare"});
        verify(player).showEntity(eq(plugin), any());
        verify(plugin.getServer().getScheduler(), never()).runTaskLater(any(), any(Runnable.class), anyLong());
        for (var stand : stands) verify(stand).remove();
    }

    @Test
    void hereSamplesThePlayersBiomeOnceAndReportsUnknownBiomeFallbacks() {
        assertEquals(List.of("here"), BedrockTintDiagnostic.suggestions(new String[]{"bedrocktinttest", "compare", "her"}));
        Location source = player.getLocation();
        try (var tints = mockStatic(FoliageTint.class, call -> {
            if (call.getMethod().getName().equals("biomeAt")) return "custom:orchard";
            return call.callRealMethod();
        })) {
            diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare", "HERE", "forest", "here"});
            tints.verify(() -> FoliageTint.biomeAt(source));
            verify(player).sendMessage(Component.text("Oak tint comparison | 1 custom:orchard (fallback) #48B518"
                    + " | 2 forest #59AE30 | 3 custom:orchard (fallback) #48B518", NamedTextColor.YELLOW));
            assertArrayEquals(FoliageTint.channels(0x48B518), (float[]) diagnostic.snapshot(stands.getFirst().getUniqueId())[3]);
        }
        diagnostic.close();
    }

    @Test
    void unavailableBiomeLeavesNamedSamplesIntact() {
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare", "swamp"});
        when(world.getBlockAt(any(Location.class))).thenThrow(new IllegalStateException("unloaded"));
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare", "here"});
        assertEquals(1, stands.size());
        assertNotNull(diagnostic.snapshot(stands.getFirst().getUniqueId()));
        diagnostic.close();
    }

    @Test
    void checksTheWholeRowBeforeReplacingExistingSamples() {
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare", "swamp"});
        when(world.isChunkLoaded(-1, 0)).thenReturn(false);
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare"});
        verify(world).isChunkLoaded(-1, 0);
        when(world.getMaxHeight()).thenReturn(65);
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare", "desert"});
        assertEquals(1, stands.size());
        assertNotNull(diagnostic.snapshot(stands.getFirst().getUniqueId()));
        diagnostic.close();
    }

    @Test
    void invalidBiomeDoesNotReplaceAnExistingComparison() {
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare", "Minecraft:Forest"});
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare", "bad_name"});
        assertEquals(1, stands.size());
        assertArrayEquals(FoliageTint.channels(0x59AE30), (float[]) diagnostic.snapshot(stands.getFirst().getUniqueId())[3]);
        assertEquals(List.of("swamp"), BedrockTintDiagnostic.suggestions(new String[]{"bedrocktinttest", "compare", "sw"}));
        diagnostic.close();
        verify(stands.getFirst()).remove();
    }

    @ParameterizedTest
    @ValueSource(longs = {20, 1200})
    void failedSchedulingRollsBackEverySample(long delay) {
        var scheduler = plugin.getServer().getScheduler();
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), eq(delay)))
                .thenThrow(new IllegalStateException("disabled"));
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare"});
        assertEquals(3, stands.size());
        for (var stand : stands) {
            assertNull(diagnostic.snapshot(stand.getUniqueId()));
            verify(stand).remove();
        }
    }

    @Test
    void failedRemovalDoesNotStrandTheOtherSamples() {
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare"});
        doThrow(new IllegalStateException("removed")).when(stands.getFirst()).remove();
        diagnostic.close();
        for (var stand : stands) {
            assertNull(diagnostic.snapshot(stand.getUniqueId()));
            verify(stand).remove();
        }
    }

    @Test
    void cancelledSpawnDoesNotPublishTheRestOfTheRow() {
        valid = false;
        diagnostic.spawn(player, new String[]{"bedrocktinttest", "compare"});
        assertEquals(1, stands.size());
        verify(stands.getFirst()).remove();
        verify(player, never()).showEntity(any(), any());
        assertNull(diagnostic.snapshot(stands.getFirst().getUniqueId()));
    }
}
