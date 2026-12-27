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
        for (String path : List.of("detection", "tool", "animation", "bedrock", "danger", "drops", "effects", "replant")) {
            if (c.contains(path) && !c.isConfigurationSection(path)) {
                throw new IllegalArgumentException(path + " must be a configuration section.");
            }
        }
        // These options are read directly from the live config, so validate them before publishing it.
        flag(c, "bedrock.enabled", true);
        flag(c, "animation.canopy-contact", false);
        flag(c, "replant.match-square-trunks", false);

        List<TreeDetector.Definition> trees = new ArrayList<>();
        ConfigurationSection section = c.getConfigurationSection("trees");
        if (section == null) throw new IllegalArgumentException("Missing trees section in configuration.");
        for (String key : section.getKeys(false)) {
            ConfigurationSection t = section.getConfigurationSection(key);
            if (t == null) throw new IllegalArgumentException("trees." + key + " must be a configuration section.");
            Set<String> logs = materials(names(t, "logs"));
            Set<String> leaves = materials(names(t, "leaves"));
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
                    flag(t, "diagonal-leaves", false)
            ));
        }

        int maxLogs = integer(c, "detection.max-logs", 150, 1, 1000);
        int minLeaves = integer(c, "detection.minimum-leaves", 5, 1, maxLogs * 8);
        boolean upwardsOnly = flag(c, "detection.upwards-only", true);
        boolean destroyLeaves = flag(c, "detection.destroy-leaves", true);
        boolean requireCutBase = flag(c, "detection.require-cut-base", false);
        Set<String> soil = materials(names(c, "replant.soil"));

        TreeDetector.Options detectionOptions = new TreeDetector.Options(
                maxLogs, minLeaves, upwardsOnly, destroyLeaves, requireCutBase, soil
        );

        ToppleMode toppleMode;
        // A bundled topple-mode default must not mask an explicit legacy setting.
        if (!c.contains("topple-mode", true) && c.contains("sneak-only", true)) {
            toppleMode = flag(c, "sneak-only", false) ? ToppleMode.SNEAKING : ToppleMode.ALWAYS;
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
                Set.copyOf(names(c, "disabled-worlds")),
                flag(c, "require-axe", true),
                toppleMode,
                flag(c, "tool.damage-per-log", true),
                flag(c, "tool.protect", true),
                flag(c, "replant.enabled", true),
                flag(c, "replant.always", false),
                integer(c, "replant.protect-seconds", 3, 0, 60),
                flag(c, "drops.leaves", true),
                flag(c, "drops.realistic", true),
                flag(c, "drops.add-to-inventory", false),
                flag(c, "effects.sounds", true),
                flag(c, "effects.particles", true),
                flag(c, "animation.enabled", true),
                flag(c, "animation.bounce", true),
                integer(c, "animation.fall-duration-ticks", 52, 10, 300),
                integer(c, "animation.max-active-blocks", 2000, 1, 10000),
                integer(c, "cooldown-ticks", 20, 0, 72000),
                number(c, "danger.fall-towards-player-chance", 0.25, 0.0, 1.0),
                flag(c, "danger.damage-players", true),
                number(c, "danger.damage-amount", 14.0, 0.0, 100.0),
                flag(c, "danger.domino", true),
                integer(c, "danger.max-domino-chain", 2, 1, 64)
        );
    }

    private static boolean flag(ConfigurationSection section, String path, boolean fallback) {
        Object raw = section.get(path);
        if (raw == null) return fallback;
        if (raw instanceof Boolean value) return value;
        throw new IllegalArgumentException(MemorySection.createPath(section, path) + " must be true or false without quotes.");
    }

    private static List<String> names(ConfigurationSection section, String path) {
        Object raw = section.get(path);
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list) || list.stream().anyMatch(v -> !(v instanceof String s) || s.isBlank())) {
            throw new IllegalArgumentException(MemorySection.createPath(section, path) + " must be a list of nonempty names.");
        }
        return section.getStringList(path);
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

    private static Set<String> materials(List<String> names) {
        Set<String> result = new LinkedHashSet<>();
        for (String name : names) {
            Material m = Material.matchMaterial(name);
            // The bundled definitions include blocks unavailable on older Paper builds.
            if (m != null && m.isBlock()) result.add(m.name());
        }
        return result;
    }
}

