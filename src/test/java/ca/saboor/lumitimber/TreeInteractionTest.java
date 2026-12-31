package ca.saboor.lumitimber;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.block.data.type.MangrovePropagule;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.PluginManager;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TreeInteractionTest {
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final Chunk chunk = mock(Chunk.class);
    private final PersistentDataContainer markers = mock(PersistentDataContainer.class);
    private final Block cut = mock(Block.class);
    private final Block upper = mock(Block.class);
    private final Block leaf = mock(Block.class);
    private final Block snow = mock(Block.class);
    private LumiTimberPlugin plugin;
    private PluginManager events;

    @BeforeEach
    void setup(@TempDir Path dir) throws IOException {
        try (var materials = mockStatic(Material.class)) {
            for (String name : List.of("OAK_LOG", "OAK_LEAVES", "OAK_SAPLING", "MANGROVE_LOG",
                    "MANGROVE_LEAVES", "MANGROVE_ROOTS", "MANGROVE_PROPAGULE")) {
                var type = mock(Material.class);
                when(type.name()).thenReturn(name);
                when(type.isBlock()).thenReturn(true);
                materials.when(() -> Material.matchMaterial(name)).thenReturn(type);
            }
            plugin = PluginTestSupport.enable(dir, """
                    trees:
                      oak:
                        logs: [OAK_LOG]
                        leaves: [OAK_LEAVES]
                        sapling: OAK_SAPLING
                      mangrove:
                        logs: [MANGROVE_LOG]
                        leaves: [MANGROVE_LEAVES, MANGROVE_ROOTS, MANGROVE_PROPAGULE]
                        sapling: MANGROVE_PROPAGULE
                        diagonal-leaves: true
                    detection: {minimum-leaves: 1}
                    animation: {max-active-blocks: 3}
                    effects: {sounds: false, particles: false}
                    replant: {enabled: false}
                    require-axe: false
                    """);
        }
        events = plugin.getServer().getPluginManager();
        when(player.hasPermission("lumitimber.inspect")).thenReturn(true);
        when(player.getTargetBlockExact(6)).thenReturn(cut);
        when(chunk.getPersistentDataContainer()).thenReturn(markers);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.getName()).thenReturn("forest");
        var air = mock(Block.class);
        when(air.getType()).thenReturn(Material.AIR);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenReturn(air);
        block(cut, 0, 64, Material.OAK_LOG);
        block(upper, 0, 65, Material.OAK_LOG);
        block(leaf, 0, 66, Material.OAK_LEAVES);
        block(snow, 0, 67, Material.SNOW);
    }

    private void block(Block block, int x, int y, Material type) {
        block(block, x, y, type, mock(BlockData.class));
    }

    private void block(Block block, int x, int y, Material type, BlockData data) {
        when(block.getType()).thenReturn(type);
        when(block.getX()).thenReturn(x);
        when(block.getY()).thenReturn(y);
        when(block.getWorld()).thenReturn(world);
        when(block.getChunk()).thenReturn(chunk);
        when(world.getBlockAt(x, y, 0)).thenReturn(block);
        when(block.getBlockData()).thenReturn(data);
        when(data.clone()).thenReturn(data);
        when(data.matches(data)).thenReturn(true);
        when(block.getLocation()).thenReturn(new Location(world, x, y, 0));
    }

    private void prepareChop() {
        doReturn(true).when(plugin).isEnabled();
        when(player.getWorld()).thenReturn(world);
        when(player.isOnline()).thenReturn(true);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.hasPermission("lumitimber.chop")).thenReturn(true);
        when(player.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(player.getLocation()).thenReturn(new Location(world, 2, 64, 0));
    }

    @Test
    void dominoRequiresAnActiveChopperInTheSameWorld() {
        prepareChop();
        var direction = new Vector(1, 0, 0);
        when(player.isOnline()).thenReturn(false);
        plugin.tryDominoFell(upper, direction, player, 0);
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(mock(World.class));
        plugin.tryDominoFell(upper, direction, player, 0);
        plugin.tryDominoFell(upper, direction, null, 0);
        verify(events, never()).callEvent(any());
        verify(cut, never()).setType(any(), anyBoolean());
    }

    @Test
    void dominoRechecksThePlayerAfterProtectionListenersRun() {
        prepareChop();
        doAnswer(call -> {
            when(player.getGameMode()).thenReturn(GameMode.SPECTATOR);
            return null;
        }).when(events).callEvent(any());
        plugin.tryDominoFell(upper, new Vector(1, 0, 0), player, 0);
        verify(events, atLeastOnce()).callEvent(any());
        verify(cut, never()).setType(any(), anyBoolean());
    }

    @Test
    void shutdownFromAProtectionListenerCancelsTheHarvest() {
        prepareChop();
        doAnswer(call -> {
            doReturn(false).when(plugin).isEnabled();
            return null;
        }).when(events).callEvent(any());
        plugin.tryDominoFell(upper, new Vector(1, 0, 0), player, 0);
        verify(events, atLeastOnce()).callEvent(any());
        verify(cut, never()).setType(any(), anyBoolean());
    }

    @Test
    void authorizedDominoStillChecksAndRemovesTheWholeTree() {
        prepareChop();
        plugin.tryDominoFell(upper, new Vector(1, 0, 0), player, 0);
        verify(events, times(4)).callEvent(any(BlockBreakEvent.class));
        for (Block block : List.of(cut, upper, leaf, snow)) verify(block).setType(Material.AIR, false);
        verify(player.getPersistentDataContainer(), never()).set(any(), eq(PersistentDataType.LONG), anyLong());
    }

    private ItemStack prepareTool() {
        prepareChop();
        var inventory = mock(PlayerInventory.class);
        var tool = mock(ItemStack.class);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getItemInMainHand()).thenReturn(tool);
        when(inventory.getItem(0)).thenReturn(tool);
        when(tool.clone()).thenReturn(tool);
        when(tool.damage(anyInt(), eq(player))).thenReturn(tool);
        return tool;
    }

    private void mangrove() {
        when(cut.getType()).thenReturn(Material.MANGROVE_LOG);
        when(upper.getType()).thenReturn(Material.MANGROVE_LOG);
        block(leaf, 0, 66, Material.MANGROVE_LEAVES, mock(Leaves.class));
    }

    @Test
    void removingWaterloggedRootsLeavesWaterAndStillDeliversTheRootDrop() {
        mangrove();
        var root = mock(Block.class);
        var submerged = mock(Waterlogged.class);
        when(submerged.isWaterlogged()).thenReturn(true);
        block(root, 1, 64, Material.MANGROVE_ROOTS, submerged);
        var tool = prepareTool();
        var drop = mock(ItemStack.class);
        when(root.getDrops(tool, player)).thenReturn(List.of(drop));

        plugin.onChop(new BlockBreakEvent(cut, player));

        verify(root).setType(Material.WATER, false);
        verify(leaf).setType(Material.AIR, false);
        verify(world).dropItemNaturally(root.getLocation(), drop);
        verify(tool).damage(2, player);
    }

    @Test
    void inspectionAndDominoesTakeHangingPropagulesButLeaveRootedSaplingsAlone() {
        mangrove();
        block(mock(Block.class), 1, 66, Material.MANGROVE_LEAVES);
        var hanging = mock(Block.class);
        var pod = mock(MangrovePropagule.class);
        when(pod.isHanging()).thenReturn(true);
        block(hanging, 1, 65, Material.MANGROVE_PROPAGULE, pod);
        var rooted = mock(Block.class);
        block(rooted, 1, 64, Material.MANGROVE_PROPAGULE, mock(MangrovePropagule.class));

        String result = inspect();
        prepareChop();
        plugin.tryDominoFell(upper, new Vector(1, 0, 0), player, 0);

        verify(hanging).setType(Material.AIR, false);
        verify(rooted, never()).setType(any(), anyBoolean());
        verify(rooted, never()).getDrops();
        verify(events, times(6)).callEvent(any(BlockBreakEvent.class));
        assertTrue(result.contains("Logs 2 | Canopy 3 | Attachments 1 | Total blocks 6"), result);
    }

    @Test
    void inspectionProtectionAndToolCostExcludeTheNeighborAcrossABranch() {
        var branch = mock(Block.class);
        block(branch, 1, 65, Material.OAK_LOG);
        var neighbor = new Block[6];
        for (int i = 0; i < neighbor.length; i++) {
            neighbor[i] = mock(Block.class);
            block(neighbor[i], 2, 63 + i, i == neighbor.length - 1 ? Material.OAK_LEAVES : Material.OAK_LOG);
        }

        String result = inspect();
        assertTrue(result.contains("Logs 3 | Canopy 1 | Attachments 1 | Total blocks 5"), result);
        assertTrue(result.contains("Base tool cost 3"), result);
        verify(events, never()).callEvent(any());

        var tool = prepareTool();
        plugin.onChop(new BlockBreakEvent(cut, player));
        var checks = ArgumentCaptor.forClass(BlockBreakEvent.class);
        verify(events, times(4)).callEvent(checks.capture());
        assertTrue(checks.getAllValues().stream().map(BlockBreakEvent::getBlock).toList()
                .containsAll(List.of(upper, branch, leaf, snow)));
        verify(tool).damage(3, player);
        for (var block : List.of(cut, upper, branch, leaf, snow)) verify(block).setType(Material.AIR, false);
        for (var block : neighbor) {
            verify(block, never()).setType(any(), anyBoolean());
            verify(block, never()).getDrops(tool, player);
        }
    }

    @Test
    void directCutChecksTheOtherBlocksAndChargesForBothLogs() {
        var tool = prepareTool();
        var event = new BlockBreakEvent(cut, player);
        plugin.onChop(event);
        assertTrue(event.isCancelled());
        verify(events, times(3)).callEvent(any(BlockBreakEvent.class));
        for (Block block : List.of(cut, upper, leaf, snow)) verify(block).setType(Material.AIR, false);
        var data = player.getPersistentDataContainer();
        var costs = inOrder(data, tool);
        costs.verify(data).set(any(), eq(PersistentDataType.LONG), anyLong());
        costs.verify(tool).damage(2, player);
    }

    @Test
    void aFailedFirstEditDoesNotStartThePlayersCooldown() {
        var tool = prepareTool();
        for (Block log : List.of(cut, upper)) {
            doThrow(new IllegalStateException("block update")).when(log).setType(Material.AIR, false);
        }
        var event = new BlockBreakEvent(cut, player);

        plugin.onChop(event);

        assertTrue(event.isCancelled());
        verify(events, times(3)).callEvent(any(BlockBreakEvent.class));
        verify(player.getPersistentDataContainer(), never()).set(any(), eq(PersistentDataType.LONG), anyLong());
        verify(tool, never()).damage(anyInt(), any());
        verify(world, never()).dropItemNaturally(any(), any());
    }

    @Test
    void failedLootLookupAbortsBeforeRemovingBlocksOrChargingThePlayer() {
        var tool = prepareTool();
        when(leaf.getDrops(tool, player)).thenThrow(new IllegalStateException("loot table"));
        var event = new BlockBreakEvent(cut, player);

        plugin.onChop(event);

        assertTrue(event.isCancelled());
        for (Block block : List.of(cut, upper, leaf, snow)) verify(block, never()).setType(any(), anyBoolean());
        verify(player.getPersistentDataContainer(), never()).set(any(), eq(PersistentDataType.LONG), anyLong());
        verify(tool, never()).damage(anyInt(), any());
        verify(world, never()).dropItemNaturally(any(), any());
    }

    @Test
    void aListenerRevokingChopPermissionPreventsTheHarvestAndCooldown() {
        var tool = prepareTool();
        doAnswer(call -> {
            when(player.hasPermission("lumitimber.chop")).thenReturn(false);
            return null;
        }).when(events).callEvent(any());
        var event = new BlockBreakEvent(cut, player);
        plugin.onChop(event);
        assertTrue(event.isCancelled());
        verify(cut, never()).setType(any(), anyBoolean());
        verify(tool, never()).damage(anyInt(), any());
        verify(player.getPersistentDataContainer(), never()).set(any(), eq(PersistentDataType.LONG), anyLong());
    }

    private String inspect() {
        assertTrue(plugin.onCommand(player, null, "timber", new String[]{"inspect"}));
        var messages = ArgumentCaptor.forClass(Component.class);
        verify(player, atLeastOnce()).sendMessage(messages.capture());
        return String.join("\n", messages.getAllValues().stream().map(c -> ((TextComponent) c).content()).toList());
    }

    @Test
    void countsAttachmentsAndChecksTheBudgetWithoutTriggeringABreak() {
        String result = inspect();
        assertTrue(result.contains("oak | Logs 2 | Canopy 1 | Attachments 1 | Total blocks 4"), result);
        assertTrue(result.contains("Base tool cost 2 | Too few free display slots (3 free)"), result);
        verify(events, never()).callEvent(any());
        verify(player, never()).getInventory();
        verify(player, never()).getPersistentDataContainer();
        verify(world, never()).getBlockAt(eq(-1), anyInt(), anyInt());
        for (Block block : List.of(cut, upper, leaf, snow)) verify(block, never()).setType(any(), anyBoolean());
    }

    @Test
    void reportsWhenTheWholeTreeFits() {
        when(snow.getType()).thenReturn(Material.AIR);
        assertTrue(inspect().contains("Animation fits (3 free)"));
    }

    @Test
    void reportsPlacedLogsWithoutSearchingTheCanopy() {
        when(markers.get(any(), eq(PersistentDataType.INTEGER_ARRAY))).thenReturn(new int[]{64 << 8});
        assertTrue(inspect().contains("player-placed"));
        verify(leaf, never()).getType();
    }

    @Test
    void explainsTheConfiguredLimitsForABareTrunk() {
        when(leaf.getType()).thenReturn(Material.AIR);
        assertTrue(inspect().contains("No matching tree"));
    }
}
