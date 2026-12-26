package ca.saboor.lumitimber.bedrock;

import org.geysermc.geyser.api.entity.property.BatchPropertyUpdater;
import org.geysermc.geyser.api.entity.property.type.GeyserFloatEntityProperty;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.mockito.Mockito.*;

class FramePropertiesTest {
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
