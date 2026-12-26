package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A small synthetic tree for comparing Java and Bedrock from the same viewpoint. */
record TreePreview(Location origin, Vector direction, List<TimberAnimation.Piece> pieces) {
    record Species(Material log, Material leaves) {}

    static final Map<String, Species> SPECIES = Map.of(
            "oak", new Species(Material.OAK_LOG, Material.OAK_LEAVES),
            "birch", new Species(Material.BIRCH_LOG, Material.BIRCH_LEAVES),
            "spruce", new Species(Material.SPRUCE_LOG, Material.SPRUCE_LEAVES),
            "cherry", new Species(Material.CHERRY_LOG, Material.CHERRY_LEAVES));

    static TreePreview create(Location viewer, BlockData log, BlockData leaves) {
        Vector forward = viewer.getDirection().setY(0);
        if (forward.lengthSquared() < 0.001) forward = new Vector(0, 0, 1);
        forward.normalize();
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        Location origin = viewer.clone().add(forward.multiply(8)).subtract(right.clone().multiply(2));
        origin.setYaw(0);
        origin.setPitch(0);
        List<TimberAnimation.Piece> pieces = new ArrayList<>();
        for (int y = 0; y < 4; y++) {
            pieces.add(new TimberAnimation.Piece(origin.clone().add(0, y, 0), log, List.of(), true));
        }
        for (int y = 2; y <= 4; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    int distance = Math.abs(x) + Math.abs(z);
                    if (y == 4 ? distance > 1 : distance == 0) continue;
                    pieces.add(new TimberAnimation.Piece(origin.clone().add(x, y, z), leaves, List.of(), false));
                }
            }
        }
        return new TreePreview(origin, right, List.copyOf(pieces));
    }

    boolean fits(int occupied, int limit) {
        if (occupied + pieces.size() > limit) return false;
        var world = origin.getWorld();
        for (var piece : pieces) {
            Location source = piece.source();
            if (source.getBlockY() < world.getMinHeight() || source.getBlockY() >= world.getMaxHeight()
                    || !world.isChunkLoaded(source.getBlockX() >> 4, source.getBlockZ() >> 4)) return false;
        }
        return true;
    }
}
