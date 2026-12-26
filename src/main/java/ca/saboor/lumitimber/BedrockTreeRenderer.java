package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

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
    private boolean viewerLookupFailed;
    private UUID viewerWorld;
    private long viewerTick = Long.MIN_VALUE;
    private final Set<UUID> viewers = new java.util.HashSet<>();

    BedrockTreeRenderer(LumiTimberPlugin plugin) { this.plugin = plugin; }

    void install(BiConsumer<UUID, float[]> updater, Predicate<UUID> bedrockPlayer, Set<String> supported) {
        viewerTick = Long.MIN_VALUE;
        this.supported = Set.copyOf(supported);
        this.bedrockPlayer = bedrockPlayer;
        this.updater = updater;
        plugin.getLogger().info("Bedrock tree renderer connected: " + supported.size() + " materials (biome RGB bridge v3).");
    }

    private boolean enabled() {
        return updater != null && plugin.getConfig().getBoolean("bedrock.enabled", true);
    }

    boolean waitingForViewer(World world) {
        return enabled() && !hasViewer(world);
    }

    private boolean hasViewer(World world) {
        // The spawn loop runs on the Paper thread. Keep only IDs so an idle
        // renderer never holds a disconnected player or an unloaded world.
        long tick = world.getGameTime();
        if (tick != viewerTick || !java.util.Objects.equals(viewerWorld, world.getUID())) {
            viewers.clear();
            boolean failed = false;
            for (Player player : world.getPlayers()) {
                UUID id = player.getUniqueId();
                try {
                    if (isBedrockPlayer(id)) viewers.add(id);
                } catch (RuntimeException exception) {
                    if (!failed && !viewerLookupFailed) {
                        plugin.getLogger().warning("Bedrock viewer lookup failed: " + exception);
                    }
                    failed = true;
                }
            }
            viewerLookupFailed = failed;
            viewerWorld = world.getUID();
            viewerTick = tick;
        }
        return !viewers.isEmpty();
    }

    ArmorStand spawn(Location pivot, Location source, BlockData data, Vector3f offset, UUID display) {
        if (!enabled() || !hasViewer(pivot.getWorld())) return null;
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

    void show(Player player) {
        // A join or world change can happen within a previously cached tick.
        viewerTick = Long.MIN_VALUE;
        if (carriers.isEmpty() || updater == null || !hasViewer(player.getWorld())
                || !viewers.contains(player.getUniqueId())) return;
        carriers.values().forEach(carrier -> show(player, carrier));
    }

    private void show(Player player, ArmorStand carrier) {
        if (viewers.contains(player.getUniqueId()) && player.getWorld().equals(carrier.getWorld())) {
            player.showEntity(plugin, carrier);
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
        updater = null;
        bedrockPlayer = null;
        carriers.values().forEach(ArmorStand::remove);
        carriers.clear();
        states.clear();
        javaDisplays.clear();
    }
}
