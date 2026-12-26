package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

final class CanopyContact {
    private CanopyContact() {}

    /** Test the leading lower corner once, before the fall starts. */
    static float limit(Location pivot, Vector direction, Vector3f offset, float limit) {
        if (offset.y <= 0 || pivot.getBlockY() <= pivot.getWorld().getMinHeight()) return limit;
        double dx = direction.getX(), dz = direction.getZ();
        double x = offset.x + leadingSide(dx);
        double z = offset.z + leadingSide(dz);
        double forward = x * dx + z * dz;
        if (forward <= 0) return limit;

        // At floor contact, height*cos(angle) - forward*sin(angle) = 0.
        double angle = Math.atan2(offset.y, forward);
        if (angle >= limit) return limit;
        double travel = Math.hypot(offset.y, forward) - forward;
        int bx = (int) Math.floor(pivot.getX() + x + dx * travel);
        int bz = (int) Math.floor(pivot.getZ() + z + dz * travel);
        World world = pivot.getWorld();
        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) return limit;
        BlockData ground = world.getBlockAt(bx, pivot.getBlockY() - 1, bz).getBlockData();
        if (!ground.isFaceSturdy(BlockFace.UP, BlockSupport.FULL)) return limit;
        // Low branches should not leave a tree almost upright.
        return (float) Math.max(Math.PI / 4, angle);
    }

    private static double leadingSide(double direction) {
        return Math.abs(direction) < 1e-7 ? 0.5 : direction > 0 ? 1 : 0;
    }
}
