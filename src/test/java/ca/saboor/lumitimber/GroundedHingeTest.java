package ca.saboor.lumitimber;

import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GroundedHingeTest {
    private static TimberAnimation.Piece block(int x, int y, int z, boolean log) {
        return new TimberAnimation.Piece(new Location(null, x, y, z), null, List.of(), log);
    }

    @Test
    void bottomCornersStayAboveTheCutPlaneAcrossHeadingsAndTrunkSizes() {
        for (int width : new int[]{1, 2}) {
            var base = new ArrayList<TimberAnimation.Piece>();
            for (int x = 0; x < width; x++) for (int z = 0; z < width; z++) base.add(block(x, 64, z, true));
            for (var cut : base) {
                Location stump = cut.source().clone().add(0.5, 0, 0.5);
                for (int heading = 0; heading < 360; heading += 15) {
                    double yaw = Math.toRadians(heading);
                    Vector direction = new Vector(Math.cos(yaw), 0, Math.sin(yaw));
                    Location hinge = stump.clone().add(TimberAnimation.hingeOffset(stump, direction, base));
                    Vector3f axis = new Vector3f((float) direction.getZ(), 0, (float) -direction.getX());
                    for (int degrees = 0; degrees <= 90; degrees += 5) {
                        Quaternionf q = new Quaternionf().rotationAxis((float) Math.toRadians(degrees), axis);
                        float lowest = Float.POSITIVE_INFINITY;
                        for (int x = 0; x <= width; x++) for (int z = 0; z <= width; z++) {
                            Vector3f corner = new Vector3f((float) (x - hinge.getX()), 0, (float) (z - hinge.getZ()));
                            lowest = Math.min(lowest, q.transform(corner).y);
                        }
                        assertEquals(0, lowest, 0.00001);
                    }
                }
            }
        }
    }

    @Test
    void aWideTrunkCanUseDifferentChunksForItsHingeAndStumpDrops() {
        Location stump = new Location(null, -0.5, 64, 15.5);
        var base = List.of(block(-1, 64, 15, true), block(0, 64, 15, true),
                block(-1, 64, 16, true), block(0, 64, 16, true));
        Location hinge = stump.clone().add(TimberAnimation.hingeOffset(stump, new Vector(1, 0, 1).normalize(), base));

        assertTrue(TimberAnimation.usesChunk(hinge, stump, 0, 1));
        assertTrue(TimberAnimation.usesChunk(hinge, stump, -1, 0));
        assertFalse(TimberAnimation.usesChunk(hinge, stump, 0, 0));
    }

    @Test
    void leavesAndHigherOrDistantBranchesCannotPushThePivotIntoAnotherChunk() {
        Location stump = new Location(null, -0.5, 64, 15.5);
        List<TimberAnimation.Piece> pieces = List.of(block(-1, 64, 15, true), block(0, 64, 15, false),
                block(0, 65, 16, true), block(2, 64, 17, true));
        Location hinge = stump.clone().add(TimberAnimation.hingeOffset(stump, new Vector(1, 0, 1).normalize(), pieces));
        assertEquals(-1, hinge.getBlockX());
        assertEquals(15, hinge.getBlockZ());
    }
}
