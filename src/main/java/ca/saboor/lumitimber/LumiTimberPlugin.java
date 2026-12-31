package ca.saboor.lumitimber;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.block.data.type.MangrovePropagule;
import org.bukkit.command.*;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.world.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.util.*;
import java.util.logging.Level;

public final class LumiTimberPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final List<String> PLAYER_ACTIONS = List.of("toggle", "on", "off", "status");
    private static final TreeDetector DETECTOR = new TreeDetector();
    private Settings settings;
    private Map<String, List<TreeDetector.Definition>> treesByLog;
    private Set<String> leafMaterials;
    private FileConfiguration activeConfig;
    private PlacedBlocks placed;
    private TimberAnimation animation;
    private volatile BedrockPrototype bedrockPrototype;
    private final BedrockTreeRenderer bedrockTrees = new BedrockTreeRenderer(this);
    private final BedrockTintDiagnostic bedrockTint = new BedrockTintDiagnostic(this);
    private NamespacedKey toggleKey;
    private NamespacedKey lastChopKey;
    private SaplingProtection protectedSaplings;
    private TreeProtection protection;

    @Override
    public FileConfiguration getConfig() {
        if (activeConfig == null) reloadConfig();
        return activeConfig;
    }

    private YamlConfiguration readConfig() {
        // Paper's loadConfiguration logs malformed YAML and returns an empty
        // configuration. Parse strictly and publish only a fully validated file.
        YamlConfiguration candidate = new YamlConfiguration();
        try (Reader defaults = getTextResource("config.yml")) {
            candidate.load(new File(getDataFolder(), "config.yml"));
            if (defaults != null) {
                YamlConfiguration bundled = new YamlConfiguration();
                bundled.load(defaults);
                candidate.setDefaults(bundled);
            }
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalArgumentException("Cannot load config.yml. " + e.getMessage(), e);
        }

        return candidate;
    }

    @Override
    public void reloadConfig() {
        YamlConfiguration candidate = readConfig();
        Settings next = Settings.load(candidate);
        Map<String, List<TreeDetector.Definition>> byLog = new HashMap<>();
        Set<String> leaves = new HashSet<>();
        for (var tree : next.trees()) {
            for (String log : tree.logs()) byLog.computeIfAbsent(log, ignored -> new ArrayList<>()).add(tree);
            leaves.addAll(tree.leaves());
        }
        activeConfig = candidate;
        settings = next;
        treesByLog = byLog;
        leafMaterials = leaves;
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            reloadConfig();
        } catch (IllegalArgumentException e) {
            getLogger().severe("Invalid configuration: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        placed = new PlacedBlocks(this);
        protectedSaplings = new SaplingProtection();
        protection = new TreeProtection(getServer().getPluginManager(), placed);
        toggleKey = new NamespacedKey(this, "disabled");
        lastChopKey = new NamespacedKey(this, "last_chop");
        animation = new TimberAnimation(this);
        bedrockPrototype = new BedrockPrototype(this);

        getServer().getPluginManager().registerEvents(this, this);

        PluginCommand cmd = getCommand("timber");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }

        // Clean any stray display entities in currently loaded chunks (e.g. from an ungraceful server kill)
        for (World world : getServer().getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                animation.clean(chunk);
            }
        }
    }

    @Override
    public void onDisable() {
        bedrockTint.close();
        if (bedrockPrototype != null) bedrockPrototype.close();
        if (animation != null) {
            animation.close();
        }
        bedrockTrees.close();
        if (protectedSaplings != null) protectedSaplings.clear();
    }

    private int damageCost(int logs) {
        return settings.damagePerLog() ? logs : 1;
    }

    private long cooldownRemaining(Player player) {
        if (settings.cooldownTicks() == 0 || player.hasPermission("lumitimber.bypass.cooldown")) return 0;
        Long last = player.getPersistentDataContainer().get(lastChopKey, PersistentDataType.LONG);
        long now = System.currentTimeMillis();
        if (last == null || last < 0 || last > now) return 0;
        return Math.max(0, settings.cooldownTicks() * 50L - (now - last));
    }

    record ChopTool(int slot, ItemStack item) {
        boolean stillHeld(PlayerInventory inventory) {
            return inventory.getHeldItemSlot() == slot && item.equals(inventory.getItemInMainHand());
        }

        void damage(Player player, int cost) {
            PlayerInventory inventory = player.getInventory();
            if (item.isEmpty() || !item.equals(inventory.getItem(slot))) return;
            // Damage events can change the selected slot or replace its contents.
            ItemStack damaged = item.clone().damage(cost, player);
            if (item.equals(inventory.getItem(slot))) inventory.setItem(slot, damaged);
        }
    }

    static boolean protectTool(BlockBreakEvent event, ItemStack tool, int cost) {
        if (!(tool.getItemMeta() instanceof Damageable meta) || meta.isUnbreakable()) return false;
        int max = meta.hasMaxDamage() ? meta.getMaxDamage() : tool.getType().getMaxDurability();
        int remaining = max - meta.getDamage();
        if (max <= 0 || remaining > cost) return false;

        // Preserve the ordinary one-block break only if the tool can survive it.
        if (remaining <= 1) event.setCancelled(true);
        return true;
    }

    private boolean isTreeMaterial(Block block) {
        String name = block.getType().name();
        return treesByLog.containsKey(name) || leafMaterials.contains(name) || TreeAttachments.tracks(name);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        protectedSaplings.replaced(block);
        if (isTreeMaterial(block)) placed.set(block, true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOrdinaryBreak(BlockBreakEvent event) {
        if (!protection.probing()) {
            placed.set(event.getBlock(), false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        clearExplodedMarkers(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        clearExplodedMarkers(event.blockList());
    }

    private void clearExplodedMarkers(List<Block> blocks) {
        for (Block block : blocks) {
            if (isTreeMaterial(block)) placed.set(block, false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        placed.move(event.getBlocks(), event.getDirection());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        placed.move(event.getBlocks(), event.getDirection());
    }

    private boolean canFell(Player player, World world) {
        return player != null && player.hasPermission("lumitimber.chop")
                && player.isOnline() && !player.isDead() && player.getWorld() == world
                && player.getGameMode() == GameMode.SURVIVAL
                && !settings.disabledWorlds().contains(world.getName())
                && !player.getPersistentDataContainer().has(toggleKey);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChop(BlockBreakEvent event) {
        if (protection.probing()) return;

        Block initial = event.getBlock();

        // Prevent breaking recently replanted saplings during cooldown
        if (protectedSaplings.protects(initial)) {
            event.setCancelled(true);
            return;
        }

        var candidates = treesByLog.get(initial.getType().name());
        if (candidates == null) return;

        Player player = event.getPlayer();
        World world = initial.getWorld();
        if (!canFell(player, world)) return;

        // Check topple mode (sneaking requirements)
        Settings.ToppleMode mode = settings.toppleMode();
        if (mode == Settings.ToppleMode.SNEAKING && !player.isSneaking()) return;
        if (mode == Settings.ToppleMode.NOT_SNEAKING && player.isSneaking()) return;

        // Tool requirements
        PlayerInventory inventory = player.getInventory();
        ItemStack tool = inventory.getItemInMainHand();
        if (settings.requireAxe() && !Tag.ITEMS_AXES.isTagged(tool.getType())) return;

        if (cooldownRemaining(player) > 0) return;

        TreeDetector.Access access = access(world);

        // Detect tree
        TreeDetector.Tree tree = DETECTOR.detect(access, position(initial), candidates, settings.detection());
        if (tree == null) return;

        if (settings.protectTool() && protectTool(event, tool, damageCost(tree.logs().size()))) {
            player.sendActionBar(Component.text("Your tool would break from timbering this tree!", NamedTextColor.RED));
            return;
        }

        Map<Block, BlockData> snapshots = snapshot(world, access, tree);
        ChopTool held = new ChopTool(inventory.getHeldItemSlot(), tool.clone());

        // Take over the original break even if an external listener invalidates the snapshot.
        event.setCancelled(true);
        var harvest = checkHarvest(snapshots, world, player, event);
        if (harvest == null || !held.stillHeld(inventory)) return;

        // Fell the tree and initiate falling animation
        Vector initialFallDir = TimberAnimation.awayFrom(initial.getLocation(), player.getLocation());
        fellTree(initial, tree, harvest, held, player, initialFallDir, 0);
    }

    private static TreeDetector.Pos position(Block block) {
        return new TreeDetector.Pos(block.getX(), block.getY(), block.getZ());
    }

    private TreeProtection.Harvest checkHarvest(Map<Block, BlockData> snapshots, World world,
                                                Player player, BlockBreakEvent original) {
        // A protection listener can change the player, reload settings or disable us.
        Settings scanned = settings;
        var harvest = protection.check(snapshots, player, original);
        if (harvest == null || !isEnabled() || scanned != settings || !canFell(player, world)) return null;
        return harvest;
    }

    private TreeDetector.Access access(World world) {
        var markers = placed.lookup();
        int minHeight = world.getMinHeight(), maxHeight = world.getMaxHeight();
        return new TreeDetector.Access() {
            @Override
            public boolean available(TreeDetector.Pos p) {
                return p.y() >= minHeight && p.y() < maxHeight && world.isChunkLoaded(p.x() >> 4, p.z() >> 4);
            }

            private Block block(TreeDetector.Pos p) {
                return world.getBlockAt(p.x(), p.y(), p.z());
            }

            @Override
            public String material(TreeDetector.Pos p) {
                return block(p).getType().name();
            }

            @Override
            public boolean placed(TreeDetector.Pos p) {
                Block b = block(p);
                if (markers.test(b)) return true;
                BlockData data = b.getBlockData();
                // Only hanging propagules belong to the canopy. Rooted ones are separate saplings.
                return (data instanceof Leaves leaves && leaves.isPersistent())
                        || (data instanceof MangrovePropagule propagule && !propagule.isHanging());
            }
        };
    }

    private Map<Block, BlockData> snapshot(World world, TreeDetector.Access access, TreeDetector.Tree tree) {
        Map<Block, BlockData> snapshots = new LinkedHashMap<>();
        for (TreeDetector.Pos p : TreeAttachments.blocks(access, tree, settings.detection().destroyLeaves())) {
            Block block = world.getBlockAt(p.x(), p.y(), p.z());
            snapshots.put(block, block.getBlockData().clone());
        }
        return snapshots;
    }

    private List<TimberAnimation.Piece> preparePieces(TreeDetector.Tree tree, TreeProtection.Harvest harvest,
                                                      ChopTool tool, Player player) {
        // Another listener may have already handled drops for individual blocks.
        var snapshots = harvest.blocks();
        List<TimberAnimation.Piece> pieces = new ArrayList<>(snapshots.size());
        for (var entry : snapshots.entrySet()) {
            Block b = entry.getKey();
            boolean isLog = tree.logs().contains(position(b));
            List<ItemStack> drops = List.of();
            if ((isLog || settings.leafDrops()) && !harvest.suppressedDrops().contains(b)) {
                var loot = tool != null ? b.getDrops(tool.item(), player) : b.getDrops();
                if (!loot.isEmpty()) drops = new ArrayList<>(loot);
            }
            pieces.add(new TimberAnimation.Piece(b.getLocation(), entry.getValue(), drops, isLog));
        }
        return pieces;
    }

    private void chargeChop(Player player, ChopTool tool, int logs) {
        // Publish the cooldown before damage listeners can initiate another cut.
        try {
            player.getPersistentDataContainer().set(lastChopKey, PersistentDataType.LONG, System.currentTimeMillis());
        } catch (RuntimeException failure) {
            getLogger().log(Level.WARNING, "Could not record timber cooldown", failure);
        }
        try {
            tool.damage(player, damageCost(logs));
        } catch (RuntimeException failure) {
            getLogger().log(Level.WARNING, "Could not apply timber tool damage", failure);
        }
    }

    private void playChopEffects(Block initial, BlockData data) {
        if (!settings.sounds() && !settings.particles()) return;
        try {
            World world = initial.getWorld();
            Location center = initial.getLocation().add(0.5, 0.5, 0.5);
            if (settings.sounds()) {
                var sg = data.getSoundGroup();
                world.playSound(center, sg.getBreakSound(), SoundCategory.BLOCKS, sg.getVolume(), sg.getPitch());
            }
            if (settings.particles()) {
                world.spawnParticle(Particle.BLOCK, center, 16, 0.25, 0.25, 0.25, data);
            }
        } catch (RuntimeException failure) {
            getLogger().log(Level.WARNING, "Could not play timber chop effects", failure);
        }
    }

    void fellTree(Block initial, TreeDetector.Tree tree, TreeProtection.Harvest harvest,
                  ChopTool tool, Player player, Vector fallDirection, int chainDepth) {
        var snapshots = harvest.blocks();
        List<TimberAnimation.Piece> pieces;
        try {
            pieces = preparePieces(tree, harvest, tool, player);
        } catch (RuntimeException failure) {
            getLogger().log(Level.WARNING, "Could not prepare timber drops at " + initial.getLocation(), failure);
            return;
        }

        // Once a block is gone, its loot must still reach the animation even if a later edit fails.
        int removed = 0;
        int logs = 0;
        try {
            // Only unmarked blocks passed detection and the final protection check.
            for (Block b : snapshots.keySet()) {
                var piece = pieces.get(removed);
                boolean wet = piece.data() instanceof Waterlogged data && data.isWaterlogged();
                b.setType(wet ? Material.WATER : Material.AIR, false);
                if (piece.isLog()) logs++;
                removed++;
            }
        } catch (RuntimeException failure) {
            getLogger().log(Level.WARNING, "Could not finish removing tree at " + initial.getLocation(), failure);
            if (removed == 0) return;
            pieces.subList(removed, pieces.size()).clear();
        }

        if (tool != null && logs > 0) chargeChop(player, tool, logs);
        playChopEffects(initial, snapshots.get(initial));

        if (removed == snapshots.size()) {
            try {
                replantSapling(tree, initial, pieces);
            } catch (RuntimeException failure) {
                getLogger().log(Level.WARNING, "Could not replant tree at " + initial.getLocation(), failure);
            }
        }

        // Play Display Entity tree tilt animation with chain depth tracking
        animation.play(pieces, initial.getLocation(), fallDirection, player, settings, chainDepth, () -> {});
    }

    /**
     * Attempts to trigger a domino cascade on a block struck by a falling tree.
     */
    void tryDominoFell(Block struckBlock, Vector impulseDir, Player player, int chainDepth) {
        if (!settings.domino() || chainDepth >= settings.maxDominoChain()) return;
        World world = struckBlock.getWorld();
        if (!canFell(player, world)) return;
        var candidates = treesByLog.get(struckBlock.getType().name());
        if (candidates == null) return;

        TreeDetector.Access access = access(world);

        TreeDetector.Tree targetTree = DETECTOR.detectDomino(access, position(struckBlock), candidates, settings.detection());
        if (targetTree == null || targetTree.logs().isEmpty()) return;

        // Find the lowest log block of the tree as the natural hinge base
        TreeDetector.Pos basePos = targetTree.logs().iterator().next();
        for (TreeDetector.Pos pos : targetTree.logs()) {
            if (pos.y() < basePos.y()) {
                basePos = pos;
            }
        }
        Block baseBlock = world.getBlockAt(basePos.x(), basePos.y(), basePos.z());

        Map<Block, BlockData> snapshots = snapshot(world, access, targetTree);

        // A domino impact has no original break event, so check every block.
        var harvest = checkHarvest(snapshots, world, player, null);
        if (harvest == null) return;

        // Sound cue for domino collision crack
        if (settings.sounds()) {
            world.playSound(struckBlock.getLocation(), Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, SoundCategory.BLOCKS, 1.3f, 0.7f);
            world.playSound(struckBlock.getLocation(), Sound.BLOCK_WOOD_BREAK, SoundCategory.BLOCKS, 1.4f, 0.6f);
        }

        // Domino fall inherits the impact impulse vector
        fellTree(baseBlock, targetTree, harvest, null, player, impulseDir, chainDepth + 1);
    }

    private void replantSapling(TreeDetector.Tree tree, Block initial, List<TimberAnimation.Piece> pieces) {
        if (!settings.replant()) return;

        Material sapling = Material.matchMaterial(tree.definition().sapling());
        if (sapling == null) return;
        var replanting = new Replanting(settings.detection().soil(), settings.replantAlways());
        List<Block> sites = replanting.sites(initial, tree.logs(),
                getConfig().getBoolean("replant.match-square-trunks", false));
        replanting.plant(sites, pieces, sapling, planted -> onPlanted(planted, sapling));
    }

    private void onPlanted(List<Block> sites, Material sapling) {
        protectedSaplings.protect(this, sites, sapling, settings.replantProtectSeconds());
        if (settings.sounds()) {
            var sg = sapling.createBlockData().getSoundGroup();
            for (Block site : sites) {
                site.getWorld().playSound(site.getLocation().add(0.5, 0.5, 0.5),
                        sg.getPlaceSound(), SoundCategory.BLOCKS, 0.8f, 1.0f);
            }
        }
    }

    boolean canopyContactEnabled() {
        return getConfig().getBoolean("animation.canopy-contact", false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkUnload(ChunkUnloadEvent event) {
        animation.unload(event.getChunk());
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        animation.clean(event.getChunk());
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        animation.clean(event.getEntities());
    }

    private void inspect(Player player) {
        Block cut = player.getTargetBlockExact(6);
        var candidates = cut == null ? null : treesByLog.get(cut.getType().name());
        if (candidates == null) {
            player.sendMessage(Component.text("Look at a configured log within six blocks.", NamedTextColor.YELLOW));
            return;
        }
        var access = access(cut.getWorld());
        var start = position(cut);
        if (!access.available(start)) {
            player.sendMessage(Component.text("The target is outside the loaded area.", NamedTextColor.YELLOW));
            return;
        }
        if (access.placed(start)) {
            player.sendMessage(Component.text("This block is marked as player-placed.", NamedTextColor.YELLOW));
            return;
        }

        var options = settings.detection();
        var tree = DETECTOR.detect(access, start, candidates, options);
        if (tree == null) {
            player.sendMessage(Component.text("No matching tree at this cut. Maximum logs " + options.maxLogs()
                    + " | Minimum natural leaves " + options.minLeaves() + "."
                    + (options.requireCutBase() ? " Check for other supported base logs." : ""), NamedTextColor.YELLOW));
            return;
        }
        int logs = tree.logs().size();
        int canopy = tree.leaves().size();
        int blocks = TreeAttachments.blocks(access, tree, options.destroyLeaves()).size();
        int free = Math.max(0, settings.maxEntities() - animation.totalActiveBlocks());
        String motion = settings.animated()
                ? (blocks <= free ? "Animation fits" : "Too few free display slots") + " (" + free + " free)"
                : "Animation disabled";
        player.sendMessage(Component.text(tree.definition().name() + " | Logs " + logs + " | Canopy " + canopy
                + " | Attachments " + (blocks - logs - canopy) + " | Total blocks " + blocks, NamedTextColor.GREEN));
        player.sendMessage(Component.text("Base tool cost " + damageCost(logs) + " | " + motion
                + ". Player and protection checks run when chopping."));
    }

    private void sendStatus(Player player, boolean disabled) {
        String world = player.getWorld().getName();
        boolean blocked = settings.disabledWorlds().contains(world);
        long remaining = cooldownRemaining(player);
        String cooldown = remaining == 0 ? "Cooldown ready" : "Cooldown " + ((remaining + 999) / 1000) + "s left";
        player.sendMessage(Component.text("Tree felling " + (disabled ? "off" : "on")
                + " | " + world + (blocked ? " disabled" : " enabled") + " | " + cooldown,
                disabled || blocked || remaining > 0 ? NamedTextColor.YELLOW : NamedTextColor.GREEN));
        String stance = switch (settings.toppleMode()) {
            case ALWAYS -> "Standing or sneaking";
            case SNEAKING -> "Sneak to fell";
            case NOT_SNEAKING -> "Stand to fell";
        };
        player.sendMessage(Component.text("Survival only | " + (settings.requireAxe() ? "Axe required" : "Any tool")
                + " | " + stance));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String action = args.length == 0 ? "toggle" : args[0].toLowerCase(Locale.ROOT);

        if (args.length == 1 && action.equals("inspect")) {
            if (!sender.hasPermission("lumitimber.inspect")) {
                sender.sendMessage(Component.text("You do not have permission to inspect trees.", NamedTextColor.RED));
            } else if (sender instanceof Player player) {
                inspect(player);
            } else {
                sender.sendMessage(Component.text("Run this command as a player.", NamedTextColor.RED));
            }
            return true;
        }

        if (action.equals("bedrockstatus")) {
            if (sender.hasPermission("lumitimber.bedrocktest")) {
                bedrockTrees.sendStatus(sender);
            } else {
                sender.sendMessage(Component.text("You do not have permission to check Bedrock status.", NamedTextColor.RED));
            }
            return true;
        }

        if (action.equals("bedrocktinttest")) {
            if (!sender.hasPermission("lumitimber.bedrocktest")) {
                sender.sendMessage(Component.text("You do not have permission to run the tint diagnostic.", NamedTextColor.RED));
            } else if (sender instanceof Player player) {
                bedrockTint.spawn(player, args);
            } else {
                sender.sendMessage(Component.text("Run the tint diagnostic as a Bedrock player.", NamedTextColor.RED));
            }
            return true;
        }

        if (action.equals("bedrocktest")) {
            if (!sender.hasPermission("lumitimber.bedrocktest")) {
                sender.sendMessage(Component.text("You do not have permission to run the Bedrock prototype.", NamedTextColor.RED));
            } else if (sender instanceof Player player) {
                if (args.length > 1) {
                    bedrockPrototype.preview(player, args, animation, settings);
                } else if (bedrockPrototype.spawn(player)) {
                    sender.sendMessage(Component.text("Oak-log prototype spawned ahead of you; it falls south (+Z).", NamedTextColor.GREEN));
                }
            } else {
                sender.sendMessage(Component.text("Run the prototype as a player.", NamedTextColor.RED));
            }
            return true;
        }

        if (action.equals("reload")) {
            if (!sender.hasPermission("lumitimber.reload")) {
                sender.sendMessage(Component.text("You do not have permission to reload LumiTimber.", NamedTextColor.RED));
                return true;
            }
            try {
                if (args.length == 1) {
                    reloadConfig();
                    sender.sendMessage(Component.text("LumiTimber configuration successfully reloaded.", NamedTextColor.GREEN));
                } else if (args.length == 2 && args[1].equalsIgnoreCase("check")) {
                    var candidate = readConfig();
                    var checked = Settings.load(candidate);
                    int loaded = checked.trees().size();
                    int defined = candidate.getConfigurationSection("trees").getKeys(false).size();
                    sender.sendMessage(Component.text("Valid config.yml. Usable tree definitions " + loaded + "/" + defined
                            + " | Disabled worlds " + checked.disabledWorlds().size() + ". No changes applied.",
                            loaded == 0 || loaded < defined ? NamedTextColor.YELLOW : NamedTextColor.GREEN));
                } else {
                    sender.sendMessage(Component.text("Use /" + label + " reload [check].", NamedTextColor.RED));
                }
            } catch (IllegalArgumentException e) {
                sender.sendMessage(Component.text("Kept previous settings. " + e.getMessage(), NamedTextColor.RED));
            }
            return true;
        }

        if (args.length <= 1 && PLAYER_ACTIONS.contains(action)) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("Run this command as a player.", NamedTextColor.RED));
                return true;
            }
            if (!player.hasPermission("lumitimber.chop")) {
                sender.sendMessage(Component.text("You do not have permission to use tree felling.", NamedTextColor.RED));
                return true;
            }

            var pdc = player.getPersistentDataContainer();
            boolean currentlyDisabled = pdc.has(toggleKey);
            if (action.equals("status")) {
                sendStatus(player, currentlyDisabled);
            } else if (action.equals("on") || (action.equals("toggle") && currentlyDisabled)) {
                if (currentlyDisabled) pdc.remove(toggleKey);
                player.sendMessage(Component.text("Tree felling enabled.", NamedTextColor.GREEN));
            } else {
                if (!currentlyDisabled) pdc.set(toggleKey, PersistentDataType.BYTE, (byte) 1);
                player.sendMessage(Component.text("Tree felling disabled.", NamedTextColor.YELLOW));
            }
            return true;
        }

        sender.sendMessage(Component.text("Use /" + label + " [toggle|on|off|status|inspect|reload|bedrockstatus|bedrocktest|bedrocktinttest]", NamedTextColor.RED));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 2 && args[0].equalsIgnoreCase("reload") && sender.hasPermission("lumitimber.reload")) {
            return "check".startsWith(args[1].toLowerCase(Locale.ROOT)) ? List.of("check") : List.of();
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("bedrocktest")
                && sender.hasPermission("lumitimber.bedrocktest")) {
            return TreePreview.suggestions(args);
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("bedrocktinttest")
                && sender.hasPermission("lumitimber.bedrocktest")) {
            return BedrockTintDiagnostic.suggestions(args);
        }
        if (args.length != 1) return List.of();
        List<String> options = new ArrayList<>();
        if (sender instanceof Player && sender.hasPermission("lumitimber.chop")) {
            options.addAll(PLAYER_ACTIONS);
        }
        if (sender instanceof Player && sender.hasPermission("lumitimber.inspect")) options.add("inspect");
        if (sender.hasPermission("lumitimber.reload")) {
            options.add("reload");
        }
        if (sender.hasPermission("lumitimber.bedrocktest")) options.add("bedrockstatus");
        if (sender.hasPermission("lumitimber.bedrocktest")) options.add("bedrocktest");
        if (sender.hasPermission("lumitimber.bedrocktest")) options.add("bedrocktinttest");
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.startsWith(prefix)).toList();
    }

    /** Called reflectively by the optional Geyser-Spigot extension, on Geyser's thread. */
    public boolean isBedrockPrototype(UUID uuid) {
        return bedrockPrototype != null && bedrockPrototype.contains(uuid);
    }

    /** Acknowledges translation so the test command can diagnose an absent bridge. */
    public void acknowledgeBedrockPrototype(UUID uuid) {
        BedrockPrototype prototype = bedrockPrototype;
        if (prototype != null) prototype.acknowledge(uuid);
    }

    public void installBedrockTreeBridge(java.util.function.BiConsumer<UUID, float[]> updater,
                                       java.util.function.Predicate<UUID> players, Set<String> materials) {
        bedrockTrees.install(updater, players, materials);
    }

    /** Optional status hook for v3 extensions. A null list means Geyser has not scanned packs yet. */
    public void installBedrockPackStatus(String extensionVersion, java.util.function.Supplier<List<String>> packs) {
        bedrockTrees.installPackStatus(extensionVersion, packs);
    }

    public int bedrockTreeBridgeVersion() { return 3; }
    public Object[] bedrockTreeSnapshot(UUID uuid) { return bedrockTrees.snapshot(uuid); }
    public Object[] bedrockTintProbeSnapshot(UUID uuid) { return bedrockTint.snapshot(uuid); }
    public void acknowledgeBedrockTintProbe(UUID uuid) { bedrockTint.acknowledge(uuid); }
    public boolean isBedrockTreeDisplay(UUID uuid) { return bedrockTrees.isJavaDisplay(uuid); }
    BedrockTreeRenderer bedrockTrees() { return bedrockTrees; }

    @EventHandler
    public void onTintViewerQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        bedrockTint.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onBedrockViewerJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        getServer().getScheduler().runTask(this, () -> bedrockTrees.show(event.getPlayer()));
    }

    @EventHandler
    public void onBedrockViewerWorld(org.bukkit.event.player.PlayerChangedWorldEvent event) {
        bedrockTint.remove(event.getPlayer().getUniqueId());
        bedrockTrees.show(event.getPlayer());
    }
}

