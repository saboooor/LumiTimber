package ca.saboor.lumitimber;

import io.papermc.paper.plugin.configuration.PluginMeta;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BedrockStatusTest {
    private final LumiTimberPlugin plugin = mock(LumiTimberPlugin.class);
    private final BedrockTreeRenderer renderer = new BedrockTreeRenderer(plugin);

    @BeforeEach
    void setup() {
        var meta = mock(PluginMeta.class);
        when(meta.getVersion()).thenReturn("1.0.0");
        when(plugin.getPluginMeta()).thenReturn(meta);
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(plugin.bedrockTreeBridgeVersion()).thenReturn(3);
    }

    private String report() {
        CommandSender sender = mock(CommandSender.class);
        renderer.sendStatus(sender);
        var capture = ArgumentCaptor.forClass(Component.class);
        verify(sender, atLeastOnce()).sendMessage(capture.capture());
        return String.join("\n", capture.getAllValues().stream().map(c -> ((TextComponent) c).content()).toList());
    }

    @Test
    void distinguishesMissingBridgeDisabledRenderingAndOlderExtensions() {
        assertTrue(report().contains("v3 disconnected"));
        renderer.install((id, frame) -> fail(), id -> false, Set.of("oak_log"));
        plugin.getConfig().set("bedrock.enabled", false);
        assertTrue(report().contains("Bedrock disabled | bridge v3 connected"));
        assertTrue(report().contains("versions unavailable"));
    }

    @Test
    void neverTreatsMissingMismatchedOrDuplicatePacksAsConfirmation() {
        renderer.install((id, frame) -> fail(), id -> false, Set.of("oak_log"));
        renderer.installPackStatus("0.2.10", () -> null);
        assertTrue(report().contains("waiting for Geyser"));
        renderer.installPackStatus("0.2.10", List::of);
        assertTrue(report().contains("pack missing"));
        renderer.installPackStatus("0.2.10", () -> List.of("0.2.9"));
        assertTrue(report().contains("registered packs 0.2.9"));
        renderer.installPackStatus("0.2.10", () -> List.of("0.2.10", "0.2.10"));
        assertTrue(report().contains("Install one matching pack"));
        renderer.installPackStatus("0.2.10", () -> List.of("0.2.10"));
        assertTrue(report().contains("Client acceptance is unverified"));
        renderer.close();
        assertTrue(report().contains("disconnected"));
    }
}
