package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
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
    private record State(String material, float axis, float[] transform, Location pivot, float[] tint, UUID display) {}
    private final LumiTimberPlugin plugin;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private final Map<UUID, ArmorStand> carriers = new ConcurrentHashMap<>();
    private final Set<UUID> javaDisplays = ConcurrentHashMap.newKeySet();
    // Only the Paper animation thread writes this cache. Published arrays stay immutable.
    private final Quaternionf lastRotation = new Quaternionf();
    private float[] lastOrientation = new float[6];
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
        Vector3f center = center(offset, new Quaternionf());
        Location position = pivot.clone().add(center.x, center.y, center.z);
        ArmorStand carrier = pivot.getWorld().createEntity(position, ArmorStand.class);
        carrier.setVisibleByDefault(false);
        carrier.setMarker(true);
        carrier.setGravity(false);
        carrier.setInvulnerable(true);
        carrier.setPersistent(false);
        carrier.setSilent(true);
        carrier.setBasePlate(false);
        carrier.getPersistentDataContainer().set(new NamespacedKey(plugin, "animation_display"), PersistentDataType.BYTE, (byte) 1);

        UUID id = carrier.getUniqueId();
        states.put(id, new State(material, axis, new float[6], pivot.clone(), tint, display));
        carriers.put(id, carrier);
        javaDisplays.add(display);
        try {
            if (!carrier.spawnAt(position, SpawnReason.CUSTOM)) {
                remove(carrier);
                return null;
            }
            for (Player player : pivot.getWorld().getPlayers()) show(player, carrier);
            return carrier;
        } catch (RuntimeException exception) {
            remove(carrier);
            throw exception;
        }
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
        if (!carrier.isValid()) {
            remove(carrier);
            return;
        }
        try {
            if (!carrier.teleport(destination)) return;
        } catch (RuntimeException exception) {
            remove(carrier);
            plugin.getLogger().warning("Removed failed Bedrock carrier: " + exception);
            return;
        }
        // A teleport event can synchronously end the fall and remove the state.
        State next = new State(old.material(), old.axis(), orientation(rotation), old.pivot(), old.tint(), old.display());
        if (!states.replace(carrier.getUniqueId(), old, next)) return;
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
        Vector3f position = center(offset, rotation);
        Vector3f euler = rotation.getEulerAnglesXYZ(new Vector3f());
        float degrees = (float) (180 / Math.PI);
        // Bedrock model coordinates reverse the horizontal axes and use 16 units/block.
        return new float[]{-16 * position.x, 16 * position.y, -16 * position.z,
                -euler.x * degrees, euler.y * degrees, -euler.z * degrees};
    }

    static Vector3f center(Vector3f offset, Quaternionf rotation) {
        return TimberAnimation.rotateBlockCenter(offset, rotation);
    }

    private float[] orientation(Quaternionf rotation) {
        // A rigid tree has one rotation shared by every carrier in the frame.
        if (!lastRotation.equals(rotation.x, rotation.y, rotation.z, rotation.w)) {
            lastRotation.set(rotation);
            lastOrientation = transform(new Vector3f(), rotation);
            lastOrientation[0] = lastOrientation[1] = lastOrientation[2] = 0;
        }
        return lastOrientation;
    }

    float[] frame(Quaternionf rotation, float[] tint) {
        float[] values = java.util.Arrays.copyOf(orientation(rotation), 9);
        System.arraycopy(tint, 0, values, 6, 3);
        return values;
    }

    void remove(ArmorStand carrier) {
        if (carrier == null) return;
        UUID id = carrier.getUniqueId();
        State state = states.remove(id);
        if (state == null) return;
        javaDisplays.remove(state.display());
        carriers.remove(id);
        try {
            carrier.remove();
        } catch (RuntimeException failure) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not remove Bedrock carrier " + id, failure);
        }
    }

    @Override public void close() {
        updater = null;
        bedrockPlayer = null;
        carriers.values().forEach(this::remove);
        carriers.clear();
        states.clear();
        javaDisplays.clear();
    }
}
