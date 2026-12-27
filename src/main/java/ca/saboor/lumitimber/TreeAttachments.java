package ca.saboor.lumitimber;

import ca.saboor.lumitimber.TreeDetector.Access;
import ca.saboor.lumitimber.TreeDetector.Pos;
import ca.saboor.lumitimber.TreeDetector.Tree;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Extra blocks supported by the detected tree, with the same placement and world bounds as detection. */
final class TreeAttachments {
    private static final Set<String> TOP = Set.of("SNOW", "SNOW_BLOCK", "POWDER_SNOW", "MOSS_CARPET", "PALE_MOSS_CARPET");
    private static final Set<String> HANGING = Set.of("WEEPING_VINES", "WEEPING_VINES_PLANT",
            "CAVE_VINES", "CAVE_VINES_PLANT", "PALE_HANGING_MOSS");
    private static final Set<String> CLIMBING = Set.of("TWISTING_VINES", "TWISTING_VINES_PLANT");
    private static final int[][] FACES = {
            {0, 1, 0}, {0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}
    };

    private TreeAttachments() {}

    static boolean tracks(String material) {
        return TOP.contains(material) || HANGING.contains(material) || CLIMBING.contains(material) || material.equals("VINE");
    }

    static Set<Pos> blocks(Access world, Tree tree, boolean destroyLeaves) {
        Set<Pos> blocks = new LinkedHashSet<>(tree.logs());
        blocks.addAll(tree.leaves());
        // Only the original tree can support attachments. Never flood-fill into neighboring structures.
        for (Pos p : List.copyOf(blocks)) {
            for (int[] face : FACES) {
                Pos next = p.add(face[0], face[1], face[2]);
                if (blocks.contains(next) || !world.available(next)) continue;
                String material = world.material(next);
                if (!destroyLeaves && tree.definition().leaves().contains(material)) continue;
                int dy = face[1];
                if (dy == 1 && TOP.contains(material)) {
                    if (!world.placed(next)) blocks.add(next);
                } else if ((dy <= 0 && material.equals("VINE")) || (dy == -1 && HANGING.contains(material))) {
                    column(world, blocks, next, material, -1);
                } else if (dy == 1 && CLIMBING.contains(material)) {
                    column(world, blocks, next, material, 1);
                }
            }
        }
        return blocks;
    }

    private static void column(Access world, Set<Pos> blocks, Pos p, String material, int step) {
        String tip = material.endsWith("_PLANT") ? material.substring(0, material.length() - "_PLANT".length()) : material;
        while (!blocks.contains(p) && world.available(p)) {
            String current = world.material(p);
            if ((!current.equals(material) && !current.equals(tip)) || world.placed(p)) break;
            blocks.add(p);
            p = p.add(0, step, 0);
        }
    }
}
