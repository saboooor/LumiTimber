package ca.saboor.lumitimber;

import ca.saboor.lumitimber.TreeDetector.Pos;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

final class Replanting {
    private Replanting() {}

    static List<Block> sites(Block cut, Set<Pos> logs, Set<String> soil, boolean matchSquare) {
        World world = cut.getWorld();
        Pos start = new Pos(cut.getX(), cut.getY(), cut.getZ());
        if (start.y() <= world.getMinHeight()) return List.of();
        List<Pos> positions = matchSquare ? footprint(start, logs) : List.of(start);
        List<Block> sites = new ArrayList<>(positions.size());
        for (Pos pos : positions) {
            if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)) return List.of();
            Block site = world.getBlockAt(pos.x(), pos.y(), pos.z());
            if (!site.isEmpty() || !soil.contains(site.getRelative(BlockFace.DOWN).getType().name())) return List.of();
            sites.add(site);
        }
        return sites;
    }

    private static List<Pos> footprint(Pos cut, Set<Pos> logs) {
        int x = cut.x(), z = cut.z(), count = 0;
        for (Pos log : logs) {
            if (log.y() < cut.y()) return List.of(cut);
            if (log.y() != cut.y()) continue;
            x = Math.min(x, log.x());
            z = Math.min(z, log.z());
            count++;
        }
        if (count != 4) return List.of(cut);
        Pos corner = new Pos(x, cut.y(), z);
        List<Pos> square = List.of(corner, corner.add(1, 0, 0), corner.add(0, 0, 1), corner.add(1, 0, 1));
        return logs.containsAll(square) ? square : List.of(cut);
    }

    static boolean plant(List<Block> sites, List<TimberAnimation.Piece> pieces, Material sapling, boolean free) {
        if (sites.isEmpty() || (!free && !canAfford(pieces, sapling, sites.size()))) return false;
        int planted = 0;
        try {
            for (Block site : sites) {
                site.setType(sapling, true);
                planted++;
            }
        } finally {
            // A failed block update should not consume the remaining saplings.
            if (!free && planted > 0) consume(pieces, sapling, planted);
        }
        return true;
    }

    private static boolean canAfford(List<TimberAnimation.Piece> pieces, Material sapling, int needed) {
        int available = 0;
        for (var piece : pieces) {
            for (ItemStack drop : piece.drops()) {
                if (drop.getType() == sapling) available += drop.getAmount();
                if (available >= needed) return true;
            }
        }
        return false;
    }

    private static void consume(List<TimberAnimation.Piece> pieces, Material sapling, int needed) {
        for (var piece : pieces) {
            for (Iterator<ItemStack> it = piece.drops().iterator(); it.hasNext();) {
                ItemStack drop = it.next();
                if (drop.getType() != sapling) continue;
                int amount = drop.getAmount();
                if (amount <= needed) it.remove();
                else drop.setAmount(amount - needed);
                needed -= Math.min(amount, needed);
                if (needed == 0) return;
            }
        }
    }
}
