package ca.saboor.lumitimber;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Temporary visual controls; never changes world blocks or tree rendering. */
final class BedrockTintDiagnostic implements AutoCloseable {
    private static final String[] MODES = {"fixed", "biome", "overlay", "solid", "biome_overlay", "dye"};
    private static final String[] LABELS = {"1: fixed magenta", "2: biome tint / RGB height", "3: cyan overlay",
            "4: magenta solid", "5: biome overlay", "6: green dye"};
    private record Probe(String material, float[] tint) {}
    private final LumiTimberPlugin plugin;
    private final Map<UUID, Probe> states = new ConcurrentHashMap<>();
    private final Set<UUID> mapped = ConcurrentHashMap.newKeySet();
    private final Map<UUID, List<ArmorStand>> runs = new HashMap<>();
    private final Map<UUID, BukkitTask> cleanup = new HashMap<>();

    BedrockTintDiagnostic(LumiTimberPlugin plugin) { this.plugin = plugin; }

    Object[] snapshot(UUID uuid) {
        Probe probe = states.get(uuid);
        return probe == null ? null : new Object[]{probe.material(), 0f, new float[6], probe.tint().clone()};
    }

    void acknowledge(UUID uuid) { if (states.containsKey(uuid)) mapped.add(uuid); }

    void spawn(Player player) {
        if (!plugin.bedrockTrees().isBedrockPlayer(player.getUniqueId())) {
            player.sendMessage(Component.text("Run this from Bedrock with the LumiTimber Geyser bridge connected.", NamedTextColor.RED));
            return;
        }
        remove(player.getUniqueId());
        Location source = player.getLocation();
        float[] tint = FoliageTint.at(Material.OAK_LEAVES.createBlockData(), source);
        String rgb = String.format(Locale.ROOT, "#%02X%02X%02X", Math.round(tint[0] * 255), Math.round(tint[1] * 255), Math.round(tint[2] * 255));
        Vector forward = source.getDirection().setY(0);
        if (forward.lengthSquared() < 0.001) forward = new Vector(0, 0, 1);
        forward.normalize();
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        Location center = source.clone().add(forward.clone().multiply(5));
        center.setYaw(0);
        center.setPitch(0);
        List<ArmorStand> entities = new ArrayList<>();
        runs.put(player.getUniqueId(), entities);
        try {
            for (int i = 0; i < MODES.length; i++) {
                String material = "tint_probe_v29_" + MODES[i];
                String label = LABELS[i];
                Location position = center.clone().add(right.clone().multiply((i % 3 - 1) * 1.8)).add(0, i < 3 ? 2.8 : 1, 0);
                source.getWorld().spawn(position, ArmorStand.class, entity -> {
                    // Publish the snapshot before any spawn packets can be sent.
                    entities.add(entity);
                    states.put(entity.getUniqueId(), new Probe(material, tint.clone()));
                    entity.setVisibleByDefault(false);
                    entity.setGravity(false);
                    entity.setInvulnerable(true);
                    entity.setPersistent(false);
                    entity.setSilent(true);
                    entity.setBasePlate(false);
                    entity.customName(Component.text(label));
                    entity.setCustomNameVisible(true);
                });
            }
            for (ArmorStand entity : entities) player.showEntity(plugin, entity);
        } catch (RuntimeException exception) {
            remove(player.getUniqueId());
            plugin.getLogger().warning("Could not spawn tint diagnostic: " + exception);
            player.sendMessage(Component.text("Tint diagnostic could not spawn; see the server log.", NamedTextColor.RED));
            return;
        }
        String message = "Tint diagnostic 0.2.9: biome " + source.getBlock().getBiome().getKey() + ", expected oak RGB " + rgb;
        plugin.getLogger().info(message);
        player.sendMessage(Component.text(message, NamedTextColor.YELLOW));
        player.sendMessage(Component.text("Top row: 1 fixed magenta | 2 biome tint | 3 cyan overlay. Bottom: 4 magenta solid | 5 biome overlay | 6 green dye.", NamedTextColor.YELLOW));
        player.sendMessage(Component.text("Cube 2 is full height only when RGB properties arrive; otherwise it is quarter height. Probes disappear after 60 seconds.", NamedTextColor.YELLOW));
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (runs.get(player.getUniqueId()) != entities || !player.isOnline()) return;
            long count = entities.stream().filter(entity -> mapped.contains(entity.getUniqueId())).count();
            player.sendMessage(Component.text("Geyser mapped " + count + "/6 tint probes. Please report their colors and cube 2's height.", NamedTextColor.YELLOW));
        }, 20);
        cleanup.put(player.getUniqueId(), plugin.getServer().getScheduler().runTaskLater(plugin, () -> remove(player.getUniqueId()), 1200));
    }

    private void remove(UUID player) {
        BukkitTask task = cleanup.remove(player);
        if (task != null) task.cancel();
        List<ArmorStand> entities = runs.remove(player);
        if (entities == null) return;
        for (ArmorStand entity : entities) {
            states.remove(entity.getUniqueId());
            mapped.remove(entity.getUniqueId());
            entity.remove();
        }
    }

    @Override public void close() { new ArrayList<>(runs.keySet()).forEach(this::remove); }
}
