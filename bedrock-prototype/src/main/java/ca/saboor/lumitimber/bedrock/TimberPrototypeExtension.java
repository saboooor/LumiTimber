package ca.saboor.lumitimber.bedrock;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.geysermc.event.PostOrder;
import org.geysermc.event.subscribe.Subscribe;
import org.geysermc.geyser.api.entity.custom.CustomEntityDefinition;
import org.geysermc.geyser.api.entity.data.GeyserEntityDataTypes;
import org.geysermc.geyser.api.event.java.ServerSpawnEntityEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntitiesEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineResourcePacksEvent;
import org.geysermc.geyser.api.extension.Extension;
import org.geysermc.geyser.api.util.Identifier;
import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.connection.GeyserConnection;
import org.geysermc.geyser.api.entity.type.GeyserEntity;
import org.geysermc.geyser.api.entity.property.BatchPropertyUpdater;
import org.geysermc.geyser.api.entity.property.type.GeyserFloatEntityProperty;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntityPropertiesEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserPostInitializeEvent;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.UUID;

/** Geyser-Spigot only: registry lookup never accesses Bukkit world/entity state. */
public final class TimberPrototypeExtension implements Extension {
    private static final UUID PACK_ID = UUID.fromString("12519d74-90aa-470a-a1ce-07c225fcb3bd");
    private volatile List<String> packVersions;
    private CustomEntityDefinition log;
    private boolean warned;
    private long nextFrameWarning;
    private int connectionTick;
    private List<WeakReference<GeyserConnection>> frameConnections;
    private final Map<String, CustomEntityDefinition> treeTypes = new HashMap<>();
    private final Map<String, GeyserFloatEntityProperty[]> treeProperties = new HashMap<>();
    private final Set<String> tintProbes = new java.util.HashSet<>();
    private static final String[] PROPERTY_NAMES = {"px", "py", "pz", "rx", "ry", "rz", "axis", "tint_r", "tint_g", "tint_b"};

    @Subscribe
    public void define(GeyserDefineEntitiesEvent event) {
        log = CustomEntityDefinition.of("lumitimber:prototype_log");
        event.register(log);
        try (var input = getClass().getResourceAsStream("/tree-materials.txt")) {
            if (input == null) throw new IllegalStateException("Missing tree material catalog");
            new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8)).lines().forEach(material -> {
                CustomEntityDefinition type = CustomEntityDefinition.of("lumitimber:" + material);
                treeTypes.put(material, type);
                event.register(type);
            });
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Cannot read tree material catalog", exception);
        }
        try (var input = getClass().getResourceAsStream("/tint-probes.txt")) {
            if (input == null) throw new IllegalStateException("Missing tint probe catalog");
            new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8)).lines().forEach(material -> {
                CustomEntityDefinition type = CustomEntityDefinition.of("lumitimber:" + material);
                tintProbes.add(material);
                treeTypes.put(material, type);
                event.register(type);
            });
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Cannot read tint probe catalog", exception);
        }
        logger().info("Registered lumitimber:prototype_log; waiting for /timber bedrocktest.");
    }

    @Subscribe
    public void properties(GeyserDefineEntityPropertiesEvent event) {
        for (String material : treeTypes.keySet()) {
            GeyserFloatEntityProperty[] properties = new GeyserFloatEntityProperty[PROPERTY_NAMES.length];
            for (int i = 0; i < properties.length; i++) {
                float range = i < 3 ? 8192 : i < 6 ? 180 : i == 6 ? 2 : 1;
                properties[i] = event.registerFloatProperty(Identifier.of("lumitimber:" + material),
                        Identifier.of("lumitimber:" + PROPERTY_NAMES[i]), i >= 6 ? 0 : -range, range, i >= 7 ? 1f : 0f);
            }
            treeProperties.put(material, properties);
        }
    }

    @Subscribe(postOrder = PostOrder.LAST)
    public void packs(GeyserDefineResourcePacksEvent event) {
        packVersions = event.resourcePacks().stream()
                .filter(pack -> PACK_ID.equals(pack.uuid()))
                .map(pack -> pack.manifest().header().version().toString())
                .toList();
    }

    void installPackStatus(Plugin timber) {
        try {
            timber.getClass().getMethod("installBedrockPackStatus", String.class, Supplier.class)
                    .invoke(timber, description().version(), (Supplier<List<String>>) () -> packVersions);
        } catch (NoSuchMethodException ignored) {
            // Older bridge v3 plugins can still render trees.
        } catch (ReflectiveOperationException exception) {
            logger().error("Unable to report Bedrock pack versions: " + exception);
        }
    }

    @Subscribe
    public void ready(GeyserPostInitializeEvent event) {
        Plugin geyser = Bukkit.getPluginManager().getPlugin("Geyser-Spigot");
        if (geyser == null) return;
        Bukkit.getScheduler().runTask(geyser, () -> {
            Plugin timber = Bukkit.getPluginManager().getPlugin("LumiTimber");
            if (timber == null || !timber.isEnabled()) return;
            BiConsumer<UUID, float[]> updater = (uuid, values) ->
                    sendFrame(GeyserApi.api(), Bukkit.getCurrentTick(), uuid, values);
            Predicate<UUID> players = uuid -> GeyserApi.api().connectionByUuid(uuid) != null;
            try {
                if ((int) timber.getClass().getMethod("bedrockTreeBridgeVersion").invoke(timber) != 3) {
                    throw new IllegalStateException("Unsupported LumiTimber biome RGB bridge version");
                }
                timber.getClass().getMethod("installBedrockTreeBridge", BiConsumer.class, Predicate.class, Set.class)
                        .invoke(timber, updater, players, treeTypes.keySet().stream().filter(material -> !tintProbes.contains(material))
                                .collect(java.util.stream.Collectors.toUnmodifiableSet()));
                installPackStatus(timber);
            } catch (ReflectiveOperationException | IllegalStateException exception) {
                logger().error("Cannot connect biome RGB bridge. Replace BOTH LumiTimber and its Geyser extension with the matching build, then restart: " + exception);
            }
        });
    }

    void sendFrame(GeyserApi api, int tick, UUID uuid, float[] values) {
        if (values.length != 9) throw new IllegalArgumentException("Biome RGB frame must contain nine floats");
        // Paper calls once per moving block. Snapshot viewers once per tick without
        // retaining a disconnected session after the last fall.
        if (frameConnections == null || connectionTick != tick) {
            var connections = new ArrayList<WeakReference<GeyserConnection>>();
            for (var connection : api.onlineConnections()) connections.add(new WeakReference<>(connection));
            frameConnections = connections;
            connectionTick = tick;
        }
        for (var viewer : frameConnections) {
            var connection = viewer.get();
            if (connection == null) continue;
            try {
                GeyserEntity entity = connection.entities().byUuid(uuid);
                if (entity == null) continue;
                Identifier id = entity.definition().identifier();
                if (!"lumitimber".equals(id.namespace())) continue;
                GeyserFloatEntityProperty[] properties = treeProperties.get(id.path());
                if (properties != null) {
                    entity.updatePropertiesBatched(batch -> applyFrame(batch, properties, values), false);
                }
            } catch (RuntimeException failure) {
                // The session can disappear between enumeration and the property update.
                long now = System.currentTimeMillis();
                if (now >= nextFrameWarning) {
                    nextFrameWarning = now + 30_000;
                    logger().warning("Could not update a Bedrock tree viewer: " + failure);
                }
            }
        }
    }

    static void applyFrame(BatchPropertyUpdater batch, GeyserFloatEntityProperty[] properties, float[] values) {
        // Translation stays zero after spawn. Paper moves the carrier itself.
        for (int i = 0; i < 3; i++) {
            batch.update(properties[3 + i], values[3 + i]);
            batch.update(properties[7 + i], values[6 + i]);
        }
    }

    private static void apply(GeyserEntity entity, GeyserFloatEntityProperty[] properties, float[] values, float axis, float[] tint) {
        entity.updatePropertiesBatched(batch -> {
            for (int i = 0; i < 6; i++) batch.update(properties[i], values[i]);
            batch.update(properties[6], axis);
            for (int i = 0; i < 3; i++) batch.update(properties[7 + i], tint[i]);
        }, false);
    }

    @Subscribe
    public void spawn(ServerSpawnEntityEvent event) {
        boolean carrier = event.entityType().is(Identifier.of("minecraft:armor_stand"));
        boolean display = event.entityType().is(Identifier.of("minecraft:block_display"));
        if (!carrier && !display) return;
        Plugin plugin = Bukkit.getPluginManager().getPlugin("LumiTimber");
        if (plugin == null || !plugin.isEnabled()) return;
        try {
            if (display && (boolean) plugin.getClass().getMethod("isBedrockTreeDisplay", UUID.class).invoke(plugin, event.uuid())) {
                event.definition(null);
                return;
            }
            if (carrier) {
                Object[] treeState = (Object[]) plugin.getClass().getMethod("bedrockTreeSnapshot", UUID.class).invoke(plugin, event.uuid());
                Object[] state = treeState != null ? treeState :
                        (Object[]) plugin.getClass().getMethod("bedrockTintProbeSnapshot", UUID.class).invoke(plugin, event.uuid());
                if (state != null) {
                    String material = (String) state[0];
                    java.lang.reflect.Method acknowledge = treeState == null ?
                            plugin.getClass().getMethod("acknowledgeBedrockTintProbe", UUID.class) : null;
                    event.definition(treeTypes.get(material));
                    event.preSpawnConsumer(entity -> {
                        entity.override(GeyserEntityDataTypes.SCALE, 1f);
                        entity.override(GeyserEntityDataTypes.VERTICAL_OFFSET, 0f);
                        entity.override(GeyserEntityDataTypes.HITBOXES, List.of());
                        float[] tint = (float[]) state[3];
                        if (material.equals("tint_probe_v29_dye")) {
                            entity.override(GeyserEntityDataTypes.COLOR, (byte) 13);
                        } else if (!tintProbes.contains(material) || material.equals("tint_probe_v29_biome")) {
                            int rgb = FoliageColor.pack(tint);
                            if (rgb != FoliageColor.UNTINTED) {
                                // Actor color multiplies the leaf texture even if the client ignores the overlay.
                                entity.override(GeyserEntityDataTypes.COLOR, (byte) 13);
                                entity.override(GeyserEntityDataTypes.VARIANT, rgb);
                            }
                        }
                        apply(entity, treeProperties.get(material), (float[]) state[2], (Float) state[1], tint);
                        if (acknowledge != null) {
                            try {
                                acknowledge.invoke(plugin, event.uuid());
                                logger().info("Tint diagnostic " + material + ": queued RGB " + java.util.Arrays.toString((float[]) state[3]));
                            } catch (ReflectiveOperationException exception) {
                                logger().error("Could not acknowledge tint probe: " + exception);
                            }
                        }
                    });
                    return;
                }
            }
            // Reflection avoids sharing implementation classes across plugin class loaders.
            boolean prototype = (boolean) plugin.getClass()
                    .getMethod("isBedrockPrototype", UUID.class).invoke(plugin, event.uuid());
            if (!prototype) return;
            if (display) {
                event.definition(null); // Java-only companion; the armor stand carries the Bedrock model.
                return;
            }
            logger().info("Received LumiTimber armor-stand carrier " + event.uuid());
            event.definition(log);
            event.preSpawnConsumer(entity -> {
                entity.override(GeyserEntityDataTypes.SCALE, 1f);
                entity.override(GeyserEntityDataTypes.VERTICAL_OFFSET, 0f);
                entity.override(GeyserEntityDataTypes.HITBOXES, List.of());
            });
            plugin.getClass().getMethod("acknowledgeBedrockPrototype", UUID.class).invoke(plugin, event.uuid());
            logger().info("Mapped LumiTimber test cube " + event.uuid() + " to lumitimber:prototype_log.");
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException exception) {
            if (!warned) {
                warned = true;
                logger().error("LumiTimber prototype bridge failed: " + exception.getMessage());
            }
        }
    }
}
