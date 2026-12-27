package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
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
    // Geyser acknowledges on another thread. Never recreate a retired entry.
    private final Map<UUID, Boolean> registered = new ConcurrentHashMap<>();
    private final Map<UUID, Cube> cubes = new HashMap<>();
    private final Set<UUID> viewers = ConcurrentHashMap.newKeySet();

    BedrockPrototype(LumiTimberPlugin plugin) { this.plugin = plugin; }

    boolean contains(UUID uuid) { return registered.containsKey(uuid); }
    void acknowledge(UUID uuid) {
        registered.replace(uuid, true);
    }

    void preview(Player player, String[] args, TimberAnimation animation, Settings settings) {
        String name = args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "oak";
        var species = TreePreview.SPECIES.get(name);
        if (!"tree".equalsIgnoreCase(args[1]) || args.length > 4 || species == null) {
            player.sendMessage(Component.text("Use /timber bedrocktest tree [species] [biome]. Available trees include "
                    + String.join(", ", TreePreview.SPECIES.keySet()) + ".", NamedTextColor.RED));
            return;
        }
        Integer tint = null;
        String detail = " for nearby players. No blocks or items change.";
        if (args.length == 4) {
            String material = species.leaves().name();
            if (!FoliageTint.usesBiome(material)) {
                player.sendMessage(Component.text(name + " leaves have a fixed color. Try oak, jungle, acacia or dark_oak.",
                        NamedTextColor.YELLOW));
                return;
            }
            String biome = FoliageTint.biomeName(args[3]);
            if (biome == null) {
                player.sendMessage(Component.text("Unknown biome " + args[3] + ". Use tab completion for available names.",
                        NamedTextColor.RED));
                return;
            }
            tint = FoliageTint.color(material, "minecraft:" + biome);
            detail = String.format(Locale.ROOT, " | Bedrock %s #%06X | Java uses the local biome.", biome, tint);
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
                    species.leaves().createBlockData(), tint);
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
                player.sendMessage(Component.text("Previewing " + name + detail, NamedTextColor.GREEN));
            }
        } catch (RuntimeException exception) {
            viewers.remove(owner);
            plugin.getLogger().warning("Tree preview failed: " + exception);
            player.sendMessage(Component.text("Could not start the preview. Check the server log.", NamedTextColor.RED));
        }
    }

    boolean spawn(Player player) {
        UUID owner = player.getUniqueId();
        if (!viewers.add(owner)) {
            player.sendMessage(Component.text("Wait for your previous prototype to finish.", NamedTextColor.YELLOW));
            return false;
        }
        Cube cube = new Cube(player);
        cubes.put(owner, cube);
        try {
            return cube.start();
        } catch (RuntimeException exception) {
            cube.stop();
            plugin.getLogger().warning("Could not start the Bedrock test cube: " + exception);
            player.sendMessage(Component.text("Could not start the test cube. Check the server log.", NamedTextColor.RED));
            return false;
        }
    }

    private final class Cube implements Runnable {
        private final Player player;
        private BlockDisplay display;
        private ArmorStand carrier;
        private BukkitTask task;
        private int age;

        Cube(Player player) { this.player = player; }

        boolean start() {
            Location pivot = player.getLocation();
            Vector forward = pivot.getDirection().setY(0);
            if (forward.lengthSquared() < 0.001) forward = new Vector(0, 0, 1);
            pivot.add(forward.normalize().multiply(3));
            pivot.setYaw(0);
            pivot.setPitch(0);
            if (!TreePreview.available(pivot)) {
                stop();
                player.sendMessage(Component.text("The test cube needs a loaded area within world height.", NamedTextColor.YELLOW));
                return false;
            }
            pivot.getWorld().spawn(pivot, BlockDisplay.class, entity -> {
                // The consumer runs before spawn packets are sent to any viewer.
                display = entity;
                registered.put(entity.getUniqueId(), false);
                entity.setBlock(plugin.getServer().createBlockData(Material.OAK_LOG));
                entity.setPersistent(false);
                entity.setDisplayWidth(4);
                entity.setDisplayHeight(4);
                entity.setInterpolationDuration(2);
                entity.setTransformation(transform(0));
            });
            if (cubes.get(player.getUniqueId()) != this) return false;
            if (!display.isValid()) throw new IllegalStateException("Test display spawn cancelled");
            pivot.getWorld().spawn(pivot, ArmorStand.class, entity -> {
                carrier = entity;
                registered.put(entity.getUniqueId(), false);
                entity.setGravity(false);
                entity.setInvulnerable(true);
                entity.setPersistent(false);
                entity.setSilent(true);
                entity.setBasePlate(false);
                // Keep visible: Java invisibility would also hide the custom Bedrock model.
            });
            if (cubes.get(player.getUniqueId()) != this) return false;
            if (!carrier.isValid()) throw new IllegalStateException("Test carrier spawn cancelled");
            task = plugin.getServer().getScheduler().runTaskTimer(plugin, this, 1, 2);
            return true;
        }

        @Override public void run() {
            try {
                if (!player.isOnline() || !display.isValid() || !carrier.isValid()
                        || !player.getWorld().equals(carrier.getWorld()) || age >= 200) {
                    stop();
                    return;
                }
                if (age == 20) {
                    boolean translated = Boolean.TRUE.equals(registered.get(carrier.getUniqueId()));
                    player.sendMessage(Component.text(translated
                            ? "Geyser mapped the test cube for a Bedrock viewer. If invisible, check the accepted resource pack and Bedrock content log."
                            : "No Geyser mapping received. If testing from Bedrock, check the extension loaded on this Paper server and supports API 2.11.0+.",
                            translated ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
                    plugin.getLogger().info("Bedrock prototype carrier " + carrier.getUniqueId() + ": mapped=" + translated);
                }
                float progress = Math.max(0f, Math.min(1f, (age - 40) / 52f));
                display.setInterpolationDelay(0);
                display.setTransformation(transform((float) (Math.toRadians(88) * Math.pow(progress, 2.2))));
                age += 2;
            } catch (RuntimeException exception) {
                stop();
                plugin.getLogger().warning("Stopped the Bedrock test cube: " + exception);
            }
        }

        void stop() {
            UUID owner = player.getUniqueId();
            if (!cubes.remove(owner, this)) return;
            viewers.remove(owner);
            if (task != null) task.cancel();
            if (display != null) registered.remove(display.getUniqueId());
            if (carrier != null) registered.remove(carrier.getUniqueId());
            remove(display);
            remove(carrier);
        }

        private void remove(Entity entity) {
            if (entity == null) return;
            try {
                entity.remove();
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("Could not remove Bedrock test entity: " + exception);
            }
        }
    }

    private static Transformation transform(float angle) {
        Quaternionf rotation = new Quaternionf().rotationX(angle);
        // Keep translation zero: Geyser applies display translations to entity position.
        // Both models hinge at their lower corner for this isolated experiment.
        return new Transformation(new Vector3f(), rotation, new Vector3f(1), new Quaternionf());
    }

    @Override public void close() {
        for (Cube cube : cubes.values().toArray(Cube[]::new)) cube.stop();
        viewers.clear();
    }
}
