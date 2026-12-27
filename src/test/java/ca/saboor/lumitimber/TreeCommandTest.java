package ca.saboor.lumitimber;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TreeCommandTest {
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final Chunk chunk = mock(Chunk.class);
    private final PersistentDataContainer markers = mock(PersistentDataContainer.class);
    private final Block cut = mock(Block.class);
    private final Block upper = mock(Block.class);
    private final Block leaf = mock(Block.class);
    private final Block snow = mock(Block.class);
    private LumiTimberPlugin plugin;

    @BeforeEach
    void setup(@TempDir Path dir) throws IOException {
        try (var materials = mockStatic(Material.class)) {
            for (String name : List.of("OAK_LOG", "OAK_LEAVES", "OAK_SAPLING")) {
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
                    detection.minimum-leaves: 1
                    animation.max-active-blocks: 3
                    """);
        }
        when(player.hasPermission("lumitimber.inspect")).thenReturn(true);
        when(player.getTargetBlockExact(6)).thenReturn(cut);
        when(chunk.getPersistentDataContainer()).thenReturn(markers);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(world.getMaxHeight()).thenReturn(320);
        var air = mock(Block.class);
        when(air.getType()).thenReturn(Material.AIR);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenReturn(air);
        block(cut, 64, Material.OAK_LOG);
        block(upper, 65, Material.OAK_LOG);
        block(leaf, 66, Material.OAK_LEAVES);
        block(snow, 67, Material.SNOW);
    }

    private void block(Block block, int y, Material type) {
        when(block.getType()).thenReturn(type);
        when(block.getY()).thenReturn(y);
        when(block.getWorld()).thenReturn(world);
        when(block.getChunk()).thenReturn(chunk);
        when(world.getBlockAt(0, y, 0)).thenReturn(block);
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
        verify(plugin.getServer().getPluginManager(), never()).callEvent(any());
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
