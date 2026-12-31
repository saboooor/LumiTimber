package ca.saboor.lumitimber;

import java.util.*;
import java.util.stream.Stream;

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
    private static final int[][] LEVEL = Arrays.stream(UP).filter(d -> d[1] == 0).toArray(int[][]::new);
    private static final int[][] FACES = {
            {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
    };

    // A face-only search still checks all 26 neighbors for foreign logs. Keep the
    // original face order at the front so a bounded search selects the same leaves.
    private static final int[][] FACES_FIRST = Stream.concat(Arrays.stream(FACES),
            Arrays.stream(ALL).filter(d -> Math.abs(d[0]) + Math.abs(d[1]) + Math.abs(d[2]) > 1))
            .toArray(int[][]::new);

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

    private enum Kind {
        LOG, LEAF, LOG_AND_LEAF, FOREIGN_LOG, SOIL, OTHER;

        boolean isLog() { return this == LOG || this == LOG_AND_LEAF || this == FOREIGN_LOG; }
    }

    /** Shared by branch, leaf and border checks for one species during one search. */
    private static final class Scan {
        private final Access world;
        private final Definition definition;
        private final Set<String> soil;
        private final Map<Pos, Kind> known = new HashMap<>();

        Scan(Access world, Definition definition, Set<String> soil) {
            this.world = world;
            this.definition = definition;
            this.soil = soil;
        }

        Kind kind(Pos pos) {
            Kind cached = known.get(pos);
            if (cached != null) return cached;
            Kind result = Kind.OTHER;
            if (world.available(pos)) {
                String type = world.material(pos);
                boolean leaf = definition.leaves.contains(type);
                if (definition.logs.contains(type)) {
                    if (!world.placed(pos)) result = leaf ? Kind.LOG_AND_LEAF : Kind.LOG;
                } else if (leaf) {
                    result = Kind.LEAF;
                } else if (soil.contains(type)) {
                    result = Kind.SOIL;
                }
            }
            known.put(pos, result);
            return result;
        }

        // A touching trunk continues below the cut or rests on soil. Stop at
        // our base plane, keeping the actual height of any higher ground.
        Pos columnBase(Pos log, int minY, Set<Pos> logs) {
            Pos bottom = log;
            while (true) {
                Pos below = bottom.add(0, -1, 0);
                Kind support = kind(below);
                if (support == Kind.SOIL) {
                    // A single log on a slope can be part of a horizontal branch.
                    if (bottom.y == log.y && !kind(log.add(0, 1, 0)).isLog()) return null;
                    break;
                }
                if (!support.isLog() || logs.contains(below)) return null;
                if (support == Kind.FOREIGN_LOG) return below;
                if (below.y < minY) break;
                bottom = below;
            }
            return bottom.y < minY ? new Pos(log.x, minY, log.z) : bottom;
        }

        // Keep a 2x2 trunk or wider structure intact. A high horizontal branch
        // without support underneath must not connect two bases at the cut height.
        Set<Pos> connectedBase(Pos root, double radiusSq, int maxLogs) {
            Set<Pos> base = new HashSet<>();
            ArrayDeque<Pos> queue = new ArrayDeque<>();
            base.add(root);
            queue.add(root);
            while (!queue.isEmpty()) {
                Pos p = queue.removeFirst();
                for (int[] d : LEVEL) {
                    Pos next = p.add(d[0], 0, d[2]);
                    if (base.contains(next) || next.distanceSquared(root) > radiusSq || !kind(next).isLog()) continue;
                    Kind below = kind(next.add(0, -1, 0));
                    if (!below.isLog() && below != Kind.SOIL) continue;
                    if (base.size() >= maxLogs) return null;
                    base.add(next);
                    queue.addLast(next);
                }
            }
            return base;
        }

        void enqueueLeaf(Pos pos, Kind kind, Queue<Pos> queue) {
            // A queued leaf is no longer a candidate. A dual-purpose material
            // outside the tree must still act as a foreign log for border checks.
            if (kind == Kind.LOG_AND_LEAF) {
                known.put(pos, Kind.LOG);
                queue.add(pos);
            } else if (kind == Kind.LEAF) {
                known.put(pos, Kind.OTHER);
                if (!world.placed(pos)) queue.add(pos);
            }
        }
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
        Scan scan = new Scan(world, definition, options.soil);
        // Ordinarily each log exposes at most 26 neighbors. Refuse a dense
        // structure if following its supporting columns would exceed that budget.
        long maxBranchPositions = (long) options.maxLogs * ALL.length;
        Set<Pos> base = null;
        List<Pos> branches = new ArrayList<>();
        ArrayDeque<Pos> queue = new ArrayDeque<>(logs);
        Set<Pos> visited = new HashSet<>(logs);
        while (!queue.isEmpty()) {
            Pos p = queue.removeFirst();
            int[][] deltas = options.upwards ? UP : ALL;
            for (int[] delta : deltas) {
                Pos next = p.add(delta[0], delta[1], delta[2]);
                if (!visited.add(next) || !scan.kind(next).isLog()) continue;

                if (!nearTrunk(next, start, minY, maxY, radiusSq)) continue;
                Pos support = scan.columnBase(next, minY, logs);
                if (scan.known.size() > maxBranchPositions) return null;
                if (support != null) {
                    if (base == null) {
                        base = scan.connectedBase(new Pos(start.x, minY, start.z), radiusSq, options.maxLogs);
                        if (base == null) return null;
                    }
                    if (!base.contains(support)) {
                        scan.known.put(next, Kind.FOREIGN_LOG);
                        continue;
                    }
                }
                if (logs.size() >= options.maxLogs) return null;
                logs.add(next);
                branches.add(next);
                queue.addLast(next);
            }
        }

        // 3. Seed the canopy from logs. Only logs outside this tree block traversal.
        Set<Pos> leaves = new LinkedHashSet<>();
        for (Pos log : logs) scan.known.put(log, Kind.OTHER);
        int[][] leafOffsets = definition.diagonalLeaves ? ALL : FACES;
        for (Pos log : logs) {
            for (int[] delta : leafOffsets) {
                Pos next = log.add(delta[0], delta[1], delta[2]);
                scan.enqueueLeaf(next, scan.kind(next), queue);
            }
        }

        int maxLeaves = Math.multiplyExact(options.maxLogs, 8);
        int leafRadius = definition.leafRadius;
        double leafRadiusSq = (double) leafRadius * leafRadius;
        int[][] border = definition.diagonalLeaves ? ALL : FACES_FIRST;
        Pos[] neighbors = new Pos[leafOffsets.length];
        candidates:
        while (!queue.isEmpty() && leaves.size() < maxLeaves) {
            Pos p = queue.removeFirst();
            if (!nearTrunk(p, start, minY, maxY, leafRadiusSq)
                    && !nearBranch(p, branches, leafRadiusSq, leafRadius)) continue;

            // Collect neighbors during the border check, but only expand an accepted leaf.
            int count = 0;
            for (int i = 0; i < border.length; i++) {
                int[] delta = border[i];
                Pos next = p.add(delta[0], delta[1], delta[2]);
                Kind kind = scan.kind(next);
                if (kind.isLog()) continue candidates;
                if (i < leafOffsets.length && kind == Kind.LEAF) neighbors[count++] = next;
            }
            leaves.add(p);
            if (leaves.size() == maxLeaves) break;
            for (int i = 0; i < count; i++) scan.enqueueLeaf(neighbors[i], Kind.LEAF, queue);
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

