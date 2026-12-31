package ca.saboor.lumitimber;

import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;
import java.util.logging.Level;

/**
 * Animated tree felling using modern Minecraft Display Entities (BlockDisplay).
 * Tilts the entire tree as a single unified rigid body around the stump cut hinge
 * with client-side interpolation for 60+ FPS motion without server tick lag.
 */
final class TimberAnimation implements AutoCloseable {

    record Piece(Location source, BlockData data, List<ItemStack> drops, boolean isLog, Integer previewTint) {
        Piece(Location source, BlockData data, List<ItemStack> drops, boolean isLog) {
            this(source, data, drops, isLog, null);
        }
    }

    private static final class DisplayPiece {
        final BlockDisplay display;
        final Vector3f initialOffset;
        final Piece piece;
        ArmorStand bedrockCarrier;

        DisplayPiece(BlockDisplay display, Vector3f initialOffset, Piece piece) {
            this.display = display;
            this.initialOffset = initialOffset;
            this.piece = piece;
        }
    }

    private record FallBase(Location stump, Location pivot) {
        boolean uses(Chunk chunk) {
            return stump.getWorld().equals(chunk.getWorld()) && usesChunk(pivot, stump, chunk.getX(), chunk.getZ());
        }

        Location dropSite(Location target) {
            if (canDropAt(target)) return target;
            if (target != stump && canDropAt(stump)) return stump;
            // A wide tree's leading base log can still be loaded across the chunk border.
            if (pivot == stump || !canDropAt(pivot)) return null;
            return pivot.toBlockLocation().add(0.5, 0, 0.5);
        }
    }

    // Entity spawn listeners can unload either chunk or start another fall before registration.
    private static final class StartingFall {
        final FallBase base;
        final List<Piece> pieces;
        final List<DisplayPiece> displays;
        Vector3f highestTrunkOffset;
        boolean unloaded;

        StartingFall(FallBase base, List<Piece> pieces) {
            this.base = base;
            this.pieces = pieces;
            this.displays = new ArrayList<>(pieces.size());
        }
    }

    private final class ActiveTreeFall {
        final UUID id = UUID.randomUUID();
        final World world;
        final Location pivot;
        final FallBase base;
        final Vector fallDir;
        final Vector3f rotationAxis;
        final List<DisplayPiece> pieces;
        final Vector3f highestTrunkOffset;
        final Player player;
        final Settings settings;
        final int chainDepth;
        final Runnable onComplete;
        final int totalDurationTicks;
        final float maxAngleRad;
        int ageTicks = 0;
        boolean finished = false;
        boolean waitingForViewer;

        // Bounce/rebound state
        boolean impactTriggered = false;
        int bounceTicks = 0;
        float impactAngleRad = 0.0f;

        ActiveTreeFall(StartingFall start, Vector fallDir, Vector3f rotationAxis,
                       Player player, Settings settings, int chainDepth, Runnable onComplete) {
            this.base = start.base;
            this.pivot = base.pivot;
            this.world = pivot.getWorld();
            this.fallDir = fallDir;
            this.rotationAxis = rotationAxis;
            this.pieces = start.displays;
            this.highestTrunkOffset = start.highestTrunkOffset;
            this.player = player;
            this.settings = settings;
            this.chainDepth = chainDepth;
            this.onComplete = onComplete;
            this.totalDurationTicks = Math.max(10, settings.animationDurationTicks());
            float limit = (float) Math.toRadians(88);
            try {
                if (!closed && !start.unloaded && plugin.canopyContactEnabled()) {
                    for (DisplayPiece piece : pieces) {
                        if (piece.piece.data() instanceof Leaves) {
                            limit = CanopyContact.limit(pivot, fallDir, piece.initialOffset, limit);
                        }
                    }
                }
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.WARNING, "Could not check canopy contact", failure);
            }
            this.maxAngleRad = limit;
        }

        void tick() {
            if (finished) return;

            // Handle rebound bounce phase after ground impact
            if (impactTriggered) {
                bounceTicks += 1;
                // Rebound arc: brief slight rebound upwards (~4.5 degrees) then settle back down
                float bounceAngleOffset = (float) Math.toRadians(4.5);
                float currentAngle;
                if (bounceTicks <= 2) {
                    // Ticks 0..2: bounce up
                    float fraction = (float) bounceTicks / 2.0f;
                    currentAngle = impactAngleRad - (bounceAngleOffset * fraction);
                } else if (bounceTicks <= 4) {
                    // Ticks 2..4: settle back down
                    float fraction = (float) (bounceTicks - 2) / 2.0f;
                    currentAngle = (impactAngleRad - bounceAngleOffset) + (bounceAngleOffset * fraction);
                } else {
                    currentAngle = impactAngleRad;
                }
                currentAngle = Math.max(0.0f, currentAngle);

                Quaternionf currentQ = new Quaternionf().setAngleAxis(
                        currentAngle, rotationAxis.x, rotationAxis.y, rotationAxis.z
                );

                if (bounceTicks >= 6) {
                    finishFall(this, currentQ);
                    return;
                }

                applyTransform(currentQ);
                return;
            }

            ageTicks += 1;

            // Wood creaking and strain sounds as the tree bends and tilts under gravity
            if (settings.sounds()) {
                // Initial strain and creak as the hinge snaps and leans (around 15-25% through the fall)
                if (ageTicks >= totalDurationTicks * 0.18 && ageTicks < totalDurationTicks * 0.18 + 2) {
                    world.playSound(pivot, Sound.ENTITY_CREAKING_SWAY, SoundCategory.BLOCKS, 1.3f, 0.85f);
                    world.playSound(pivot, Sound.BLOCK_WOOD_BREAK, SoundCategory.BLOCKS, 0.9f, 0.75f);
                }
                // Secondary groaning creak as momentum builds (around 45-55% through the fall)
                if (ageTicks >= totalDurationTicks * 0.48 && ageTicks < totalDurationTicks * 0.48 + 2) {
                    world.playSound(pivot, Sound.ENTITY_CREAKING_SWAY, SoundCategory.BLOCKS, 1.5f, 0.7f);
                    world.playSound(pivot, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, SoundCategory.BLOCKS, 0.8f, 0.7f);
                    world.playSound(pivot, Sound.BLOCK_GRASS_STEP, SoundCategory.BLOCKS, 1.2f, 0.7f);
                    world.playSound(pivot, Sound.ITEM_ARMOR_EQUIP_ELYTRA, SoundCategory.BLOCKS, 0.8f, 0.5f);
                }
                // Final tearing rush right before impact (around 75-85% through the fall)
                if (ageTicks >= totalDurationTicks * 0.78 && ageTicks < totalDurationTicks * 0.78 + 2) {
                    world.playSound(pivot, Sound.ENTITY_CREAKING_TWITCH, SoundCategory.BLOCKS, 1.4f, 0.65f);
                    world.playSound(pivot, Sound.BLOCK_CHERRY_WOOD_BREAK, SoundCategory.BLOCKS, 1.1f, 0.55f);
                }
            }

            float progress = Math.min(1.0f, (float) ageTicks / (float) totalDurationTicks);
            // Natural gravitational acceleration: angular acceleration tau ~ sin(theta) -> theta ~ t^2.2
            float eased = (float) Math.pow(progress, 2.2);
            float currentAngle = maxAngleRad * eased;

            Quaternionf currentQ = new Quaternionf().setAngleAxis(
                    currentAngle, rotationAxis.x, rotationAxis.y, rotationAxis.z
            );

            // Check for terrain contact using the top of the trunk once partially fallen
            boolean terrainHit = false;
            if (highestTrunkOffset != null && ageTicks >= (int) (totalDurationTicks * 0.6)) {
                Vector3f topRotated = rotateBlockCenter(highestTrunkOffset, currentQ);
                double worldX = pivot.getX() + topRotated.x;
                double worldY = pivot.getY() + topRotated.y;
                double worldZ = pivot.getZ() + topRotated.z;

                int chunkX = ((int) Math.floor(worldX)) >> 4;
                int chunkZ = ((int) Math.floor(worldZ)) >> 4;
                if (world.isChunkLoaded(chunkX, chunkZ)) {
                    int groundY = world.getHighestBlockYAt((int) Math.floor(worldX), (int) Math.floor(worldZ));
                    if (worldY <= groundY + 0.8) {
                        terrainHit = true;
                    }
                }
            }

            if (terrainHit || ageTicks >= totalDurationTicks) {
                triggerImpact(currentQ, currentAngle);
                return;
            }

            applyTransform(currentQ);
        }

        private void triggerImpact(Quaternionf impactQ, float currentAngle) {
            applyTransform(impactQ);
            if (finished) return; // A carrier teleport can unload the fall or disable the plugin.
            applyImpactEffects();
            applyImpactDamage(impactQ);
            if (finished) return;
            applyDominoImpact(impactQ);

            if (settings.animationBounce()) {
                this.impactTriggered = true;
                this.impactAngleRad = currentAngle;
                this.bounceTicks = 0;
            } else {
                finishFall(this, impactQ);
            }
        }

        private void applyDominoImpact(Quaternionf finalQ) {
            if (!settings.domino() || chainDepth >= settings.maxDominoChain()) return;

            int minY = world.getMinHeight();
            int maxY = world.getMaxHeight();
            DominoSearch search = new DominoSearch(settings.trees(), p -> {
                if (p.y() < minY || p.y() >= maxY || !world.isChunkLoaded(p.x() >> 4, p.z() >> 4)) {
                    return null;
                }
                return world.getBlockAt(p.x(), p.y(), p.z()).getType().name();
            });

            for (DisplayPiece dp : pieces) {
                Vector3f rotatedCenter = rotateBlockCenter(dp.initialOffset, finalQ);
                int bx = (int) Math.floor(pivot.getX() + rotatedCenter.x);
                int by = (int) Math.floor(pivot.getY() + rotatedCenter.y);
                int bz = (int) Math.floor(pivot.getZ() + rotatedCenter.z);

                if (!world.isChunkLoaded(bx >> 4, bz >> 4)) continue;
                search.checkPiece(bx, by, bz);
            }

            TreeDetector.Pos hit = search.closest(pivot.getX(), pivot.getY(), pivot.getZ());
            if (hit != null) {
                plugin.tryDominoFell(world.getBlockAt(hit.x(), hit.y(), hit.z()), fallDir, player, chainDepth);
            }
        }

        private void applyTransform(Quaternionf q) {
            BedrockTreeRenderer renderer = plugin.bedrockTrees();
            boolean attach = waitingForViewer && !renderer.waitingForViewer(world);
            if (attach) waitingForViewer = false;
            Vector3f scaleOne = new Vector3f(1.0f, 1.0f, 1.0f);
            Quaternionf identity = new Quaternionf();

            for (DisplayPiece dp : pieces) {
                if (finished) return;
                if (!dp.display.isValid()) continue;
                Vector3f translation = q.transform(dp.initialOffset, new Vector3f());
                Transformation transform = new Transformation(translation, q, scaleOne, identity);
                dp.display.setInterpolationDelay(0);
                dp.display.setTransformation(transform);
                if (attach && dp.bedrockCarrier == null) {
                    attachCarrier(renderer, dp, q);
                }
                if (!finished && dp.bedrockCarrier != null) renderer.update(dp.bedrockCarrier, dp.initialOffset, q);
            }
        }

        private void attachCarrier(BedrockTreeRenderer renderer, DisplayPiece dp, Quaternionf q) {
            // A late viewer should see the current position, even on the first packet.
            Vector3f center = BedrockTreeRenderer.center(dp.initialOffset, q);
            try {
                dp.bedrockCarrier = renderer.spawn(pivot, dp.piece,
                        center.sub(0.5f, 0.5f, 0.5f), dp.display.getUniqueId());
                if (finished) renderer.remove(dp.bedrockCarrier);
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("Failed to attach late Bedrock carrier: " + exception);
            }
        }

        private void applyImpactEffects() {
            if (settings.sounds()) {
                // Loud and deep multi-layered wood crash
                // 1. Deep heavy body thud / bass impact
                world.playSound(pivot, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, SoundCategory.BLOCKS, 2.0f, 0.55f);
                world.playSound(pivot, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.BLOCKS, 0.7f, 0.6f);
                // 2. Loud splintering and cracking wood at low pitch
                world.playSound(pivot, Sound.BLOCK_WOOD_FALL, SoundCategory.BLOCKS, 2.5f, 0.5f);
                world.playSound(pivot, Sound.BLOCK_WOOD_BREAK, SoundCategory.BLOCKS, 2.0f, 0.6f);
                world.playSound(pivot, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, SoundCategory.BLOCKS, 1.4f, 0.65f);
                // 3. Foliage and ground displacement crash
                world.playSound(pivot, Sound.BLOCK_GRASS_BREAK, SoundCategory.BLOCKS, 1.6f, 0.6f);
                if (settings.animationBounce()) {
                    world.playSound(pivot, Sound.ENTITY_IRON_GOLEM_DAMAGE, SoundCategory.BLOCKS, 0.8f, 1.3f);
                }
            }

            if (settings.particles()) {
                world.spawnParticle(Particle.POOF, pivot.clone().add(0, 0.3, 0), 24, 0.8, 0.3, 0.8, 0.08);
            }
        }

        private void applyImpactDamage(Quaternionf finalQ) {
            if (!settings.damagePlayers()) return;

            ImpactTargets targets = new ImpactTargets(world);
            if (targets.complete()) return;
            for (DisplayPiece dp : pieces) {
                Vector3f rotatedCenter = rotateBlockCenter(dp.initialOffset, finalQ);
                Location loc = new Location(
                        world,
                        pivot.getX() + rotatedCenter.x,
                        pivot.getY() + rotatedCenter.y,
                        pivot.getZ() + rotatedCenter.z
                );
                targets.check(loc);
                if (targets.complete()) break;
            }

            Vector knockback = fallDir.clone().normalize().multiply(0.8).setY(0.35);
            for (Player victim : targets.hits()) {
                if (finished) return;
                try {
                    hitPlayer(victim, knockback);
                } catch (RuntimeException failure) {
                    plugin.getLogger().log(Level.WARNING, "Could not apply timber impact to a player", failure);
                }
            }
        }

        private void hitPlayer(Player victim, Vector knockback) {
            if (!ImpactTargets.canHit(victim, world)) return;
            victim.damage(settings.damageAmount());
            // Damage listeners can teleport players or change their game mode.
            if (finished || !ImpactTargets.canHit(victim, world)) return;
            victim.setVelocity(victim.getVelocity().add(knockback));
            victim.sendActionBar(net.kyori.adventure.text.Component.text(
                    "Crushed by a falling tree!",
                    net.kyori.adventure.text.format.NamedTextColor.RED
            ));
            if (settings.sounds()) {
                world.playSound(victim.getLocation(), Sound.ENTITY_PLAYER_HURT, SoundCategory.PLAYERS, 1.0f, 0.9f);
            }
        }
    }

    private final LumiTimberPlugin plugin;
    private final NamespacedKey tag;
    private final Map<UUID, ActiveTreeFall> active = new LinkedHashMap<>();
    private final List<StartingFall> starting = new ArrayList<>();
    private final BukkitTask ticker;
    private boolean closed;

    TimberAnimation(LumiTimberPlugin plugin) {
        this.plugin = plugin;
        this.tag = new NamespacedKey(plugin, "animation_display");
        this.ticker = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    private void playStartEffects(World world, Location pivot, Settings settings, List<Piece> pieces) {
        // Initial wood crack / break sound and strain particles at the cut hinge
        if (settings.sounds()) {
            world.playSound(pivot, Sound.BLOCK_WOOD_BREAK, SoundCategory.BLOCKS, 1.4f, 0.65f);
            world.playSound(pivot, Sound.BLOCK_CHERRY_WOOD_BREAK, SoundCategory.BLOCKS, 1.2f, 0.55f);
            world.playSound(pivot, Sound.ENTITY_CREAKING_SWAY, SoundCategory.BLOCKS, 1.2f, 0.8f);
        }
        if (settings.particles() && !pieces.isEmpty()) {
            world.spawnParticle(Particle.BLOCK, pivot.clone().add(0, 0.5, 0), 24, 0.3, 0.3, 0.3, pieces.getFirst().data());
        }
    }

    void play(List<Piece> pieces, Location origin, Vector direction, Player player, Settings settings, int chainDepth, Runnable onComplete) {
        World world = origin.getWorld();
        Location stump = origin.toBlockLocation().add(0.5, 0, 0.5);

        if (closed || world == null || !settings.animated() || pieces.isEmpty() || totalActiveBlocks() + pieces.size() > settings.maxEntities()) {
            if (!closed && world != null && settings.sounds() && !pieces.isEmpty()) {
                try {
                    var sg = pieces.getFirst().data().getSoundGroup();
                    world.playSound(origin, sg.getBreakSound(), SoundCategory.BLOCKS, 1.0f, 1.0f);
                } catch (RuntimeException failure) {
                    plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not play timber break sound", failure);
                }
            }
            // Immediate drop without animation
            var base = new FallBase(stump, stump);
            for (Piece piece : pieces) {
                dropLoot(piece.drops(), piece.source(), base, player, settings);
            }
            complete(onComplete);
            return;
        }

        Location pivot = stump.clone();

        // Fall direction
        Vector fallDir = direction != null ? direction.clone().setY(0) : new Vector(1, 0, 0);
        if (fallDir.lengthSquared() < 0.0001) {
            fallDir = new Vector(1, 0, 0);
        }
        fallDir.normalize();

        // Only roll fall towards player on initial chop (chainDepth == 0)
        boolean fallsTowards = chainDepth == 0 && Math.random() < settings.fallTowardsPlayerChance();
        if (fallsTowards) fallDir.multiply(-1.0);

        pivot.add(hingeOffset(stump, fallDir, pieces));

        // Rotation axis: perpendicular to up-vector and fall direction: axis = (0, 1, 0) x (dx, 0, dz) = (dz, 0, -dx)
        Vector3f rotationAxis = new Vector3f((float) fallDir.getZ(), 0.0f, (float) -fallDir.getX()).normalize();

        StartingFall start = new StartingFall(new FallBase(stump, pivot), pieces);
        ActiveTreeFall fall;
        starting.add(start);
        try {
            spawnDisplays(start, player, settings);
            fall = start.displays.isEmpty() ? null
                    : new ActiveTreeFall(start, fallDir, rotationAxis, player, settings, chainDepth, onComplete);
        } finally {
            starting.remove(start);
        }
        if (fall == null) {
            complete(onComplete);
            return;
        }
        if (closed || start.unloaded) {
            finishFall(fall, new Quaternionf());
            return;
        }
        active.put(fall.id, fall);
        try {
            if (fallsTowards && settings.sounds()) {
                world.playSound(stump, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, SoundCategory.BLOCKS, 1.0f, 1.3f);
            }
            playStartEffects(world, pivot, settings, pieces);
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not play tree start effects", failure);
        }
        try {
            fall.waitingForViewer = plugin.bedrockTrees().waitingForViewer(world);
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not check for late Bedrock viewers", failure);
        }
    }

    private void spawnDisplays(StartingFall start, Player player, Settings settings) {
        Location pivot = start.base.pivot;
        World world = pivot.getWorld();
        try {
            if (!pivot.isChunkLoaded() || !start.base.stump.isChunkLoaded()) start.unloaded = true;
        } catch (RuntimeException failure) {
            start.unloaded = true;
            plugin.getLogger().log(Level.WARNING, "Could not check timber chunks before spawning displays", failure);
        }

        // Identity transformation for initial frame (theta = 0)
        Vector3f scaleOne = new Vector3f(1.0f, 1.0f, 1.0f);
        Quaternionf rotIdentity = new Quaternionf();

        int maxTrunkY = Integer.MIN_VALUE;

        for (Piece piece : start.pieces) {
            if (closed || start.unloaded) {
                dropLoot(piece.drops(), piece.source(), start.base, player, settings);
                continue;
            }
            float rx = (float) (piece.source().getBlockX() - pivot.getX());
            float ry = (float) (piece.source().getBlockY() - pivot.getY());
            float rz = (float) (piece.source().getBlockZ() - pivot.getZ());
            Vector3f offset = new Vector3f(rx, ry, rz);

            if (piece.isLog() && piece.source().getBlockY() > maxTrunkY) {
                maxTrunkY = piece.source().getBlockY();
                start.highestTrunkOffset = offset;
            }

            ArmorStand[] carrier = new ArmorStand[1];
            try {
                BlockDisplay display = world.spawn(pivot, BlockDisplay.class, d -> {
                    d.setBlock(piece.data());
                    d.setBillboard(Display.Billboard.FIXED);
                    d.setPersistent(false);
                    d.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
                    d.setDisplayWidth(32.0f);
                    d.setDisplayHeight(32.0f);
                    d.setViewRange(1.5f);
                    d.setShadowRadius(0.0f);
                    d.setInterpolationDuration(1);
                    d.setTransformation(new Transformation(offset, rotIdentity, scaleOne, rotIdentity));
                    // Register the companion before Paper sends the display spawn to Geyser.
                    try {
                        carrier[0] = plugin.bedrockTrees().spawn(pivot, piece, offset, d.getUniqueId());
                    } catch (RuntimeException e) {
                        plugin.getLogger().warning("Failed to spawn Bedrock timber carrier: " + e.getMessage());
                    }
                });
                if (!display.isValid()) throw new IllegalStateException("Display spawn was cancelled");
                DisplayPiece displayed = new DisplayPiece(display, offset, piece);
                displayed.bedrockCarrier = carrier[0];
                start.displays.add(displayed);
            } catch (RuntimeException e) {
                plugin.bedrockTrees().remove(carrier[0]);
                plugin.getLogger().warning("Failed to spawn BlockDisplay for timber piece: " + e.getMessage());
                dropLoot(piece.drops(), piece.source(), start.base, player, settings);
            }
        }
    }

    static Vector awayFrom(Location cut, Location player) {
        return new Vector(cut.getBlockX() + 0.5 - player.getX(), 0, cut.getBlockZ() + 0.5 - player.getZ());
    }

    static Vector3f rotateBlockCenter(Vector3f corner, Quaternionf rotation) {
        // The half-block offset rotates with the block, including on diagonal falls.
        return rotation.transform(new Vector3f(corner).add(0.5f, 0.5f, 0.5f));
    }

    private void tick() {
        for (ActiveTreeFall fall : List.copyOf(active.values())) {
            try {
                fall.tick();
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.WARNING, "Stopping failed tree animation " + fall.id, failure);
                // Never replay an interrupted impact. Settle only this fall.
                fall.impactTriggered = true;
                finishFall(fall, new Quaternionf());
            }
        }
    }

    static Vector hingeOffset(Location stump, Vector direction, List<Piece> pieces) {
        // Pivot around the supporting edge of the cut face. For a 2x2 trunk,
        // choose the adjacent base log furthest along the final fall direction.
        int frontX = 0, frontZ = 0;
        double best = 0;
        for (Piece piece : pieces) {
            Location source = piece.source();
            if (!piece.isLog() || source.getBlockY() != stump.getBlockY()) continue;
            int dx = source.getBlockX() - stump.getBlockX();
            int dz = source.getBlockZ() - stump.getBlockZ();
            if (Math.abs(dx) > 1 || Math.abs(dz) > 1) continue;
            double projection = dx * direction.getX() + dz * direction.getZ();
            if (projection > best) {
                best = projection;
                frontX = dx;
                frontZ = dz;
            }
        }
        // Stay inside the loaded base block when its edge lies on a chunk border.
        return new Vector(frontX + edge(direction.getX()), 0, frontZ + edge(direction.getZ()));
    }

    private static double edge(double component) {
        return Math.abs(component) < 1e-7 ? 0 : Math.copySign(0.5 - 1e-6, component);
    }

    private void finishFall(ActiveTreeFall fall, Quaternionf finalQ) {
        if (fall.finished) return;
        fall.finished = true;
        active.remove(fall.id);

        World world = fall.world;

        // Only triggerImpact handles collisions. Unload and shutdown can also finish a fall.
        for (DisplayPiece dp : fall.pieces) {
            boolean particles = dp.piece.isLog() && fall.settings.particles();
            Location dropLoc = fall.base.stump;
            if ((particles || !dp.piece.drops().isEmpty()) && fall.settings.realisticDrops()) {
                Vector3f center = rotateBlockCenter(dp.initialOffset, finalQ);
                Location landing = fall.pivot.clone().add(center.x, center.y, center.z);
                int x = landing.getBlockX(), z = landing.getBlockZ();
                try {
                    if (world.isChunkLoaded(x >> 4, z >> 4)) {
                        // The height map returns the occupied block, so its top face is one block higher.
                        landing.setY(Math.max(landing.getY(), world.getHighestBlockYAt(x, z) + 1.0));
                        dropLoc = landing;
                    }
                } catch (RuntimeException failure) {
                    plugin.getLogger().log(Level.WARNING, "Could not resolve timber landing, using the stump", failure);
                }
            }

            if (particles) {
                try {
                    world.spawnParticle(Particle.BLOCK, dropLoc, 8, 0.2, 0.2, 0.2, dp.piece.data());
                } catch (RuntimeException failure) {
                    plugin.getLogger().log(Level.WARNING, "Could not play timber landing particles", failure);
                }
            }

            dropLoot(dp.piece.drops(), dropLoc, fall.base, fall.player, fall.settings);
            try {
                dp.display.remove();
            } catch (RuntimeException failure) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not remove timber display", failure);
            }
            plugin.bedrockTrees().remove(dp.bedrockCarrier);
        }

        complete(fall.onComplete);
    }

    private void complete(Runnable callback) {
        if (callback == null) return;
        try {
            callback.run();
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING, "Tree completion callback failed", failure);
        }
    }

    private void dropLoot(List<ItemStack> drops, Location target, FallBase base, Player player, Settings settings) {
        if (drops == null || drops.isEmpty()) return;
        Location loc = settings.realisticDrops() || base.stump.getWorld() == null ? target : base.stump;
        for (ItemStack item : drops) {
            deliverItem(item, loc, base, player, settings);
        }
    }

    private static boolean canDropAt(Location loc) {
        World world = loc.getWorld();
        return world != null && loc.getY() >= world.getMinHeight()
                && world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4);
    }

    private void deliverItem(ItemStack item, Location loc, FallBase base, Player player, Settings settings) {
        try {
            if (settings.addItemsToInventory() && player != null && player.isOnline()) {
                var leftover = player.getInventory().addItem(item);
                for (ItemStack overflow : leftover.values()) {
                    Location feet = player.getLocation();
                    feet.getWorld().dropItemNaturally(feet, overflow);
                }
                return;
            }
            // A previous item spawn can unload the target chunk between stacks.
            Location site = base.dropSite(loc);
            if (site != null) site.getWorld().dropItemNaturally(site, item);
        } catch (RuntimeException failure) {
            // This stack may have been partly delivered. Continue with the next one.
            plugin.getLogger().log(Level.WARNING, "Could not deliver timber drop at " + loc, failure);
        }
    }

    int totalActiveBlocks() {
        int sum = 0;
        for (StartingFall start : starting) sum += start.pieces.size();
        for (ActiveTreeFall fall : active.values()) {
            sum += fall.pieces.size();
        }
        return sum;
    }

    boolean owns(Entity entity) {
        return entity.getPersistentDataContainer().has(tag, PersistentDataType.BYTE);
    }

    static boolean usesChunk(Location pivot, Location stump, int x, int z) {
        // A wide trunk can hinge across a chunk border from its fallback drop site.
        return ((pivot.getBlockX() >> 4) == x && (pivot.getBlockZ() >> 4) == z)
                || ((stump.getBlockX() >> 4) == x && (stump.getBlockZ() >> 4) == z);
    }

    void unload(Chunk chunk) {
        for (StartingFall start : starting) {
            if (start.base.uses(chunk)) start.unloaded = true;
        }
        for (ActiveTreeFall fall : List.copyOf(active.values())) {
            if (fall.base.uses(chunk)) {
                Quaternionf q = new Quaternionf().setAngleAxis(fall.maxAngleRad, fall.rotationAxis.x, fall.rotationAxis.y, fall.rotationAxis.z);
                finishFall(fall, q);
            }
        }
    }

    void clean(Chunk chunk) {
        // getEntities can force entity data to load. The later EntitiesLoadEvent
        // supplies that list directly when it becomes available.
        if (chunk.isEntitiesLoaded()) clean(Arrays.asList(chunk.getEntities()));
    }

    void clean(Iterable<Entity> entities) {
        for (Entity entity : entities) {
            if (!(entity instanceof BlockDisplay || entity instanceof ArmorStand) || !owns(entity)) continue;
            UUID id = entity.getUniqueId();
            if (entity instanceof ArmorStand ? plugin.bedrockTrees().owns(id) : activeDisplay(id)) continue;
            try {
                entity.remove();
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.WARNING, "Could not remove stale timber entity " + id, failure);
            }
        }
    }

    private boolean activeDisplay(UUID id) {
        for (ActiveTreeFall fall : active.values()) {
            for (DisplayPiece piece : fall.pieces) {
                if (piece.display.getUniqueId().equals(id)) return true;
            }
        }
        return false;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        ticker.cancel();
        for (ActiveTreeFall fall : List.copyOf(active.values())) {
            Quaternionf q = new Quaternionf().setAngleAxis(fall.maxAngleRad, fall.rotationAxis.x, fall.rotationAxis.y, fall.rotationAxis.z);
            finishFall(fall, q);
        }
        active.clear();
    }
}

