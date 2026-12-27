package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** A small synthetic tree for comparing Java and Bedrock from the same viewpoint. */
record TreePreview(Location origin, Vector direction, List<TimberAnimation.Piece> pieces) {
    record Species(Material log, Material leaves) {}

    static final Map<String, Species> SPECIES = species();

    private static Map<String, Species> species() {
        Map<String, Species> result = new TreeMap<>();
        for (String name : List.of("oak", "birch", "spruce", "cherry", "acacia", "dark_oak", "jungle",
                "mangrove", "pale_oak", "azalea", "flowering_azalea", "yellow_poplar", "orange_poplar", "red_poplar")) {
            String wood = switch (name) {
                case "azalea", "flowering_azalea" -> "oak";
                case "yellow_poplar", "orange_poplar", "red_poplar" -> "poplar";
                default -> name;
            };
            // Older supported Paper builds may lack newer species.
            Material log = Material.getMaterial(wood.toUpperCase(Locale.ROOT) + "_LOG");
            Material leaves = Material.getMaterial(name.toUpperCase(Locale.ROOT) + "_LEAVES");
            if (log != null && leaves != null) result.put(name, new Species(log, leaves));
        }
        return Collections.unmodifiableMap(result);
    }

    static List<String> suggestions(String[] args) {
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        if (args.length == 2) return "tree".startsWith(prefix) ? List.of("tree") : List.of();
        if (!args[1].equalsIgnoreCase("tree")) return List.of();
        if (args.length == 3) return SPECIES.keySet().stream().filter(name -> name.startsWith(prefix)).toList();
        Species species = SPECIES.get(args[2].toLowerCase(Locale.ROOT));
        if (args.length != 4 || species == null || !FoliageTint.usesBiome(species.leaves().name())) return List.of();
        return FoliageTint.suggestions(prefix);
    }

    static TreePreview create(Location viewer, BlockData log, BlockData leaves, Integer leafTint) {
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
                    pieces.add(new TimberAnimation.Piece(origin.clone().add(x, y, z), leaves, List.of(), false, leafTint));
                }
            }
        }
        return new TreePreview(origin, right, List.copyOf(pieces));
    }

    boolean fits(int occupied, int limit) {
        if (occupied > limit - pieces.size()) return false;
        for (var piece : pieces) {
            if (!available(piece.source())) return false;
        }
        return true;
    }

    static boolean available(Location position) {
        var world = position.getWorld();
        return position.getBlockY() >= world.getMinHeight() && position.getBlockY() < world.getMaxHeight()
                && world.isChunkLoaded(position.getBlockX() >> 4, position.getBlockZ() >> 4);
    }
}
