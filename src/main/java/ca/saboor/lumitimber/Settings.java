package ca.saboor.lumitimber;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemorySection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;

public record Settings(
        List<TreeDetector.Definition> trees,
        TreeDetector.Options detection,
        Set<String> disabledWorlds,
        boolean requireAxe,
        ToppleMode toppleMode,
        boolean damagePerLog,
        boolean protectTool,
        boolean replant,
        boolean replantAlways,
        int replantProtectSeconds,
        boolean leafDrops,
        boolean realisticDrops,
        boolean addItemsToInventory,
        boolean sounds,
        boolean particles,
        boolean animated,
        boolean animationBounce,
        int animationDurationTicks,
        int maxEntities,
        int cooldownTicks,
        double fallTowardsPlayerChance,
        boolean damagePlayers,
        double damageAmount,
        boolean domino,
        int maxDominoChain
) {
    public enum ToppleMode {
        ALWAYS, SNEAKING, NOT_SNEAKING;

        public static ToppleMode fromString(String str) {
            return Objects.requireNonNullElse(parse(str), ALWAYS);
        }

        private static ToppleMode parse(String str) {
            if (str == null) return null;
            return switch (str.toUpperCase(Locale.ROOT)) {
                case "ALWAYS", "FALSE" -> ALWAYS;
                case "SNEAKING", "SNEAK", "TRUE" -> SNEAKING;
                case "NOT_SNEAKING", "NO_SNEAK" -> NOT_SNEAKING;
                default -> null;
            };
        }
    }

    // Keep the real motion, bounce and entity budget while disabling gameplay effects.
    Settings preview() {
        return new Settings(trees, detection, disabledWorlds, requireAxe, toppleMode, damagePerLog, protectTool,
                false, false, 0,       // replanting
                false, false, false,   // loot
                false, false,          // sounds and particles
                animated, animationBounce, animationDurationTicks, maxEntities, cooldownTicks,
                0, false, 0, false, maxDominoChain); // random reversal, damage and dominoes
    }

    public static Settings load(FileConfiguration c) {
        List<TreeDetector.Definition> trees = new ArrayList<>();
        ConfigurationSection section = c.getConfigurationSection("trees");
        if (section == null) throw new IllegalArgumentException("Missing trees section in configuration.");
        for (String key : section.getKeys(false)) {
            ConfigurationSection t = section.getConfigurationSection(key);
            if (t == null) throw new IllegalArgumentException("trees." + key + " must be a configuration section.");
            Set<String> logs = materials(t.getStringList("logs"), false);
            Set<String> leaves = materials(t.getStringList("leaves"), false);
            if (logs.isEmpty() || leaves.isEmpty()) {
                continue;
            }
            String sapling = t.getString("sapling", "");
            Material saplingMat = Material.matchMaterial(sapling);
            if (saplingMat == null || !saplingMat.isBlock() || saplingMat.isAir()) {
                throw new IllegalArgumentException("trees." + key + ".sapling must be a placeable block.");
            }
            trees.add(new TreeDetector.Definition(
                    key,
                    logs,
                    leaves,
                    sapling,
                    number(t, "branch-radius", 6.0, 0.0, 64.0),
                    integer(t, "leaf-radius", 6, 1, 16),
                    t.getBoolean("diagonal-leaves", false)
            ));
        }

        int maxLogs = integer(c, "detection.max-logs", 150, 1, 1000);
        int minLeaves = integer(c, "detection.minimum-leaves", 5, 1, maxLogs * 8);
        boolean upwardsOnly = c.getBoolean("detection.upwards-only", true);
        boolean destroyLeaves = c.getBoolean("detection.destroy-leaves", true);
        boolean requireCutBase = c.getBoolean("detection.require-cut-base", false);
        Set<String> soil = materials(c.getStringList("replant.soil"), false);

        TreeDetector.Options detectionOptions = new TreeDetector.Options(
                maxLogs, minLeaves, upwardsOnly, destroyLeaves, requireCutBase, soil
        );

        ToppleMode toppleMode;
        // A bundled topple-mode default must not mask an explicit legacy setting.
        if (!c.contains("topple-mode", true) && c.contains("sneak-only", true)) {
            toppleMode = c.getBoolean("sneak-only", false) ? ToppleMode.SNEAKING : ToppleMode.ALWAYS;
        } else {
            String mode = c.getString("topple-mode");
            toppleMode = mode == null ? ToppleMode.ALWAYS : ToppleMode.parse(mode.trim());
            if (toppleMode == null) {
                throw new IllegalArgumentException("topple-mode must be ALWAYS, SNEAKING or NOT_SNEAKING.");
            }
        }

        return new Settings(
                List.copyOf(trees),
                detectionOptions,
                Set.copyOf(c.getStringList("disabled-worlds")),
                c.getBoolean("require-axe", true),
                toppleMode,
                c.getBoolean("tool.damage-per-log", true),
                c.getBoolean("tool.protect", true),
                c.getBoolean("replant.enabled", true),
                c.getBoolean("replant.always", false),
                integer(c, "replant.protect-seconds", 3, 0, 60),
                c.getBoolean("drops.leaves", true),
                c.getBoolean("drops.realistic", true),
                c.getBoolean("drops.add-to-inventory", false),
                c.getBoolean("effects.sounds", true),
                c.getBoolean("effects.particles", true),
                c.getBoolean("animation.enabled", true),
                c.getBoolean("animation.bounce", true),
                integer(c, "animation.fall-duration-ticks", 52, 10, 300),
                integer(c, "animation.max-active-blocks", 2000, 1, 10000),
                integer(c, "cooldown-ticks", 20, 0, 72000),
                number(c, "danger.fall-towards-player-chance", 0.25, 0.0, 1.0),
                c.getBoolean("danger.damage-players", true),
                number(c, "danger.damage-amount", 14.0, 0.0, 100.0),
                c.getBoolean("danger.domino", true),
                integer(c, "danger.max-domino-chain", 2, 1, 64)
        );
    }

    private static int integer(ConfigurationSection section, String path, int fallback, int min, int max) {
        double value = number(section, path, fallback, min, max);
        if (value != Math.rint(value)) {
            throw new IllegalArgumentException(MemorySection.createPath(section, path) + " must be a whole number.");
        }
        return (int) value;
    }

    private static double number(ConfigurationSection section, String path, double fallback, double min, double max) {
        // Check the YAML number before getInt can truncate a fraction or wrap a large long.
        Object raw = section.get(path);
        double value = raw == null ? fallback : raw instanceof Number n ? n.doubleValue() : Double.NaN;
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(MemorySection.createPath(section, path)
                    + " must be a number between " + min + " and " + max + ".");
        }
        return value;
    }

    private static Set<String> materials(List<String> names, boolean strict) {
        Set<String> result = new LinkedHashSet<>();
        for (String name : names) {
            Material m = Material.matchMaterial(name);
            if (m != null && m.isBlock()) {
                result.add(m.name());
            } else if (strict) {
                throw new IllegalArgumentException("Invalid block material: " + name);
            }
        }
        return result;
    }
}

