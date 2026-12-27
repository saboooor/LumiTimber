package ca.saboor.lumitimber.bedrock;

import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.connection.GeyserConnection;
import org.geysermc.geyser.api.entity.EntityData;
import org.geysermc.geyser.api.entity.property.BatchPropertyUpdater;
import org.geysermc.geyser.api.entity.property.type.GeyserFloatEntityProperty;
import org.geysermc.geyser.api.extension.ExtensionLogger;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;

class FramePropertiesTest {
    @Test
    void closingSessionDoesNotInterruptUpdatesForLaterViewers() {
        var extension = spy(new TimberPrototypeExtension());
        var logger = mock(ExtensionLogger.class);
        doReturn(logger).when(extension).logger();
        var closing = mock(GeyserConnection.class);
        var online = mock(GeyserConnection.class);
        var entities = mock(EntityData.class);
        when(closing.entities()).thenThrow(new IllegalStateException("closed"));
        when(online.entities()).thenReturn(entities);
        var api = mock(GeyserApi.class);
        doReturn(List.of(closing, online)).when(api).onlineConnections();
        UUID id = UUID.randomUUID();
        for (int i = 0; i < 3; i++) {
            extension.sendFrame(api, i, id, new float[9]);
        }
        verify(entities, times(3)).byUuid(id);
        verify(logger).warning(anyString());
    }

    @Test
    void allCarriersInATickShareTheSessionListAndRefreshOnTheNextTick() {
        var extension = new TimberPrototypeExtension();
        var api = mock(GeyserApi.class);
        var original = mock(GeyserConnection.class);
        var joining = mock(GeyserConnection.class);
        var first = mock(EntityData.class);
        var second = mock(EntityData.class);
        when(original.entities()).thenReturn(first);
        when(joining.entities()).thenReturn(second);
        doReturn(List.of(original), List.of(joining)).when(api).onlineConnections();
        for (int i = 0; i < 100; i++) extension.sendFrame(api, 0, UUID.randomUUID(), new float[9]);
        verify(api).onlineConnections();
        verify(first, times(100)).byUuid(any());
        UUID id = UUID.randomUUID();
        extension.sendFrame(api, 1, id, new float[9]);
        verify(api, times(2)).onlineConnections();
        verify(second).byUuid(id);
        verifyNoMoreInteractions(first);
    }

    @Test
    void resendsRotationAndSourceTintWithoutOverwritingAxisOrTranslation() {
        var properties = new GeyserFloatEntityProperty[10];
        Arrays.setAll(properties, i -> mock(GeyserFloatEntityProperty.class));
        var batch = mock(BatchPropertyUpdater.class);
        float[] values = {0, 0, 0, -32, 12, 7, 0.4f, 0.5f, 0.2f};

        TimberPrototypeExtension.applyFrame(batch, properties, values);

        for (int i = 0; i < 3; i++) {
            verify(batch).update(properties[3 + i], values[3 + i]);
            verify(batch).update(properties[7 + i], values[6 + i]);
        }
        verifyNoMoreInteractions(batch);
    }
}
