package ca.saboor.lumitimber;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Break protection for one planting at a time per site, on the server thread. */
final class SaplingProtection {
    private record Site(UUID world, int x, int y, int z) {
        Site(Block block) { this(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ()); }
    }

    private record Planting(Material sapling) {}
    private final Map<Site, Planting> active = new HashMap<>();

    void protect(Plugin plugin, List<Block> sites, Material sapling, int seconds) {
        if (seconds <= 0) return;
        Planting planting = new Planting(sapling);
        List<Site> locations = sites.stream().map(Site::new).toList();
        // Schedule before publishing. A rejected task must not leave permanent protection.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (Site site : locations) {
                if (active.get(site) == planting) active.remove(site);
            }
        }, seconds * 20L);
        for (Site site : locations) active.put(site, planting);
    }

    boolean protects(Block block) {
        if (active.isEmpty()) return false;
        Site site = new Site(block);
        Planting planting = active.get(site);
        if (planting == null) return false;
        if (block.getType() == planting.sapling()) return true;
        active.remove(site);
        return false;
    }

    void replaced(Block block) {
        if (!active.isEmpty()) active.remove(new Site(block));
    }

    void clear() {
        active.clear();
    }
}
