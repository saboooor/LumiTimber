package ca.saboor.lumitimber.bedrock;

import org.bukkit.Bukkit;
import org.geysermc.geyser.api.entity.definition.JavaEntityType;
import org.geysermc.geyser.api.event.java.ServerSpawnEntityEvent;
import org.geysermc.geyser.api.util.Identifier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.mockito.Mockito.*;

class SpawnFilterTest {
    private record Id(String namespace, String path) implements Identifier {}

    @ParameterizedTest
    @CsvSource({"minecraft, cow", "other, armor_stand", "other, block_display"})
    void unrelatedSpawnsNeedNeitherIdentifierConstructionNorPaper(String namespace, String path) {
        var event = mock(ServerSpawnEntityEvent.class);
        var type = mock(JavaEntityType.class);
        when(event.entityType()).thenReturn(type);
        when(type.identifier()).thenReturn(new Id(namespace, path));
        try (var ids = mockStatic(Identifier.class); var bukkit = mockStatic(Bukkit.class)) {
            new TimberPrototypeExtension().spawn(event);
            ids.verifyNoInteractions();
            bukkit.verifyNoInteractions();
        }
        verify(event).entityType();
        verifyNoMoreInteractions(event);
    }
}
