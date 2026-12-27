package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.block.data.BlockData;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/** Vanilla foliage colors; colored leaf textures must keep a white multiplier. */
final class FoliageTint {
    private static final Properties BIOMES = new Properties();
    private static final List<String> NAMES;

    static {
        try (var input = FoliageTint.class.getResourceAsStream("/foliage-colors.properties")) {
            if (input == null) throw new IllegalStateException("Missing foliage color palette");
            BIOMES.load(input);
            NAMES = BIOMES.stringPropertyNames().stream()
                    .map(key -> key.substring("minecraft:".length())).sorted().toList();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private FoliageTint() {}

    static String biomeName(String input) {
        String name = input.toLowerCase(Locale.ROOT);
        if (name.startsWith("minecraft:")) name = name.substring("minecraft:".length());
        return NAMES.contains(name) ? name : null;
    }

    static List<String> suggestions(String prefix) {
        var names = NAMES.stream();
        if (prefix.contains(":")) names = names.map(name -> "minecraft:" + name);
        return names.filter(name -> name.startsWith(prefix)).toList();
    }

    static boolean usesBiome(String material) {
        return switch (material) {
            case "OAK_LEAVES", "JUNGLE_LEAVES", "ACACIA_LEAVES", "DARK_OAK_LEAVES", "VINE" -> true;
            default -> false;
        };
    }

    static String biomeAt(Location source) {
        return source.getBlock().getBiome().getKey().toString();
    }

    static float[] at(BlockData data, Location source) {
        String material = data.getMaterial().name();
        String biome = usesBiome(material) ? biomeAt(source) : null;
        return channels(color(material, biome));
    }

    static float[] channels(int rgb) {
        return new float[]{((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f};
    }

    static int color(String material, String biome) {
        if (usesBiome(material)) return Integer.parseInt(BIOMES.getProperty(biome, "48b518"), 16);
        return switch (material) {
            case "SPRUCE_LEAVES" -> 0x619961;
            case "BIRCH_LEAVES" -> 0x80A755;
            case "MANGROVE_LEAVES" -> 0x92C648;
            default -> 0xFFFFFF;
        };
    }
}
