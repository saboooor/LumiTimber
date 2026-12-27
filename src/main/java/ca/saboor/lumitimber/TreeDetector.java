package ca.saboor.lumitimber;

import java.util.*;

/**
 * Server-independent bounded tree search algorithm matching UltimateTimber tree detection rules.
 * All world access is performed through the Access interface on the main server thread.
 */
public final class TreeDetector {

    public record Pos(int x, int y, int z) {
        public Pos add(int dx, int dy, int dz) {
            return new Pos(x + dx, y + dy, z + dz);
        }

        public double distanceSquared(Pos other) {
            double dx = (double) x - other.x;
            double dy = (double) y - other.y;
            double dz = (double) z - other.z;
            return dx * dx + dy * dy + dz * dz;
        }

        public boolean isWithin(Pos other, double radiusSq, double radius) {
            int dx = Math.abs(x - other.x);
            if (dx > radius) return false;
            int dy = Math.abs(y - other.y);
            if (dy > radius) return false;
            int dz = Math.abs(z - other.z);
            if (dz > radius) return false;
            return (double) dx * dx + (double) dy * dy + (double) dz * dz <= radiusSq;
        }
    }

    public interface Access {
        String material(Pos pos);
        boolean placed(Pos pos);
        boolean available(Pos pos);
    }

    public record Definition(
            String name,
            Set<String> logs,
            Set<String> leaves,
            String sapling,
            double branchRadius,
            int leafRadius,
            boolean diagonalLeaves
    ) {
        public Definition {
            logs = Set.copyOf(logs);
            leaves = Set.copyOf(leaves);
        }
    }

    public record Options(
            int maxLogs,
            int minLeaves,
            boolean upwards,
            boolean destroyLeaves,
            boolean requireCutBase,
            Set<String> soil
    ) {
        public Options {
            soil = Set.copyOf(soil);
        }
    }

    public record Tree(Definition definition, Set<Pos> logs, Set<Pos> leaves) {
        public Tree {
            logs = Set.copyOf(logs);
            leaves = Set.copyOf(leaves);
        }
    }

    private static final int[][] ALL = offsets(false);
    private static final int[][] UP = offsets(true);
    private static final int[][] FACES = {
            {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
    };

    private static int[][] offsets(boolean upwards) {
        List<int[]> result = new ArrayList<>();
        int minY = upwards ? 0 : -1;
        for (int y = minY; y <= 1; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    if (x != 0 || y != 0 || z != 0) {
                        result.add(new int[]{x, y, z});
                    }
                }
            }
        }
        return result.toArray(int[][]::new);
    }

    private static boolean matches(Access world, Pos p, Set<String> materials) {
        // Read placement markers and persistent leaf data only for relevant blocks.
        return world.available(p) && materials.contains(world.material(p)) && !world.placed(p);
    }

    // Every Y between the two ends belongs to the trunk. Clamp to the nearest log.
    private static boolean nearTrunk(Pos p, Pos cut, int minY, int maxY, double radiusSq) {
        double x = (double) p.x - cut.x, z = (double) p.z - cut.z;
        double y = (double) p.y - Math.clamp(p.y, minY, maxY);
        return x * x + y * y + z * z <= radiusSq;
    }

    private static boolean nearBranch(Pos p, List<Pos> branches, double radiusSq, double radius) {
        for (Pos branch : branches) {
            if (p.isWithin(branch, radiusSq, radius)) return true;
        }
        return false;
    }

    Tree detectDomino(Access world, Pos struck, List<Definition> definitions, Options options) {
        return detect(world, struck, definitions, options, options.upwards);
    }

    public Tree detect(Access world, Pos start, List<Definition> definitions, Options options) {
        return detect(world, start, definitions, options, false);
    }

    private Tree detect(Access world, Pos start, List<Definition> definitions, Options options, boolean findBase) {
        if (!world.available(start)) return null;
        String material = world.material(start);
        // Oak and azalea share logs but have different canopies and limits. Try matching
        // definitions in configuration order, keeping each search within its own rules.
        for (Definition definition : definitions) {
            if (!definition.logs.contains(material)) continue;
            if (world.placed(start)) return null;
            Tree tree = search(world, start, definition, options, findBase);
            if (tree != null) return tree;
        }
        return null;
    }

    private Tree search(Access world, Pos start, Definition definition, Options options, boolean findBase) {
        if (findBase) {
            // An upward domino search starts at the base of the struck column.
            for (int height = 1; ; height++) {
                Pos below = start.add(0, -1, 0);
                if (!matches(world, below, definition.logs)) break;
                if (height >= options.maxLogs) return null;
                start = below;
            }
        }

        LinkedHashSet<Pos> logs = new LinkedHashSet<>();
        logs.add(start);
        int minY = start.y, maxY = start.y;

        // 1. Collect straight trunk upwards (and downwards if upwards-only is false)
        int[] directions = options.upwards ? new int[]{1} : new int[]{1, -1};
        for (int direction : directions) {
            Pos p = start;
            while (true) {
                p = p.add(0, direction, 0);
                if (!matches(world, p, definition.logs)) break;
                if (logs.size() >= options.maxLogs) return null;
                logs.add(p);
                if (direction == 1) maxY = p.y;
                else minY = p.y;
            }
        }

        // 2. Collect branches within reach of the straight trunk
        double radiusSq = definition.branchRadius * definition.branchRadius * (options.upwards ? 1.0 : 1.5);
        List<Pos> branches = new ArrayList<>();
        ArrayDeque<Pos> queue = new ArrayDeque<>(logs);
        Set<Pos> visited = new HashSet<>(logs);
        while (!queue.isEmpty()) {
            Pos p = queue.removeFirst();
            int[][] deltas = options.upwards ? UP : ALL;
            for (int[] delta : deltas) {
                Pos next = p.add(delta[0], delta[1], delta[2]);
                if (!visited.add(next) || !matches(world, next, definition.logs)) continue;

                if (!nearTrunk(next, start, minY, maxY, radiusSq)) continue;
                if (logs.size() >= options.maxLogs) return null;
                logs.add(next);
                branches.add(next);
                queue.addLast(next);
            }
        }

        // 3. Leaf search from all detected logs
        Set<Pos> leaves = new LinkedHashSet<>();
        queue.addAll(logs);
        visited.clear();
        visited.addAll(logs);

        int maxLeaves = Math.multiplyExact(options.maxLogs, 8);
        int[][] leafOffsets = definition.diagonalLeaves ? ALL : FACES;

        int leafRadius = definition.leafRadius;
        double leafRadiusSq = (double) leafRadius * leafRadius;
        // Adjacent leaves can share the same negative border check.
        Set<Pos> safeNeighbors = new HashSet<>(logs);

        while (!queue.isEmpty() && leaves.size() < maxLeaves) {
            Pos p = queue.removeFirst();
            for (int[] delta : leafOffsets) {
                Pos next = p.add(delta[0], delta[1], delta[2]);
                if (!visited.add(next) || !matches(world, next, definition.leaves)) continue;

                if (!nearTrunk(next, start, minY, maxY, leafRadiusSq)
                        && !nearBranch(next, branches, leafRadiusSq, leafRadius)) continue;

                // Border check: if leaf touches an un-detected log, it belongs to another tree/structure
                boolean bordersOtherTree = false;
                for (int[] around : ALL) {
                    Pos neighbor = next.add(around[0], around[1], around[2]);
                    if (safeNeighbors.contains(neighbor)) continue;
                    if (matches(world, neighbor, definition.logs)) {
                        bordersOtherTree = true;
                        break;
                    }
                    safeNeighbors.add(neighbor);
                }
                if (bordersOtherTree) continue;

                leaves.add(next);
                queue.addLast(next);
                if (leaves.size() >= maxLeaves) break;
            }
        }

        // Validate tree integrity
        if (leaves.size() < options.minLeaves) return null;

        // Cut-base requirement (e.g. for 2x2 trees, other base trunk blocks must not be supported by soil)
        if (options.requireCutBase) {
            for (Pos p : logs) {
                if (!p.equals(start) && p.y == start.y) {
                    Pos below = p.add(0, -1, 0);
                    if (matches(world, below, definition.logs) || (world.available(below) && options.soil.contains(world.material(below)))) {
                        return null;
                    }
                }
            }
        }

        return new Tree(definition, logs, options.destroyLeaves ? leaves : Set.of());
    }
}

