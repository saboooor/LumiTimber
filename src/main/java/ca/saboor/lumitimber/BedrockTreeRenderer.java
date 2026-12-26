package ca.saboor.lumitimber;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Optional bridge using JDK types across the Paper and Geyser class loaders. */
final class BedrockTreeRenderer implements AutoCloseable {
    private record State(String material, float axis, float[] transform, Location pivot, float[] tint) {}
    private final LumiTimberPlugin plugin;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private final Map<UUID, ArmorStand> carriers = new ConcurrentHashMap<>();
    private final Set<UUID> javaDisplays = ConcurrentHashMap.newKeySet();
    private volatile BiConsumer<UUID, float[]> updater;
    private volatile Predicate<UUID> bedrockPlayer;
    private volatile Set<String> supported = Set.of();

    private String extensionVersion;
    private Supplier<List<String>> packVersions;

    BedrockTreeRenderer(LumiTimberPlugin plugin) { this.plugin = plugin; }

    void install(BiConsumer<UUID, float[]> updater, Predicate<UUID> bedrockPlayer, Set<String> supported) {
        this.supported = Set.copyOf(supported);
        this.bedrockPlayer = bedrockPlayer;
        this.updater = updater;
        extensionVersion = null;
        packVersions = null;
        plugin.getLogger().info("Bedrock tree renderer connected: " + supported.size() + " materials (biome RGB bridge v3).");
    }

    ArmorStand spawn(Location pivot, Location source, BlockData data, Vector3f offset, UUID display) {
        if (updater == null || !plugin.getConfig().getBoolean("bedrock.enabled", true)) return null;
        String material = data.getMaterial().name().toLowerCase(java.util.Locale.ROOT);
        if (!supported.contains(material)) return null;
        float[] tint = FoliageTint.at(data, source);
        float axis = data instanceof Orientable oriented ? switch (oriented.getAxis()) {
            case X -> 1; case Z -> 2; default -> 0;
        } : 0;
        UUID[] created = new UUID[1];
        ArmorStand carrier;
        try {
            Vector3f center = center(offset, new Quaternionf());
            carrier = pivot.getWorld().spawn(pivot.clone().add(center.x, center.y, center.z), ArmorStand.class, entity -> {
            created[0] = entity.getUniqueId();
            states.put(entity.getUniqueId(), new State(material, axis, orientation(new Quaternionf()), pivot.clone(), tint));
            carriers.put(entity.getUniqueId(), entity);
            entity.setVisibleByDefault(false);
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setPersistent(false);
            entity.setSilent(true);
            entity.setBasePlate(false);
            entity.getPersistentDataContainer().set(new NamespacedKey(plugin, "animation_display"), PersistentDataType.BYTE, (byte) 1);
            });
        } catch (RuntimeException exception) {
            if (created[0] != null) {
                states.remove(created[0]);
                ArmorStand failed = carriers.remove(created[0]);
                if (failed != null) failed.remove();
            }
            throw exception;
        }
        javaDisplays.add(display);
        for (Player player : pivot.getWorld().getPlayers()) show(player, carrier);
        return carrier;
    }

    void show(Player player) { carriers.values().forEach(carrier -> show(player, carrier)); }

    private void show(Player player, ArmorStand carrier) {
        Predicate<UUID> predicate = bedrockPlayer;
        if (predicate != null && player.getWorld().equals(carrier.getWorld()) && predicate.test(player.getUniqueId())) {
            player.showEntity(plugin, carrier);
        }
    }

    void installPackStatus(String extensionVersion, Supplier<List<String>> packVersions) {
        this.extensionVersion = extensionVersion;
        this.packVersions = packVersions;
    }

    void sendStatus(CommandSender sender) {
        boolean configured = plugin.getConfig().getBoolean("bedrock.enabled", true);
        boolean connected = updater != null;
        String heading = "LumiTimber " + plugin.getPluginMeta().getVersion() + " | Bedrock "
                + (configured ? "enabled" : "disabled") + " | bridge v" + plugin.bedrockTreeBridgeVersion()
                + (connected ? " connected" : " disconnected");
        sender.sendMessage(Component.text(heading, connected && configured ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
        if (!plugin.getConfig().getBoolean("animation.enabled", true)) {
            sender.sendMessage(Component.text("Tree falls are disabled. Enable animation.enabled and reload LumiTimber.",
                    NamedTextColor.YELLOW));
        }
        if (!connected) {
            sender.sendMessage(Component.text("Check the LumiTimber extension in Geyser-Spigot and restart the server.",
                    NamedTextColor.YELLOW));
            return;
        }

        sender.sendMessage(Component.text(supported.size() + " materials | " + states.size() + " active carriers"));
        if (sender instanceof Player player) {
            try {
                boolean bedrock = isBedrockPlayer(player.getUniqueId());
                sender.sendMessage(Component.text(bedrock ? "Geyser recognizes this Bedrock session."
                        : "Geyser has no Bedrock session for this player."));
            } catch (RuntimeException failure) {
                plugin.getLogger().warning("Bedrock session lookup failed: " + failure);
                sender.sendMessage(Component.text("Could not check your Geyser session.", NamedTextColor.YELLOW));
            }
        }
        if (packVersions == null) {
            sender.sendMessage(Component.text("Extension and pack versions unavailable. Update the Geyser extension for details.",
                    NamedTextColor.YELLOW));
            return;
        }
        String prefix = "Extension " + extensionVersion + " | ";
        List<String> packs;
        try {
            packs = packVersions.get();
        } catch (RuntimeException failure) {
            plugin.getLogger().warning("Bedrock pack lookup failed: " + failure);
            sender.sendMessage(Component.text(prefix + "pack list unavailable. Check the server log.", NamedTextColor.YELLOW));
            return;
        }
        if (packs == null) {
            sender.sendMessage(Component.text(prefix + "waiting for Geyser's pack list.", NamedTextColor.YELLOW));
        } else if (packs.isEmpty()) {
            sender.sendMessage(Component.text(prefix + "pack missing. Check plugins/Geyser-Spigot/packs/.", NamedTextColor.RED));
        } else if (!packs.equals(List.of(extensionVersion))) {
            sender.sendMessage(Component.text(prefix + "registered packs " + String.join(", ", packs)
                    + ". Install one matching pack and restart.", NamedTextColor.RED));
        } else {
            sender.sendMessage(Component.text(prefix + "registered pack " + extensionVersion
                    + ". Client acceptance is unverified.", NamedTextColor.GREEN));
        }
    }

    Object[] snapshot(UUID uuid) {
        State state = states.get(uuid);
        return state == null ? null : new Object[]{state.material(), state.axis(), state.transform().clone(), state.tint().clone()};
    }

    boolean isJavaDisplay(UUID uuid) { return javaDisplays.contains(uuid); }
    boolean owns(UUID uuid) { return carriers.containsKey(uuid); }
    boolean isBedrockPlayer(UUID uuid) {
        Predicate<UUID> predicate = bedrockPlayer;
        return updater != null && predicate != null && predicate.test(uuid);
    }

    void update(ArmorStand carrier, Vector3f offset, Quaternionf rotation) {
        if (carrier == null) return;
        State old = states.get(carrier.getUniqueId());
        if (old == null) return;
        Vector3f center = center(offset, rotation);
        Location destination = old.pivot().clone().add(center.x, center.y, center.z);
        if (!destination.getWorld().isChunkLoaded(destination.getBlockX() >> 4, destination.getBlockZ() >> 4)) return;
        carrier.teleport(destination);
        float[] values = orientation(rotation);
        states.put(carrier.getUniqueId(), new State(old.material(), old.axis(), values, old.pivot(), old.tint()));
        BiConsumer<UUID, float[]> callback = updater;
        if (callback != null) {
            try {
                // Resend the captured source RGB as well as orientation. This
                // also corrects a client that initially saw default properties.
                callback.accept(carrier.getUniqueId(), frame(rotation, old.tint()));
            } catch (RuntimeException exception) {
                updater = null;
                plugin.getLogger().warning("Bedrock tree updates disabled after bridge failure: " + exception);
            }
        }
    }

    static float[] transform(Vector3f offset, Quaternionf rotation) {
        // Send the exact server-rotated block center. A client bone convention
        // must never be able to reverse the falling path or damage alignment.
        Vector3f position = rotation.transform(new Vector3f(offset).add(0.5f, 0.5f, 0.5f));
        Vector3f euler = rotation.getEulerAnglesXYZ(new Vector3f());
        float degrees = (float) (180 / Math.PI);
        // Bedrock model coordinates reverse the horizontal axes and use 16 units/block.
        return new float[]{-16 * position.x, 16 * position.y, -16 * position.z,
                -euler.x * degrees, euler.y * degrees, -euler.z * degrees};
    }

    static Vector3f center(Vector3f offset, Quaternionf rotation) {
        return rotation.transform(new Vector3f(offset).add(0.5f, 0.5f, 0.5f));
    }

    private static float[] orientation(Quaternionf rotation) {
        float[] values = transform(new Vector3f(), rotation);
        values[0] = values[1] = values[2] = 0;
        return values;
    }

    static float[] frame(Quaternionf rotation, float[] tint) {
        float[] values = java.util.Arrays.copyOf(orientation(rotation), 9);
        System.arraycopy(tint, 0, values, 6, 3);
        return values;
    }

    void remove(ArmorStand carrier, UUID display) {
        javaDisplays.remove(display);
        if (carrier == null) return;
        states.remove(carrier.getUniqueId());
        carriers.remove(carrier.getUniqueId());
        carrier.remove();
    }

    @Override public void close() {
        packVersions = null;
        extensionVersion = null;
        updater = null;
        bedrockPlayer = null;
        carriers.values().forEach(ArmorStand::remove);
        carriers.clear();
        states.clear();
        javaDisplays.clear();
    }
}
