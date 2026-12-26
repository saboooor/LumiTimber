package ca.saboor.lumitimber;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.List;

/** One snapshot of player hitboxes for a single tree impact. */
final class ImpactTargets {
    private static final double RANGE = 1.6;
    private record Target(Player player, BoundingBox bounds) {}

    private final List<Target> remaining = new ArrayList<>();
    private final List<Player> hits = new ArrayList<>();

    ImpactTargets(World world) {
        for (Player player : world.getPlayers()) {
            GameMode mode = player.getGameMode();
            if (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE) {
                remaining.add(new Target(player, player.getBoundingBox()));
            }
        }
    }

    boolean complete() {
        return remaining.isEmpty();
    }

    void check(Location center) {
        BoundingBox impact = BoundingBox.of(center, RANGE, RANGE, RANGE);
        for (var it = remaining.iterator(); it.hasNext();) {
            Target target = it.next();
            if (impact.overlaps(target.bounds())) {
                hits.add(target.player());
                it.remove();
            }
        }
    }

    List<Player> hits() {
        return hits;
    }
}
