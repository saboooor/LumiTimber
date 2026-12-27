package ca.saboor.lumitimber;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConfigurationReloadTest {
    @TempDir Path directory;
    private final LumiTimberPlugin plugin = mock(LumiTimberPlugin.class, CALLS_REAL_METHODS);
    private Path config;

    @BeforeEach
    void loadInitialConfig() throws IOException {
        config = directory.resolve("config.yml");
        doReturn(directory.toFile()).when(plugin).getDataFolder();
        doAnswer(ignored -> new ByteArrayInputStream(
                "trees: {}\ncooldown-ticks: 15\ntopple-mode: ALWAYS\n".getBytes(StandardCharsets.UTF_8)))
                .when(plugin).getResource("config.yml");
        Files.writeString(config, "bedrock:\n  enabled: false\n");
        plugin.reloadConfig();
    }

    @Test
    void explicitLegacySneakRuleWinsOverBundledDefaultsOnly() throws IOException {
        Files.writeString(config, "sneak-only: true\n");
        plugin.reloadConfig();
        assertEquals(Settings.ToppleMode.SNEAKING, Settings.load(plugin.getConfig()).toppleMode());
        Files.writeString(config, "sneak-only: true\ntopple-mode: not_sneaking\n");
        plugin.reloadConfig();
        assertEquals(Settings.ToppleMode.NOT_SNEAKING, Settings.load(plugin.getConfig()).toppleMode());
    }

    @Test
    void typoCannotSilentlyEnableFellingInEveryStance() throws IOException {
        FileConfiguration initial = plugin.getConfig();
        Files.writeString(config, "topple-mode: sneeking\n");
        var error = assertThrows(IllegalArgumentException.class, plugin::reloadConfig);
        assertTrue(error.getMessage().contains("topple-mode"));
        assertSame(initial, plugin.getConfig());
        assertEquals(Settings.ToppleMode.ALWAYS, Settings.ToppleMode.fromString("unknown"));
    }

    @Test
    void brokenYamlOrMissingFileRetainsActiveConfiguration() throws IOException {
        FileConfiguration initial = plugin.getConfig();
        Files.writeString(config, "trees: [");
        assertThrows(IllegalArgumentException.class, plugin::reloadConfig);
        assertSame(initial, plugin.getConfig());
        Files.delete(config);
        assertThrows(IllegalArgumentException.class, plugin::reloadConfig);
        assertSame(initial, plugin.getConfig());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "danger: {damage-players: 'false'} | danger.damage-players",
            "danger: {domino: 0} | danger.domino",
            "bedrock: {enabled: flase} | bedrock.enabled",
            "animation: {canopy-contact: 1} | animation.canopy-contact",
            "tool: false | tool",
            "disabled-worlds: lobby | disabled-worlds",
            "disabled-worlds: [world, {name: lobby}] | disabled-worlds",
            "replant: {soil: DIRT} | replant.soil",
            "trees: {custom: {logs: STONE}} | trees.custom.logs"
    })
    void malformedFlagsAndListsNeverSilentlyEnableDefaults(String yaml, String path) throws IOException {
        var initial = plugin.getConfig();
        Files.writeString(config, yaml + "\n");
        var failure = assertThrows(IllegalArgumentException.class, plugin::reloadConfig);
        assertTrue(failure.getMessage().contains(path), failure.getMessage());
        assertSame(initial, plugin.getConfig());
    }

    @Test
    void validFlagsAndWorldListsSurviveReload() throws IOException {
        Files.writeString(config, """
                disabled-worlds: [lobby, "other world"]
                danger: {damage-players: false, domino: false}
                """);
        plugin.reloadConfig();
        var current = Settings.load(plugin.getConfig());
        assertEquals(Set.of("lobby", "other world"), current.disabledWorlds());
        assertFalse(current.damagePlayers());
        assertFalse(current.domino());
    }

    @Test
    void shippedConfigurationLoadsEveryBundledDefinition() throws IOException {
        try (var input = getClass().getResourceAsStream("/config.yml")) {
            assertNotNull(input);
            Files.copy(input, config, StandardCopyOption.REPLACE_EXISTING);
        }
        // Material.isBlock needs Paper's live registry. Verify the names against
        // the API enum and stand in for that registry in this configuration test.
        var names = new HashSet<String>();
        for (Material type : Material.values()) names.add(type.name());
        try (var materials = mockStatic(Material.class)) {
            materials.when(() -> Material.matchMaterial(anyString())).thenAnswer(call -> {
                String name = call.getArgument(0);
                assertTrue(names.contains(name), name);
                var material = mock(Material.class);
                when(material.name()).thenReturn(name);
                when(material.isBlock()).thenReturn(true);
                return material;
            });
            plugin.reloadConfig();
            var settings = Settings.load(plugin.getConfig());
            assertEquals(11, settings.trees().size());
            assertTrue(settings.disabledWorlds().isEmpty());
            assertTrue(settings.animated());
            assertEquals(20, settings.cooldownTicks());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"4294967296", "0.5", ".NaN", "twenty"})
    void invalidNumbersCannotTurnOffCooldownByCoercion(String value) throws IOException {
        FileConfiguration initial = plugin.getConfig();
        Files.writeString(config, "cooldown-ticks: " + value + "\n");
        var error = assertThrows(IllegalArgumentException.class, plugin::reloadConfig);
        assertTrue(error.getMessage().contains("cooldown-ticks"));
        assertSame(initial, plugin.getConfig());
    }

    @Test
    void numericSettingsUseDefaultsAndIdentifyInvalidNestedValues() throws IOException {
        assertEquals(15, Settings.load(plugin.getConfig()).cooldownTicks());
        Files.writeString(config, "danger:\n  damage-amount: .inf\n");
        var error = assertThrows(IllegalArgumentException.class, plugin::reloadConfig);
        assertTrue(error.getMessage().contains("danger.damage-amount"));
        Files.writeString(config, "animation:\n  fall-duration-ticks: 52.0\ndanger:\n  damage-amount: 3.5\n");
        plugin.reloadConfig();
        var settings = Settings.load(plugin.getConfig());
        assertEquals(52, settings.animationDurationTicks());
        assertEquals(3.5, settings.damageAmount());
    }

    @ParameterizedTest
    @ValueSource(strings = {"STICK", "MISSING_SAPLING"})
    void invalidSaplingKeepsTheActiveConfiguration(String sapling) throws IOException {
        FileConfiguration initial = plugin.getConfig();
        Files.writeString(config, """
                trees:
                  custom:
                    logs: [LOG]
                    leaves: [LEAVES]
                    sapling: %s
                """.formatted(sapling));
        Material block = mock(Material.class);
        when(block.isBlock()).thenReturn(true);
        when(block.name()).thenReturn("TEST_BLOCK");
        Material item = mock(Material.class);
        try (var materials = mockStatic(Material.class)) {
            materials.when(() -> Material.matchMaterial("LOG")).thenReturn(block);
            materials.when(() -> Material.matchMaterial("LEAVES")).thenReturn(block);
            materials.when(() -> Material.matchMaterial("STICK")).thenReturn(item);
            var failure = assertThrows(IllegalArgumentException.class, plugin::reloadConfig);
            assertTrue(failure.getMessage().contains("trees.custom.sapling"));
        }
        assertSame(initial, plugin.getConfig());
        assertFalse(plugin.getConfig().getBoolean("bedrock.enabled"));
    }

    @Test
    void rejectedSettingsDoNotEnableTheBedrockRenderer() throws IOException {
        Files.writeString(config, "bedrock:\n  enabled: true\ncooldown-ticks: -1\n");
        assertThrows(IllegalArgumentException.class, plugin::reloadConfig);
        assertFalse(plugin.getConfig().getBoolean("bedrock.enabled"));
        assertEquals(15, plugin.getConfig().getInt("cooldown-ticks"));
        Files.writeString(config, "bedrock:\n  enabled: true\ncooldown-ticks: 40\n");
        plugin.reloadConfig();
        assertTrue(plugin.getConfig().getBoolean("bedrock.enabled"));
        assertEquals(40, plugin.getConfig().getInt("cooldown-ticks"));
    }
}
