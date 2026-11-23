package ca.saboor.lumitimber;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FoliageTintTest {
    @Test
    void biomeLeavesUseVanillaFoliageColors() {
        assertEquals(0x77AB2F, FoliageTint.color("OAK_LEAVES", "minecraft:plains"));
        assertEquals(0x59AE30, FoliageTint.color("OAK_LEAVES", "minecraft:forest"));
        assertEquals(0x6A7039, FoliageTint.color("JUNGLE_LEAVES", "minecraft:swamp"));
        assertEquals(0x9E814D, FoliageTint.color("ACACIA_LEAVES", "minecraft:badlands"));
        assertEquals(0x878D76, FoliageTint.color("VINE", "minecraft:pale_garden"));
    }

    @Test
    void speciesColorsStayConstantAcrossBiomes() {
        for (String biome : new String[]{"minecraft:plains", "minecraft:swamp", "minecraft:desert"}) {
            assertEquals(0x619961, FoliageTint.color("SPRUCE_LEAVES", biome));
            assertEquals(0x80A755, FoliageTint.color("BIRCH_LEAVES", biome));
            assertEquals(0x92C648, FoliageTint.color("MANGROVE_LEAVES", biome));
        }
    }

    @Test
    void coloredTexturesAndWoodKeepTheirOriginalColors() {
        for (String material : new String[]{"CHERRY_LEAVES", "PALE_OAK_LEAVES", "AZALEA_LEAVES",
                "FLOWERING_AZALEA_LEAVES", "RED_POPLAR_LEAVES", "OAK_LOG", "MOSS_CARPET"}) {
            assertEquals(0xFFFFFF, FoliageTint.color(material, "minecraft:swamp"));
        }
        assertEquals(0x48B518, FoliageTint.color("OAK_LEAVES", "custom:unknown"));
    }
}
