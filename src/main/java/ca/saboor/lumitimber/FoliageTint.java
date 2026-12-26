package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.block.data.BlockData;

import java.io.IOException;
import java.util.List;
import java.util.Properties;

/** Vanilla foliage colors; colored leaf textures must keep a white multiplier. */
final class FoliageTint {
    private static final Properties BIOMES = new Properties();

    static {
        try (var input = FoliageTint.class.getResourceAsStream("/foliage-colors.properties")) {
            if (input == null) throw new IllegalStateException("Missing foliage color palette");
            BIOMES.load(input);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private FoliageTint() {}

    static List<String> biomes() {
        return BIOMES.stringPropertyNames().stream()
                .map(key -> key.substring("minecraft:".length())).sorted().toList();
    }

    static float[] at(BlockData data, Location source) {
        String material = data.getMaterial().name();
        String biome = switch (material) {
            case "OAK_LEAVES", "JUNGLE_LEAVES", "ACACIA_LEAVES", "DARK_OAK_LEAVES", "VINE" ->
                    source.getBlock().getBiome().getKey().toString();
            default -> "minecraft:plains";
        };
        return channels(color(material, biome));
    }

    static float[] channels(int rgb) {
        return new float[]{((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f};
    }

    static int color(String material, String biome) {
        return switch (material) {
            case "SPRUCE_LEAVES" -> 0x619961;
            case "BIRCH_LEAVES" -> 0x80A755;
            case "MANGROVE_LEAVES" -> 0x92C648;
            case "OAK_LEAVES", "JUNGLE_LEAVES", "ACACIA_LEAVES", "DARK_OAK_LEAVES", "VINE" ->
                    Integer.parseInt(BIOMES.getProperty(biome, "48b518"), 16);
            default -> 0xFFFFFF;
        };
    }
}
