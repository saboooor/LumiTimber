package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Isolated visual experiment: never removes world blocks or creates loot. */
final class BedrockPrototype implements AutoCloseable {
    private final LumiTimberPlugin plugin;
    private final Set<UUID> registered = ConcurrentHashMap.newKeySet();
    private final Set<UUID> mapped = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Entity> displays = new HashMap<>();
    private final Set<UUID> viewers = ConcurrentHashMap.newKeySet();

    BedrockPrototype(LumiTimberPlugin plugin) { this.plugin = plugin; }

    boolean contains(UUID uuid) { return registered.contains(uuid); }
    void acknowledge(UUID uuid) {
        if (registered.contains(uuid)) mapped.add(uuid);
    }

    void preview(Player player, String[] args, TimberAnimation animation, Settings settings) {
        String name = args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "oak";
        var species = TreePreview.SPECIES.get(name);
        if (!"tree".equalsIgnoreCase(args[1]) || args.length > 3 || species == null) {
            player.sendMessage(Component.text("Use /timber bedrocktest tree [oak|birch|spruce|cherry].", NamedTextColor.RED));
            return;
        }
        if (!settings.animated() || !plugin.getConfig().getBoolean("bedrock.enabled", true)) {
            player.sendMessage(Component.text("Enable animation.enabled and bedrock.enabled for a tree preview.", NamedTextColor.YELLOW));
            return;
        }
        UUID owner = player.getUniqueId();
        if (!viewers.add(owner)) {
            player.sendMessage(Component.text("Wait for your previous preview to finish.", NamedTextColor.YELLOW));
            return;
        }
        try {
            TreePreview tree = TreePreview.create(player.getLocation(), species.log().createBlockData(),
                    species.leaves().createBlockData());
            if (!tree.fits(animation.totalActiveBlocks(), settings.maxEntities())) {
                viewers.remove(owner);
                player.sendMessage(Component.text("The preview needs a loaded area and 25 free animation slots.", NamedTextColor.YELLOW));
                return;
            }
            animation.play(tree.pieces(), tree.origin(), tree.direction(), player, settings.preview(),
                    0, () -> viewers.remove(owner));
            if (!viewers.contains(owner)) {
                player.sendMessage(Component.text("No preview displays spawned. Check the server log.", NamedTextColor.RED));
            } else if (!plugin.bedrockTrees().connected()) {
                player.sendMessage(Component.text("Java preview only. The Bedrock bridge is disconnected.", NamedTextColor.YELLOW));
            } else {
                player.sendMessage(Component.text("Previewing " + name + " for nearby players. No blocks or items change.",
                        NamedTextColor.GREEN));
            }
        } catch (RuntimeException exception) {
            viewers.remove(owner);
            plugin.getLogger().warning("Tree preview failed: " + exception);
            player.sendMessage(Component.text("Could not start the preview. Check the server log.", NamedTextColor.RED));
        }
    }

    boolean spawn(Player player) {
        if (!viewers.add(player.getUniqueId())) return false;
        Vector forward = player.getLocation().getDirection().setY(0);
        if (forward.lengthSquared() < 0.001) forward = new Vector(0, 0, 1);
        Location pivot = player.getLocation().add(forward.normalize().multiply(3));
        pivot.setYaw(0);
        pivot.setPitch(0);
        BlockDisplay display;
        ArmorStand carrier;
        UUID[] created = new UUID[2];
        try {
            display = player.getWorld().spawn(pivot, BlockDisplay.class, entity -> {
                // The consumer runs before spawn packets are sent to any viewer.
                created[0] = entity.getUniqueId();
                registered.add(entity.getUniqueId());
                displays.put(entity.getUniqueId(), entity);
                entity.setBlock(Material.OAK_LOG.createBlockData());
                entity.setPersistent(false);
                entity.setDisplayWidth(4);
                entity.setDisplayHeight(4);
                entity.setTransformation(transform(0));
            });
            carrier = player.getWorld().spawn(pivot, ArmorStand.class, entity -> {
                created[1] = entity.getUniqueId();
                registered.add(entity.getUniqueId());
                displays.put(entity.getUniqueId(), entity);
                entity.setGravity(false);
                entity.setInvulnerable(true);
                entity.setPersistent(false);
                entity.setSilent(true);
                entity.setBasePlate(false);
                // Keep visible: Java invisibility would also hide the custom Bedrock model.
            });
        } catch (RuntimeException exception) {
            viewers.remove(player.getUniqueId());
            for (UUID uuid : created) {
                if (uuid != null) {
                    registered.remove(uuid);
                    Entity failed = displays.remove(uuid);
                    if (failed != null) failed.remove();
                }
            }
            throw exception;
        }
        new BukkitRunnable() {
            int age;
            @Override public void run() {
                if (!display.isValid() || !carrier.isValid() || age >= 200) {
                    registered.remove(display.getUniqueId());
                    mapped.remove(display.getUniqueId());
                    registered.remove(carrier.getUniqueId());
                    mapped.remove(carrier.getUniqueId());
                    displays.remove(display.getUniqueId());
                    displays.remove(carrier.getUniqueId());
                    viewers.remove(player.getUniqueId());
                    display.remove();
                    carrier.remove();
                    cancel();
                    return;
                }
                if (age == 20 && player.isOnline()) {
                    boolean translated = mapped.contains(carrier.getUniqueId());
                    player.sendMessage(Component.text(translated
                            ? "Geyser mapped the test cube for a Bedrock viewer. If invisible, check the accepted resource pack and Bedrock content log."
                            : "No Geyser mapping received. If testing from Bedrock, check the extension loaded on this Paper server and supports API 2.11.0+.",
                            translated ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
                    plugin.getLogger().info("Bedrock prototype carrier " + carrier.getUniqueId() + ": mapped=" + translated);
                }
                float progress = Math.max(0f, Math.min(1f, (age - 40) / 52f));
                display.setInterpolationDelay(0);
                display.setInterpolationDuration(2);
                display.setTransformation(transform((float) (Math.toRadians(88) * Math.pow(progress, 2.2))));
                age += 2;
            }
        }.runTaskTimer(plugin, 1, 2);
        return true;
    }

    private static Transformation transform(float angle) {
        Quaternionf rotation = new Quaternionf().rotationX(angle);
        // Keep translation zero: Geyser applies display translations to entity position.
        // Both models hinge at their lower corner for this isolated experiment.
        return new Transformation(new Vector3f(), rotation, new Vector3f(1), new Quaternionf());
    }

    @Override public void close() {
        displays.values().forEach(Entity::remove);
        displays.clear();
        registered.clear();
        mapped.clear();
        viewers.clear();
    }
}
