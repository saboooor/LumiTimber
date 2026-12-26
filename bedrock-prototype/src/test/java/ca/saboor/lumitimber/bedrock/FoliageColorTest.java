package ca.saboor.lumitimber.bedrock;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FoliageColorTest {
    @Test
    void packsSwampOakAndLeavesWhiteTexturesUntinted() {
        assertEquals(0x6A7039, FoliageColor.pack(new float[]{106 / 255f, 112 / 255f, 57 / 255f}));
        assertEquals(FoliageColor.UNTINTED, FoliageColor.pack(new float[]{1, 1, 1}));
    }

    @Test
    void everyByteSurvivesFloatVariantAndMolangChannelExtraction() {
        for (int i = 0; i < 256; i++) {
            int r = i, g = 255 - i, b = i ^ 0x5A;
            float variant = FoliageColor.pack(new float[]{r / 255f, g / 255f, b / 255f});
            assertEquals(r, (int) Math.floor(variant / 65536f) % 256);
            assertEquals(g, (int) Math.floor(variant / 256f) % 256);
            assertEquals(b, (int) Math.floor(variant) % 256);
        }
    }
}
