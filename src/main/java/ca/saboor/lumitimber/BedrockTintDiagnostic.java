package ca.saboor.lumitimber;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Temporary visual controls; never changes world blocks or tree rendering. */
final class BedrockTintDiagnostic implements AutoCloseable {
    private static final String[] MODES = {"fixed", "biome", "overlay", "solid", "biome_overlay", "dye"};
    private static final String[] LABELS = {"1 fixed", "2 biome", "3 cyan", "4 solid", "5 direct", "6 dye"};
    private static final List<String> DEFAULT_BIOMES = List.of("swamp", "jungle", "desert");

    private record Sample(String material, String label, int rgb) {}
    private record Probe(Sample sample, boolean mapped) {}
    private final LumiTimberPlugin plugin;
    private final Map<UUID, Probe> states = new ConcurrentHashMap<>();
    private final Map<UUID, List<ArmorStand>> runs = new HashMap<>();
    private final Map<UUID, BukkitTask> cleanup = new HashMap<>();

    BedrockTintDiagnostic(LumiTimberPlugin plugin) { this.plugin = plugin; }

    Object[] snapshot(UUID uuid) {
        Probe probe = states.get(uuid);
        return probe == null ? null : new Object[]{probe.sample().material(), 0f, new float[6],
                FoliageTint.channels(probe.sample().rgb())};
    }

    void acknowledge(UUID uuid) {
        states.computeIfPresent(uuid, (key, probe) -> new Probe(probe.sample(), true));
    }

    static List<String> suggestions(String[] args) {
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        if (args.length == 2) return List.of("compare", "clear").stream().filter(s -> s.startsWith(prefix)).toList();
        if (args.length > 5 || !args[1].equalsIgnoreCase("compare")) return List.of();
        List<String> names = FoliageTint.suggestions(prefix);
        if (!"here".startsWith(prefix)) return names;
        List<String> options = new ArrayList<>(names);
        options.addFirst("here");
        return options;
    }

    void spawn(Player player, String[] args) {
        UUID owner = player.getUniqueId();
        if (args.length == 2 && args[1].equalsIgnoreCase("clear")) {
            boolean active = remove(owner);
            player.sendMessage(Component.text(active ? "Tint samples removed." : "You have no active tint samples.",
                    NamedTextColor.YELLOW));
            return;
        }
        try {
            if (!plugin.bedrockTrees().isBedrockPlayer(owner)) {
                player.sendMessage(Component.text("Run this from Bedrock with the LumiTimber Geyser bridge connected.", NamedTextColor.RED));
                return;
            }
        } catch (RuntimeException failure) {
            plugin.getLogger().warning("Bedrock session lookup failed: " + failure);
            player.sendMessage(Component.text("Could not check your Geyser session. Try again shortly.", NamedTextColor.YELLOW));
            return;
        }
        boolean compare = args.length > 1;
        if (compare && (!args[1].equalsIgnoreCase("compare") || args.length > 5)) {
            player.sendMessage(Component.text("Use /timber bedrocktinttest compare [biome] [biome] [biome] or clear.", NamedTextColor.RED));
            return;
        }
        Location source = player.getLocation();
        String local = null;
        if (!compare || Arrays.stream(args).anyMatch("here"::equalsIgnoreCase)) {
            try {
                local = FoliageTint.biomeAt(source);
            } catch (RuntimeException failure) {
                plugin.getLogger().warning("Could not read biome for tint samples: " + failure);
                player.sendMessage(Component.text("Could not read your biome. Try a named comparison.", NamedTextColor.YELLOW));
                return;
            }
        }
        List<Sample> samples = new ArrayList<>();
        String message;
        if (compare) {
            List<String> biomes = args.length == 2 ? DEFAULT_BIOMES : Arrays.asList(args).subList(2, args.length);
            List<String> values = new ArrayList<>();
            for (String name : biomes) {
                boolean here = name.equalsIgnoreCase("here");
                String biome = FoliageTint.biomeName(here ? local : name);
                if (biome == null && !here) {
                    player.sendMessage(Component.text("Unknown biome " + name + ". Use tab completion for available names.",
                            NamedTextColor.RED));
                    return;
                }
                int rgb = FoliageTint.color("OAK_LEAVES", here ? local : "minecraft:" + biome);
                if (biome == null) biome = local + " (fallback)";
                String number = Integer.toString(samples.size() + 1);
                samples.add(new Sample("oak_leaves", biome.length() > 10 ? number : number + " " + biome, rgb));
                values.add(number + " " + biome + String.format(Locale.ROOT, " #%06X", rgb));
            }
            message = "Oak tint comparison | " + String.join(" | ", values);
        } else {
            int rgb = FoliageTint.color("OAK_LEAVES", local);
            for (int i = 0; i < MODES.length; i++) {
                samples.add(new Sample("tint_probe_v29_" + MODES[i], LABELS[i], rgb));
            }
            message = "Tint diagnostic 0.2.9: biome " + local + String.format(Locale.ROOT, ", expected oak RGB #%06X", rgb);
        }
        Vector forward = source.getDirection().setY(0);
        if (forward.lengthSquared() < 0.001) forward = new Vector(0, 0, 1);
        forward.normalize();
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        Location center = source.clone().add(forward.clone().multiply(5));
        center.setYaw(0);
        center.setPitch(0);
        List<Location> positions = new ArrayList<>(samples.size());
        for (int i = 0; i < samples.size(); i++) {
            double column = compare ? i - (samples.size() - 1) / 2.0 : i % 3 - 1;
            double height = compare ? 1.6 : i < 3 ? 2.8 : 1;
            Location position = center.clone().add(right.clone().multiply(column * 1.8)).add(0, height, 0);
            if (!TreePreview.available(position)) {
                player.sendMessage(Component.text("Tint samples need a loaded area within world height.", NamedTextColor.YELLOW));
                return;
            }
            positions.add(position);
        }
        remove(owner);
        List<ArmorStand> entities = new ArrayList<>();
        runs.put(owner, entities);
        try {
            for (int i = 0; i < samples.size(); i++) {
                Sample sample = samples.get(i);
                ArmorStand stand = source.getWorld().spawn(positions.get(i), ArmorStand.class, entity -> {
                    // Publish the snapshot before any spawn packets can be sent.
                    entities.add(entity);
                    states.put(entity.getUniqueId(), new Probe(sample, false));
                    entity.setVisibleByDefault(false);
                    entity.setMarker(true);
                    entity.setGravity(false);
                    entity.setInvulnerable(true);
                    entity.setPersistent(false);
                    entity.setSilent(true);
                    entity.setBasePlate(false);
                    entity.customName(Component.text(sample.label()));
                    entity.setCustomNameVisible(true);
                });
                if (runs.get(owner) != entities) return;
                if (!stand.isValid()) throw new IllegalStateException("Diagnostic entity spawn was cancelled");
            }
            for (ArmorStand entity : entities) {
                player.showEntity(plugin, entity);
                if (runs.get(owner) != entities) return;
            }
            schedule(player, entities);
        } catch (RuntimeException exception) {
            if (runs.get(owner) == entities) remove(owner);
            plugin.getLogger().warning("Could not spawn tint diagnostic: " + exception);
            player.sendMessage(Component.text("Could not create tint samples. Check the server log.", NamedTextColor.RED));
            return;
        }
        plugin.getLogger().info(message);
        player.sendMessage(Component.text(message, NamedTextColor.YELLOW));
        if (!compare) {
            player.sendMessage(Component.text("1 fixed magenta | 2 biome tint | 3 cyan overlay | 4 magenta solid | 5 direct overlay | 6 green dye",
                    NamedTextColor.YELLOW));
            player.sendMessage(Component.text("Cube 2 is full height when RGB arrives and quarter height at defaults.", NamedTextColor.YELLOW));
        }
    }

    private void schedule(Player player, List<ArmorStand> entities) {
        var scheduler = plugin.getServer().getScheduler();
        UUID owner = player.getUniqueId();
        cleanup.put(owner, scheduler.runTaskLater(plugin, () -> {
            if (runs.get(owner) == entities) remove(owner);
        }, 1200));
        scheduler.runTaskLater(plugin, () -> {
            if (runs.get(owner) != entities || !player.isOnline()) return;
            long count = entities.stream().map(entity -> states.get(entity.getUniqueId()))
                    .filter(probe -> probe != null && probe.mapped()).count();
            player.sendMessage(Component.text("Geyser mapped " + count + "/" + entities.size()
                    + " samples. They disappear after 60 seconds.", NamedTextColor.YELLOW));
        }, 20);
    }

    boolean remove(UUID player) {
        BukkitTask task = cleanup.remove(player);
        if (task != null) task.cancel();
        List<ArmorStand> entities = runs.remove(player);
        if (entities == null) return false;
        for (ArmorStand entity : entities) {
            states.remove(entity.getUniqueId());
            try {
                entity.remove();
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("Could not remove tint sample: " + exception);
            }
        }
        return true;
    }

    @Override public void close() { new ArrayList<>(runs.keySet()).forEach(this::remove); }
}
