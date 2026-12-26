package ca.saboor.lumitimber.bedrock;

import org.bukkit.plugin.Plugin;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineResourcePacksEvent;
import org.geysermc.geyser.api.extension.ExtensionDescription;
import org.geysermc.geyser.api.pack.ResourcePack;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PackStatusTest {
    public interface PaperBridge extends Plugin {
        void installBedrockPackStatus(String version, Supplier<List<String>> packs);
    }

    @Test
    void reportsCurrentPacksByIdEvenWhenGeyserScansAfterConnecting() {
        var extension = spy(new TimberPrototypeExtension());
        var description = mock(ExtensionDescription.class);
        doReturn(description).when(extension).description();
        when(description.version()).thenReturn("0.2.10");
        PaperBridge paper = mock(PaperBridge.class);
        var installed = new AtomicReference<Supplier<List<String>>>();
        doAnswer(call -> {
            installed.set(call.getArgument(1));
            return null;
        }).when(paper).installBedrockPackStatus(eq("0.2.10"), any());
        extension.installPackStatus(paper);
        assertNotNull(installed.get());
        assertNull(installed.get().get());

        var packs = mock(GeyserDefineResourcePacksEvent.class);
        var other = mock(ResourcePack.class);
        when(other.uuid()).thenReturn(UUID.randomUUID());
        when(packs.resourcePacks()).thenReturn(List.of(other));
        extension.packs(packs);
        assertEquals(List.of(), installed.get().get());

        var pack = mock(ResourcePack.class, RETURNS_DEEP_STUBS);
        when(pack.uuid()).thenReturn(UUID.fromString("12519d74-90aa-470a-a1ce-07c225fcb3bd"));
        when(pack.manifest().header().version().toString()).thenReturn("0.2.9");
        when(packs.resourcePacks()).thenReturn(List.of(other, pack));
        extension.packs(packs);
        assertEquals(List.of("0.2.9"), installed.get().get());
    }
}
