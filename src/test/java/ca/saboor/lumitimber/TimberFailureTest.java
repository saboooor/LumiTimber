package ca.saboor.lumitimber;

import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class TimberFailureTest {
    private final LumiTimberPlugin plugin = mock(LumiTimberPlugin.class);
    private final World world = mock(World.class);
    private final Location stump = new Location(world, 0, 64, 0);
    private final BlockDisplay first = mock(BlockDisplay.class);
    private final BlockDisplay second = mock(BlockDisplay.class);
    private final Settings settings = mock(Settings.class);
    private final Runnable done = mock(Runnable.class);
    private final ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);
    private TimberAnimation animation;

    @BeforeEach
    void setup() {
        var server = mock(Server.class);
        var scheduler = mock(BukkitScheduler.class);
        when(plugin.namespace()).thenReturn("lumitimber");
        when(plugin.getLogger()).thenReturn(mock(Logger.class));
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(plugin.bedrockTrees()).thenReturn(mock(BedrockTreeRenderer.class));
        when(scheduler.runTaskTimer(eq(plugin), tick.capture(), eq(1L), eq(1L))).thenReturn(mock(BukkitTask.class));
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        for (BlockDisplay display : List.of(first, second)) {
            when(display.getUniqueId()).thenReturn(UUID.randomUUID());
            when(display.isValid()).thenReturn(true);
        }
        when(world.spawn(any(Location.class), eq(BlockDisplay.class),
                ArgumentMatchers.<Consumer<BlockDisplay>>any())).thenReturn(first, second);
        when(settings.animated()).thenReturn(true);
        when(settings.animationDurationTicks()).thenReturn(10);
        when(settings.animationBounce()).thenReturn(true);
        when(settings.maxEntities()).thenReturn(2);
        animation = new TimberAnimation(plugin);
    }

    @AfterEach
    void close() { animation.close(); }

    private void play(Runnable completion, ItemStack... drops) {
        var pieces = java.util.Arrays.stream(drops)
                .map(item -> new TimberAnimation.Piece(stump, mock(BlockData.class), List.of(item), true))
                .toList();
        animation.play(pieces, stump, new Vector(1, 0, 0), null, settings, 0, completion);
    }

    private void advance(int count) {
        for (int i = 0; i < count; i++) tick.getValue().run();
    }

    @Test
    void failingTreeCannotStarveAnotherOrRepeatAnImpact() {
        var other = mock(Runnable.class);
        var loot = mock(ItemStack.class);
        play(done, loot);
        play(other, mock(ItemStack.class));
        doThrow(new IllegalStateException("display")).when(first).setInterpolationDelay(anyInt());
        doThrow(new IllegalStateException("callback")).when(done).run();
        advance(1);
        verify(first).remove();
        verify(second).setInterpolationDelay(0);
        verify(second, never()).remove();
        advance(20);
        verify(first).remove();
        verify(world).dropItemNaturally(any(Location.class), eq(loot));
        verify(done).run();
        verify(other).run();
        verify(second).remove();
        verify(settings).damagePlayers();
    }

    @Test
    void failedDropDoesNotRetryOrLoseTheRestOfTheTree() {
        var failed = mock(ItemStack.class);
        var remaining = mock(ItemStack.class);
        when(world.dropItemNaturally(any(Location.class), eq(failed))).thenThrow(new IllegalStateException("drop"));
        play(done, failed, remaining);
        advance(20);
        verify(world).dropItemNaturally(any(Location.class), eq(failed));
        verify(world).dropItemNaturally(any(Location.class), eq(remaining));
        verify(first).remove();
        verify(second).remove();
        verify(done).run();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void immediateDropsAlsoContinueAfterAFailure(boolean animated) {
        when(settings.animated()).thenReturn(animated);
        when(settings.maxEntities()).thenReturn(1);
        var failed = mock(ItemStack.class);
        var remaining = mock(ItemStack.class);
        when(world.dropItemNaturally(any(Location.class), eq(failed))).thenThrow(new IllegalStateException("drop"));
        play(done, failed, remaining);
        verify(world).dropItemNaturally(any(Location.class), eq(failed));
        verify(world).dropItemNaturally(any(Location.class), eq(remaining));
        verify(done).run();
        verify(first, never()).remove();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedStackDoesNotDiscardTheOtherDropsFromTheSamePiece(boolean realistic) {
        when(settings.realisticDrops()).thenReturn(realistic);
        var failed = mock(ItemStack.class);
        var remaining = mock(ItemStack.class);
        when(world.dropItemNaturally(any(Location.class), eq(failed))).thenThrow(new IllegalStateException("drop"));
        var piece = new TimberAnimation.Piece(stump, mock(BlockData.class), List.of(failed, remaining), true);
        animation.play(List.of(piece), stump, new Vector(1, 0, 0), null, settings, 0, done);
        advance(20);
        verify(world).dropItemNaturally(any(Location.class), eq(failed));
        verify(world).dropItemNaturally(any(Location.class), eq(remaining));
        verify(done).run();
    }

    @ParameterizedTest
    @CsvSource({"false, 2", "true, 1", "true, 2"})
    void remainingLootUsesTheStumpIfTheFirstDropUnloadsTheBranchChunk(boolean animated, int budget) {
        when(settings.animated()).thenReturn(animated);
        when(settings.maxEntities()).thenReturn(budget);
        when(settings.realisticDrops()).thenReturn(true);
        var apple = mock(ItemStack.class);
        var sapling = mock(ItemStack.class);
        var trunk = new TimberAnimation.Piece(stump, mock(BlockData.class), List.of(), true);
        // An eastward fall keeps this branch on the other side of the z = 0 chunk border.
        var branch = new TimberAnimation.Piece(stump.clone().add(0, 4, -1), mock(Leaves.class),
                List.of(apple, sapling), false);
        when(world.dropItemNaturally(any(Location.class), eq(apple))).thenAnswer(call -> {
            when(world.isChunkLoaded(0, -1)).thenReturn(false);
            return null;
        });

        animation.play(List.of(trunk, branch), stump, new Vector(1, 0, 0), null, settings, 0, done);
        advance(20);

        verify(world).dropItemNaturally(argThat(loc -> loc.getBlockZ() == -1), eq(apple));
        verify(world).dropItemNaturally(new Location(world, 0.5, 64, 0.5), sapling);
        verify(world, times(2)).dropItemNaturally(any(), any());
        verify(done).run();
    }

    @Test
    void unavailableBranchAndStumpDoNotForceAChunkLoad() {
        when(settings.animated()).thenReturn(false);
        when(settings.realisticDrops()).thenReturn(true);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(false);
        var branch = new TimberAnimation.Piece(stump.clone().add(0, 4, -1), mock(Leaves.class),
                List.of(mock(ItemStack.class)), false);
        animation.play(List.of(branch), stump, null, null, settings, 0, done);

        verify(world, never()).getChunkAt(anyInt(), anyInt());
        verify(world, never()).dropItemNaturally(any(), any());
        verify(done).run();
    }

    @Test
    void failedInventoryStackIsNotRetriedOrDroppedAgain() {
        var player = mock(Player.class);
        var inventory = mock(PlayerInventory.class);
        when(settings.addItemsToInventory()).thenReturn(true);
        when(player.isOnline()).thenReturn(true);
        when(player.getInventory()).thenReturn(inventory);
        var failed = mock(ItemStack.class);
        var remaining = mock(ItemStack.class);
        when(inventory.addItem(failed)).thenThrow(new IllegalStateException("partial delivery"));
        var piece = new TimberAnimation.Piece(stump, mock(BlockData.class), List.of(failed, remaining), true);
        animation.play(List.of(piece), stump, new Vector(1, 0, 0), player, settings, 0, done);
        advance(20);
        verify(inventory).addItem(failed);
        verify(inventory).addItem(remaining);
        verify(world, never()).dropItemNaturally(any(Location.class), any(ItemStack.class));
        verify(done).run();
    }

    @Test
    void particleFailuresLeaveLootAndCompletionIntact() {
        var item = mock(ItemStack.class);
        when(settings.particles()).thenReturn(true);
        doThrow(new IllegalArgumentException("particle")).when(world).spawnParticle(eq(Particle.BLOCK),
                any(Location.class), anyInt(), anyDouble(), anyDouble(), anyDouble(), any(BlockData.class));
        play(done, item);
        advance(20);
        verify(world).dropItemNaturally(any(Location.class), eq(item));
        verify(first).remove();
        verify(done).run();
    }

    @Test
    void cleanupDoesNotLoadEntitiesOrReadUnrelatedMobData() {
        var chunk = mock(Chunk.class);
        animation.clean(chunk);
        verify(chunk, never()).getEntities();
        var mob = mock(Entity.class);
        when(chunk.isEntitiesLoaded()).thenReturn(true);
        when(chunk.getEntities()).thenReturn(new Entity[]{mob});
        animation.clean(chunk);
        verifyNoInteractions(mob);
    }

    @Test
    void loadedEntityCleanupPreservesLiveCarriersAndSurvivesRemovalFailure() {
        play(done, mock(ItemStack.class));
        var live = mock(ArmorStand.class);
        var stale = mock(ArmorStand.class);
        when(live.getUniqueId()).thenReturn(UUID.randomUUID());
        when(stale.getUniqueId()).thenReturn(UUID.randomUUID());
        when(plugin.bedrockTrees().owns(live.getUniqueId())).thenReturn(true);
        var tags = mock(PersistentDataContainer.class);
        when(tags.has(any(), eq(PersistentDataType.BYTE))).thenReturn(true);
        for (Entity entity : List.of(first, second, live, stale)) {
            when(entity.getPersistentDataContainer()).thenReturn(tags);
        }
        doThrow(new IllegalStateException("removed")).when(second).remove();
        animation.clean(List.of(first, second, live, stale));
        verify(first, never()).remove();
        verify(live, never()).remove();
        verify(second).remove();
        verify(stale).remove();
    }

    @Test
    void failedDamageDoesNotShieldOtherPlayersOrForceSounds() {
        var leaving = mock(Player.class);
        var nearby = mock(Player.class);
        when(settings.damagePlayers()).thenReturn(true);
        when(settings.damageAmount()).thenReturn(3.0);
        when(settings.sounds()).thenReturn(false);
        when(world.getPlayers()).thenReturn(List.of(leaving, nearby));
        for (Player player : List.of(leaving, nearby)) {
            when(player.isValid()).thenReturn(true);
            when(player.getWorld()).thenReturn(world);
            when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
            when(player.getBoundingBox()).thenReturn(new BoundingBox(0, 64, 0, 0.6, 65.8, 0.6));
        }
        doThrow(new IllegalStateException("disconnected")).when(leaving).damage(3.0);
        when(nearby.getVelocity()).thenReturn(new Vector());
        play(done, mock(ItemStack.class));
        advance(20);
        verify(leaving).damage(3.0);
        verify(nearby).damage(3.0);
        verify(nearby).setVelocity(any());
        verify(nearby, never()).getLocation();
        verify(done).run();
    }

    @Test
    void interruptedImpactIsNotRetriedOnTheNextTick() {
        when(settings.particles()).thenReturn(true);
        doThrow(new IllegalStateException("impact")).when(world).spawnParticle(eq(Particle.POOF),
                any(Location.class), eq(24), eq(0.8), eq(0.3), eq(0.8), eq(0.08));
        play(done, mock(ItemStack.class));
        advance(20);
        verify(world).spawnParticle(eq(Particle.POOF), any(Location.class),
                eq(24), eq(0.8), eq(0.3), eq(0.8), eq(0.08));
        verify(settings, never()).damagePlayers();
        verify(first).remove();
        verify(done).run();
    }

    @Test
    void closeDuringDisplaySpawnSettlesNewAndRemainingPiecesExactlyOnce() {
        var one = mock(ItemStack.class);
        var two = mock(ItemStack.class);
        when(world.spawn(any(Location.class), eq(BlockDisplay.class),
                ArgumentMatchers.<Consumer<BlockDisplay>>any())).thenAnswer(call -> {
            animation.close();
            return first;
        });
        play(done, one, two);
        verify(first).remove();
        verify(world).dropItemNaturally(any(), eq(one));
        verify(world).dropItemNaturally(any(), eq(two));
        verify(done).run();
        verify(world).spawn(any(Location.class), eq(BlockDisplay.class), ArgumentMatchers.<Consumer<BlockDisplay>>any());
    }

    private void playAcrossBorder(ItemStack rearDrop, ItemStack frontDrop) {
        var origin = new Location(world, -1, 64, 0);
        var trunk = new TimberAnimation.Piece(origin, mock(BlockData.class), List.of(rearDrop), true);
        var front = new TimberAnimation.Piece(stump, mock(BlockData.class), List.of(frontDrop), true);
        animation.play(List.of(trunk, front), origin, new Vector(1, 0, 0), null, settings, 0, done);
    }

    private void unloadDuringFirstSpawn(int chunkX, boolean unavailableAfterEvent) {
        var chunk = mock(Chunk.class);
        when(chunk.getWorld()).thenReturn(world);
        when(chunk.getX()).thenReturn(chunkX);
        when(world.spawn(any(Location.class), eq(BlockDisplay.class),
                ArgumentMatchers.<Consumer<BlockDisplay>>any())).thenAnswer(call -> {
            // The chunk may still report loaded inside its unload event.
            animation.unload(chunk);
            if (unavailableAfterEvent) when(world.isChunkLoaded(chunkX, 0)).thenReturn(false);
            return first;
        }).thenReturn(second);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0})
    void unloadingTheStumpOrHingeDuringSpawnSettlesTheWholeFall(int chunkX) {
        var one = mock(ItemStack.class);
        var two = mock(ItemStack.class);
        unloadDuringFirstSpawn(chunkX, false);
        playAcrossBorder(one, two);

        verify(world).spawn(any(Location.class), eq(BlockDisplay.class), ArgumentMatchers.<Consumer<BlockDisplay>>any());
        verify(first).remove();
        assertEquals(0, animation.totalActiveBlocks());
        advance(20);
        verify(world).dropItemNaturally(any(), eq(one));
        verify(world).dropItemNaturally(any(), eq(two));
        verify(done).run();
        verify(settings, never()).damagePlayers();
        verify(settings, never()).domino();
    }

    @Test
    void anUnavailableHingeBeforeSpawnUsesTheLoadedStump() {
        var loot = mock(ItemStack.class);
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        when(settings.realisticDrops()).thenReturn(true);

        playAcrossBorder(mock(ItemStack.class), loot);

        verify(world, never()).spawn(any(Location.class), eq(BlockDisplay.class), ArgumentMatchers.<Consumer<BlockDisplay>>any());
        verify(world).dropItemNaturally(new Location(world, -0.5, 64, 0.5), loot);
        verify(done).run();
        assertEquals(0, animation.totalActiveBlocks());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aWideTreeCanStillDeliverAtTheHingeIfItsStumpUnloadsDuringSpawn(boolean realistic) {
        var one = mock(ItemStack.class);
        var two = mock(ItemStack.class);
        when(settings.realisticDrops()).thenReturn(realistic);
        unloadDuringFirstSpawn(-1, true);
        playAcrossBorder(one, two);

        verify(world).dropItemNaturally(new Location(world, 0.5, 64, 0.5), one);
        verify(world).dropItemNaturally(argThat(loc -> loc.getBlockX() == 0), eq(two));
        verify(world, times(2)).dropItemNaturally(any(), any());
        verify(first).remove();
        verify(done).run();
        assertEquals(0, animation.totalActiveBlocks());
    }

    @Test
    void anUnrelatedUnloadLeavesTheNewFallRunning() {
        unloadDuringFirstSpawn(1, true);
        playAcrossBorder(mock(ItemStack.class), mock(ItemStack.class));
        assertEquals(2, animation.totalActiveBlocks());
        verifyNoInteractions(done);
        advance(20);
        verify(first).remove();
        verify(second).remove();
        verify(done).run();
        assertEquals(0, animation.totalActiveBlocks());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0})
    void unloadingEitherSideAlsoSettlesAnActiveFallAtTheRemainingBase(int chunkX) {
        var chunk = mock(Chunk.class);
        when(chunk.getWorld()).thenReturn(world);
        when(chunk.getX()).thenReturn(chunkX);
        playAcrossBorder(mock(ItemStack.class), mock(ItemStack.class));
        advance(2);
        assertEquals(2, animation.totalActiveBlocks());
        when(world.isChunkLoaded(chunkX, 0)).thenReturn(false);

        animation.unload(chunk);

        assertEquals(0, animation.totalActiveBlocks());
        advance(20);
        var remaining = new Location(world, chunkX == 0 ? -0.5 : 0.5, 64, 0.5);
        verify(world, times(2)).dropItemNaturally(eq(remaining), any());
        verify(first).remove();
        verify(second).remove();
        verify(done).run();
        verify(settings, never()).damagePlayers();
        verify(settings, never()).domino();
    }

    @Test
    void failedInitialChunkCheckDeliversLootAndFreesTheDisplayBudget() {
        var item = mock(ItemStack.class);
        when(world.isChunkLoaded(0, 0)).thenThrow(new IllegalStateException("chunk")).thenReturn(true);
        play(done, item);
        verify(world).dropItemNaturally(any(), eq(item));
        verify(done).run();
        assertEquals(0, animation.totalActiveBlocks());

        play(null, mock(ItemStack.class), mock(ItemStack.class));
        assertEquals(2, animation.totalActiveBlocks());
    }

    @Test
    void aSecondFallFromASpawnListenerCannotSpendTheSameDisplayBudget() {
        var nested = mock(Runnable.class);
        var loot = mock(ItemStack.class);
        when(settings.maxEntities()).thenReturn(1);
        when(world.spawn(any(Location.class), eq(BlockDisplay.class),
                ArgumentMatchers.<Consumer<BlockDisplay>>any())).thenAnswer(call -> {
            play(nested, loot);
            return first;
        }).thenReturn(second);

        play(done, mock(ItemStack.class));

        verify(nested).run();
        verify(world).dropItemNaturally(any(), eq(loot));
        verify(world).spawn(any(Location.class), eq(BlockDisplay.class), ArgumentMatchers.<Consumer<BlockDisplay>>any());
        assertEquals(1, animation.totalActiveBlocks());
        advance(20);
        verify(done).run();
        assertEquals(0, animation.totalActiveBlocks());
    }

    @Test
    void closeDuringTheImpactFramePreventsDamageAndDominoes() {
        play(done, mock(ItemStack.class));
        advance(9);
        doAnswer(call -> {
            animation.close();
            return null;
        }).when(first).setTransformation(any(Transformation.class));
        advance(1);
        verify(first).remove();
        verify(done).run();
        verify(settings, never()).damagePlayers();
        verify(settings, never()).domino();
    }

    @Test
    void completionCannotQueueAnotherAnimationOnAStoppedTicker() {
        var loot = mock(ItemStack.class);
        play(() -> play(done, loot), mock(ItemStack.class));
        animation.close();
        verify(world).dropItemNaturally(any(), eq(loot));
        verify(done).run();
        verify(world).spawn(any(Location.class), eq(BlockDisplay.class), ArgumentMatchers.<Consumer<BlockDisplay>>any());
    }

    @Test
    void failedCanopyLookupKeepsSpawnedDisplaysUnderManagement() {
        when(plugin.canopyContactEnabled()).thenReturn(true);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenThrow(new IllegalStateException("terrain"));
        var loot = mock(ItemStack.class);
        var leaf = new TimberAnimation.Piece(stump.clone().add(2, 4, 0), mock(Leaves.class), List.of(loot), false);
        animation.play(List.of(leaf), stump, new Vector(1, 0, 0), null, settings, 0, done);
        advance(20);
        verify(world).getBlockAt(anyInt(), anyInt(), anyInt());
        verify(first).remove();
        verify(world).dropItemNaturally(any(), eq(loot));
        verify(done).run();
    }

    @Test
    void failedViewerLookupDoesNotStrandTheJavaAnimation() {
        when(plugin.bedrockTrees().waitingForViewer(world)).thenThrow(new IllegalStateException("session"));
        var loot = mock(ItemStack.class);
        play(done, loot);
        advance(20);
        verify(first).remove();
        verify(world).dropItemNaturally(any(), eq(loot));
        verify(done).run();
    }

    @Test
    void skipsLandingLookupsForEmptyLeavesButKeepsLogParticles() {
        when(settings.realisticDrops()).thenReturn(true);
        when(settings.particles()).thenReturn(true);
        var leaf = new TimberAnimation.Piece(stump.clone().add(0, 4, 0), mock(Leaves.class), List.of(), false);
        var log = new TimberAnimation.Piece(stump, mock(BlockData.class), List.of(), true);
        animation.play(List.of(leaf, log), stump, new Vector(1, 0, 0), null, settings, 0, done);
        animation.close();
        verify(world).getHighestBlockYAt(anyInt(), anyInt());
        verify(world).spawnParticle(eq(Particle.BLOCK), any(Location.class), eq(8),
                anyDouble(), anyDouble(), anyDouble(), eq(log.data()));
        verify(first).remove();
        verify(second).remove();
        verify(done).run();
    }

    @Test
    void failedLandingChunkCheckDuringShutdownStillCleansUp() {
        when(settings.realisticDrops()).thenReturn(true);
        var loot = mock(ItemStack.class);
        play(done, loot, mock(ItemStack.class));
        when(world.isChunkLoaded(anyInt(), anyInt())).thenThrow(new IllegalStateException("chunk")).thenReturn(true);
        animation.close();
        verify(world).dropItemNaturally(any(), eq(loot));
        verify(first).remove();
        verify(second).remove();
        verify(done).run();
    }

    @Test
    void realisticLootLandsAboveTheHighestOccupiedBlock() {
        when(settings.realisticDrops()).thenReturn(true);
        when(world.getHighestBlockYAt(anyInt(), anyInt())).thenReturn(70);
        var loot = mock(ItemStack.class);
        play(done, loot);
        advance(20);
        verify(world).dropItemNaturally(argThat(loc -> loc.getBlockY() == 71), eq(loot));
        verify(done).run();
    }

    @Test
    void unavailableTerrainFallsBackToTheStump() {
        when(settings.realisticDrops()).thenReturn(true);
        when(world.getHighestBlockYAt(anyInt(), anyInt())).thenThrow(new IllegalStateException("height"));
        var item = mock(ItemStack.class);
        play(done, item);
        advance(20);
        verify(world).dropItemNaturally(argThat(loc -> loc.getBlockX() == 0 && loc.getBlockZ() == 0), eq(item));
        verify(first).remove();
        verify(done).run();
    }
}
