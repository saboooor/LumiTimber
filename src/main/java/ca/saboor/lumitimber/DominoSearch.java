package ca.saboor.lumitimber;

import ca.saboor.lumitimber.TreeDetector.Pos;

import java.util.*;
import java.util.function.Function;

/** Short-lived search shared by all landed pieces of one tree. */
final class DominoSearch {
    private enum Kind { LOG, CANOPY, OTHER }

    private final Function<Pos, String> material;
    private final Map<String, Kind> kinds = new HashMap<>();
    private final Map<Pos, Kind> blocks = new HashMap<>();
    private final Set<Pos> contacts = new HashSet<>();
    private final Set<Pos> hits = new LinkedHashSet<>();

    DominoSearch(List<TreeDetector.Definition> trees, Function<Pos, String> material) {
        this.material = material;
        for (String vine : List.of("VINE", "WEEPING_VINES", "PALE_HANGING_MOSS")) kinds.put(vine, Kind.CANOPY);
        for (var tree : trees) {
            for (String leaf : tree.leaves()) kinds.putIfAbsent(leaf, Kind.CANOPY);
            for (String log : tree.logs()) kinds.put(log, Kind.LOG);
        }
    }

    private Kind kind(Pos pos) {
        return blocks.computeIfAbsent(pos, p -> kinds.getOrDefault(material.apply(p), Kind.OTHER));
    }

    void checkPiece(int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Pos contact = new Pos(x + dx, y + dy, z + dz);
                    if (!contacts.add(contact)) continue;
                    switch (kind(contact)) {
                        case LOG -> hits.add(contact);
                        case CANOPY -> checkCanopy(contact);
                        case OTHER -> { }
                    }
                }
            }
        }
    }

    private void checkCanopy(Pos contact) {
        // Preserve the original top-down first-log rule for each leaf or vine.
        for (int dy = 2; dy >= -4; dy--) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    Pos nearby = contact.add(dx, dy, dz);
                    if (kind(nearby) == Kind.LOG) {
                        hits.add(nearby);
                        return;
                    }
                }
            }
        }
    }

    Pos closest(double x, double y, double z) {
        Pos result = null;
        double best = Double.POSITIVE_INFINITY;
        for (Pos hit : hits) {
            double dx = hit.x() - x;
            double dy = hit.y() - y;
            double dz = hit.z() - z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (distance < best) {
                best = distance;
                result = hit;
            }
        }
        return result;
    }
}
