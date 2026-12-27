package ca.saboor.lumitimber;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerCommandTest {
    private final Player player = mock(Player.class);
    private final PersistentDataContainer data = mock(PersistentDataContainer.class);
    private final World world = mock(World.class);
    private LumiTimberPlugin plugin;
    private NamespacedKey disabled;
    private NamespacedKey lastChop;

    @BeforeEach
    void setup(@TempDir Path dir) throws IOException {
        plugin = PluginTestSupport.enable(dir, """
                trees: {}
                disabled-worlds: [lobby]
                topple-mode: SNEAKING
                cooldown-ticks: 1200
                """);
        disabled = new NamespacedKey(plugin, "disabled");
        lastChop = new NamespacedKey(plugin, "last_chop");
        when(world.getName()).thenReturn("forest");
        when(player.getWorld()).thenReturn(world);
        when(player.hasPermission("lumitimber.chop")).thenReturn(true);
        when(player.getPersistentDataContainer()).thenReturn(data);
    }

    private String run(CommandSender sender, String... args) {
        clearInvocations(sender);
        assertTrue(plugin.onCommand(sender, null, "timber", args));
        var messages = ArgumentCaptor.forClass(Component.class);
        verify(sender, atLeastOnce()).sendMessage(messages.capture());
        return String.join("\n", messages.getAllValues().stream().map(c -> ((TextComponent) c).content()).toList());
    }

    @Test
    void statusReportsToggleWorldRequirementsAndCooldownWithoutChangingThem() {
        when(world.getName()).thenReturn("lobby");
        when(data.has(disabled)).thenReturn(true);
        when(data.get(lastChop, PersistentDataType.LONG)).thenReturn(System.currentTimeMillis());
        String status = run(player, "STATUS");
        assertTrue(status.contains("Tree felling off"));
        assertTrue(status.contains("lobby disabled"));
        assertTrue(status.contains("s left"));
        assertTrue(status.contains("Survival only | Axe required | Sneak to fell"));
        verify(data).has(disabled);
        verify(data).get(lastChop, PersistentDataType.LONG);
        verifyNoMoreInteractions(data);
    }

    @Test
    void bypassAndClockRollbackDoNotReportAnActiveCooldown() {
        when(data.get(lastChop, PersistentDataType.LONG)).thenReturn(Long.MAX_VALUE);
        assertTrue(run(player, "status").contains("Cooldown ready"));
        when(data.get(lastChop, PersistentDataType.LONG)).thenReturn(System.currentTimeMillis());
        when(player.hasPermission("lumitimber.bypass.cooldown")).thenReturn(true);
        assertTrue(run(player, "status").contains("Tree felling on | forest enabled | Cooldown ready"));
    }

    @Test
    void permissionsAndPlayerOnlyCompletionMatchExecution() {
        assertEquals(List.of("status"), plugin.onTabComplete(player, null, "timber", new String[]{"st"}));
        when(player.hasPermission("lumitimber.chop")).thenReturn(false);
        assertTrue(plugin.onTabComplete(player, null, "timber", new String[]{"st"}).isEmpty());
        assertTrue(run(player, "status").contains("permission"));
        assertTrue(run(mock(CommandSender.class), "status").contains("as a player"));
        verifyNoInteractions(data);
    }

    @Test
    void previewCompletionIsFilteredByPermissionCommandAndPrefix() {
        var args = new String[]{"bedrocktest", "tree", "da"};
        assertTrue(plugin.onTabComplete(player, null, "timber", args).isEmpty());
        when(player.hasPermission("lumitimber.bedrocktest")).thenReturn(true);
        assertEquals(List.of("tree"), plugin.onTabComplete(player, null, "timber", new String[]{"bedrocktest", "T"}));
        assertEquals(List.of("dark_oak"), plugin.onTabComplete(player, null, "timber", args));
        args[1] = "unknown";
        assertTrue(plugin.onTabComplete(player, null, "timber", args).isEmpty());
    }

    @Test
    void biomeSuggestionsAndOverrideOnlyApplyToBiomeColoredSpecies() {
        String[] args = {"bedrocktest", "tree", "OAK", "Minecraft:Sw"};
        assertTrue(plugin.onTabComplete(player, null, "timber", args).isEmpty());
        when(player.hasPermission("lumitimber.bedrocktest")).thenReturn(true);
        assertEquals(List.of("minecraft:swamp"), plugin.onTabComplete(player, null, "timber", args));
        assertTrue(run(player, args).contains("Unknown biome"));
        args[2] = "cherry";
        assertTrue(plugin.onTabComplete(player, null, "timber", args).isEmpty());
        args[3] = "swamp";
        assertTrue(run(player, args).contains("fixed color"));
        verify(player, never()).getLocation();
    }

    @Test
    void reloadCheckUsesTheOnDiskFileWithoutPublishingIt() throws IOException {
        var console = mock(CommandSender.class);
        String[] args = {"reload", "CH"};
        assertTrue(plugin.onTabComplete(console, null, "timber", args).isEmpty());
        assertTrue(run(console, "reload", "check").contains("permission"));
        when(console.hasPermission("lumitimber.reload")).thenReturn(true);
        assertEquals(List.of("check"), plugin.onTabComplete(console, null, "timber", args));
        var before = plugin.getConfig();
        var file = plugin.getDataFolder().toPath().resolve("config.yml");
        Files.writeString(file, "trees: {unsupported: {logs: [], leaves: []}}\ndisabled-worlds: [forest, spawn]\n");
        String result = run(console, "reload", "CHECK");
        assertTrue(result.contains("Usable tree definitions 0/1 | Disabled worlds 2. No changes applied."));
        assertTrue(run(console, "reload", "chek").contains("reload [check]"));
        assertSame(before, plugin.getConfig());
        assertTrue(run(player, "status").contains("forest enabled"));

        Files.writeString(file, "trees: {}\ndanger: {domino: 'false'}\n");
        assertTrue(run(console, "reload", "check").contains("danger.domino"));
        assertSame(before, plugin.getConfig());
        Files.writeString(file, "trees: {}\ndisabled-worlds: [forest]\n");
        assertTrue(run(console, "reload").contains("reloaded"));
        assertTrue(run(player, "status").contains("forest disabled"));
    }

    @Test
    void inspectionNeedsItsOwnPermissionAndAPlayer() {
        assertTrue(plugin.onTabComplete(player, null, "timber", new String[]{"ins"}).isEmpty());
        assertTrue(run(player, "inspect").contains("permission"));
        verify(player, never()).getTargetBlockExact(anyInt());
        var console = mock(CommandSender.class);
        when(console.hasPermission("lumitimber.inspect")).thenReturn(true);
        assertTrue(run(console, "inspect").contains("as a player"));
        when(player.hasPermission("lumitimber.inspect")).thenReturn(true);
        assertEquals(List.of("inspect"), plugin.onTabComplete(player, null, "timber", new String[]{"ins"}));
        assertTrue(run(player, "inspect").contains("configured log"));
        verifyNoInteractions(data);
    }

    @Test
    void explicitChoicesCanBeRepeatedWithoutFlippingTheSetting() {
        assertEquals(List.of("on", "off"), plugin.onTabComplete(player, null, "timber", new String[]{"O"}));
        assertTrue(run(player, "ON").contains("enabled"));
        verify(data, never()).remove(disabled);
        assertTrue(run(player, "off").contains("disabled"));
        when(data.has(disabled)).thenReturn(true);
        assertTrue(run(player, "off").contains("disabled"));
        verify(data).set(disabled, PersistentDataType.BYTE, (byte) 1);
        assertTrue(run(player, "on").contains("enabled"));
        verify(data).remove(disabled);
    }

    @Test
    void malformedOrUnauthorizedChoicesLeaveDataAlone() {
        assertTrue(run(player, "off", "somebody").contains("Use /timber"));
        assertTrue(run(player, "toggle", "on").contains("Use /timber"));
        when(player.hasPermission("lumitimber.chop")).thenReturn(false);
        assertTrue(run(player, "on").contains("permission"));
        assertTrue(plugin.onTabComplete(player, null, "timber", new String[]{"o"}).isEmpty());
        verifyNoInteractions(data);
    }

    @Test
    void noArgumentsStillToggleThePreference() {
        assertTrue(run(player).contains("disabled"));
        verify(data).set(disabled, PersistentDataType.BYTE, (byte) 1);
        when(data.has(disabled)).thenReturn(true);
        assertTrue(run(player, "toggle").contains("enabled"));
        verify(data).remove(disabled);
    }
}
