package ca.saboor.lumitimber;

import ca.saboor.lumitimber.TreeDetector.Pos;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FellingTest {
    private LumiTimberPlugin plugin;
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final PlayerInventory inventory = mock(PlayerInventory.class);
    private final ItemStack tool = mock(ItemStack.class);
    private final Block cut = mock(Block.class);
    private final Block upper = mock(Block.class);
    private final ItemStack first = mock(ItemStack.class);
    private final ItemStack second = mock(ItemStack.class);
    private final Map<Block, BlockData> blocks = new LinkedHashMap<>();

    @BeforeEach
    void setup(@TempDir Path dir) throws IOException {
        plugin = PluginTestSupport.enable(dir, """
                trees: {}
                effects: {sounds: false, particles: false}
                animation: {enabled: false}
                replant: {enabled: true}
                """);

        when(player.getInventory()).thenReturn(inventory);
        when(player.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(inventory.getItemInMainHand()).thenReturn(tool);
        when(inventory.getHeldItemSlot()).thenReturn(2);
        when(inventory.getItem(2)).thenReturn(tool);
        when(tool.clone()).thenReturn(tool);
        when(tool.damage(anyInt(), eq(player))).thenReturn(tool);
        when(world.getBlockAt(0, 64, 0)).thenReturn(cut);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        var chunk = mock(Chunk.class);
        when(chunk.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        for (var block : List.of(cut, upper)) {
            int y = block == cut ? 64 : 65;
            when(block.getWorld()).thenReturn(world);
            when(block.getChunk()).thenReturn(chunk);
            when(block.getY()).thenReturn(y);
            when(block.getLocation()).thenReturn(new Location(world, 0, y, 0));
            when(block.getDrops(tool, player)).thenReturn(List.of(block == cut ? first : second));
            blocks.put(block, mock(BlockData.class));
        }
    }

    private void fell(Block... suppressed) {
        var oak = new TreeDetector.Definition("oak", Set.of("OAK_LOG"), Set.of("OAK_LEAVES"), "OAK_SAPLING", 4, 4, false);
        var tree = new TreeDetector.Tree(oak, Set.of(new Pos(0, 64, 0), new Pos(0, 65, 0)), Set.of());
        try (var materials = mockStatic(Material.class)) {
            materials.when(() -> Material.matchMaterial("OAK_SAPLING")).thenReturn(Material.OAK_SAPLING);
            var harvest = new TreeProtection.Harvest(blocks, Set.of(suppressed));
            plugin.fellTree(cut, tree, harvest, new LumiTimberPlugin.ChopTool(2, tool), player, new Vector(1, 0, 0), 0);
        }
    }

    @Test
    void unrelatedMiningSkipsPlayerChecksAndUsesTheLastValidLogIndex() throws IOException {
        when(cut.getType()).thenReturn(Material.STONE);
        plugin.onChop(new BlockBreakEvent(cut, player));
        verifyNoInteractions(player);

        Path file = plugin.getDataFolder().toPath().resolve("config.yml");
        Files.writeString(file, """
                trees:
                  custom:
                    logs: [STONE]
                    leaves: [STONE]
                    sapling: STONE
                """);
        var stone = mock(Material.class);
        when(stone.name()).thenReturn("STONE");
        when(stone.isBlock()).thenReturn(true);
        try (var materials = mockStatic(Material.class)) {
            materials.when(() -> Material.matchMaterial("STONE")).thenReturn(stone);
            plugin.reloadConfig();
        }
        Files.writeString(file, "trees: {}\ncooldown-ticks: -1\n");
        assertThrows(IllegalArgumentException.class, plugin::reloadConfig);
        plugin.onChop(new BlockBreakEvent(cut, player));
        verify(player).hasPermission("lumitimber.chop");

        Files.writeString(file, "trees: {}\n");
        plugin.reloadConfig();
        plugin.onChop(new BlockBreakEvent(cut, player));
        verifyNoMoreInteractions(player);
    }

    @Test
    void suppressedBlocksStillFallWithoutDuplicatingAnotherPluginsLoot() {
        fell(cut);
        verify(cut, never()).getDrops(tool, player);
        verify(cut).setType(Material.AIR, false);
        verify(world, never()).dropItemNaturally(any(), eq(first));
        verify(world).dropItemNaturally(upper.getLocation(), second);
        verify(tool).damage(2, player);
    }

    @Test
    void toolAndReplantFailuresCannotDiscardHarvestedLoot() {
        when(tool.damage(2, player)).thenThrow(new IllegalStateException("damage listener"));
        when(world.getBlockAt(0, 64, 0)).thenThrow(new IllegalStateException("replant"));
        fell();
        verify(upper).setType(Material.AIR, false);
        verify(world).getBlockAt(0, 64, 0);
        verify(world).dropItemNaturally(cut.getLocation(), first);
        verify(world).dropItemNaturally(upper.getLocation(), second);
    }

    @Test
    void failedCooldownWriteCannotSkipToolDamageOrDiscardLoot() {
        var data = player.getPersistentDataContainer();
        doThrow(new IllegalStateException("player data")).when(data).set(any(), eq(PersistentDataType.LONG), anyLong());
        fell();
        verify(data).set(any(), eq(PersistentDataType.LONG), anyLong());
        verify(tool).damage(2, player);
        verify(world).dropItemNaturally(cut.getLocation(), first);
        verify(world).dropItemNaturally(upper.getLocation(), second);
    }

    @Test
    void aBrokenChopSoundCannotAbortTheHarvest() throws IOException {
        Files.writeString(plugin.getDataFolder().toPath().resolve("config.yml"), """
                trees: {}
                effects: {sounds: true, particles: false}
                animation: {enabled: false}
                """);
        plugin.reloadConfig();
        when(cut.getBlockData()).thenReturn(blocks.get(cut));
        when(blocks.get(cut).getSoundGroup()).thenThrow(new IllegalStateException("sound"));

        fell();

        verify(tool).damage(2, player);
        verify(world).dropItemNaturally(cut.getLocation(), first);
        verify(world).dropItemNaturally(upper.getLocation(), second);
    }

    @Test
    void protectionListenersCanInvalidateTheCapturedToolOrSlot() {
        var held = new LumiTimberPlugin.ChopTool(2, tool);
        assertTrue(held.stillHeld(inventory));
        when(inventory.getHeldItemSlot()).thenReturn(4);
        assertFalse(held.stillHeld(inventory));
        when(inventory.getHeldItemSlot()).thenReturn(2);
        when(inventory.getItemInMainHand()).thenReturn(mock(ItemStack.class));
        assertFalse(held.stillHeld(inventory));
    }

    @Test
    void changingSlotsDuringDamageDoesNotOverwriteTheNewHand() {
        var damaged = mock(ItemStack.class);
        when(tool.damage(2, player)).thenAnswer(call -> {
            when(inventory.getHeldItemSlot()).thenReturn(5);
            return damaged;
        });
        fell();
        verify(inventory).setItem(2, damaged);
        verify(inventory, never()).setItemInMainHand(any());
    }

    @Test
    void aReplacementInTheOriginalSlotSurvivesDamageCallbacks() {
        var replacement = mock(ItemStack.class);
        when(tool.damage(2, player)).thenAnswer(call -> {
            when(inventory.getItem(2)).thenReturn(replacement);
            return tool;
        });
        fell();
        verify(inventory, never()).setItem(anyInt(), any());
        verify(inventory, never()).setItemInMainHand(any());
        verify(world).dropItemNaturally(cut.getLocation(), first);
    }

    @Test
    void failedFirstRemovalDoesNotGrantLootOrChargeTheTool() {
        doThrow(new IllegalStateException("block update")).when(cut).setType(Material.AIR, false);
        fell();
        verify(tool, never()).damage(anyInt(), any());
        verify(world, never()).dropItemNaturally(any(), any());
        verify(upper, never()).setType(any(), anyBoolean());
    }

    @Test
    void partialRemovalOnlyDropsAndChargesForRemovedBlocks() {
        doThrow(new IllegalStateException("block update")).when(upper).setType(Material.AIR, false);
        fell();
        verify(player.getPersistentDataContainer()).set(any(), eq(PersistentDataType.LONG), anyLong());
        verify(tool).damage(1, player);
        verify(world).dropItemNaturally(cut.getLocation(), first);
        verify(world, never()).dropItemNaturally(any(), eq(second));
        verify(world, never()).getBlockAt(0, 64, 0);
    }
}
