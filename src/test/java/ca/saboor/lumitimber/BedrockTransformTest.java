package ca.saboor.lumitimber;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BedrockTransformTest {
    private final BedrockTreeRenderer renderer = new BedrockTreeRenderer(null);

    @Test
    void sharesRotationAcrossPiecesButKeepsFrameArraysAndChangingAnglesIndependent() {
        int[] conversions = {0};
        Quaternionf rotation = new Quaternionf() {
            @Override public Vector3f getEulerAnglesXYZ(Vector3f dest) {
                conversions[0]++;
                return super.getEulerAnglesXYZ(dest);
            }
        };
        rotation.rotationZ(0.7f);
        float[] first = renderer.frame(rotation, new float[]{0.2f, 0.4f, 0.1f});
        for (int i = 0; i < 200; i++) {
            float[] frame = renderer.frame(rotation, new float[]{1, 1, 1});
            assertEquals(first[5], frame[5]);
            frame[5] = 0;
        }
        assertEquals(1, conversions[0]);
        assertEquals(0.2f, first[6]);
        rotation.rotationZ(1.1f);
        assertEquals(-Math.toDegrees(1.1), renderer.frame(rotation, new float[]{1, 1, 1})[5], 0.0001);
        assertEquals(2, conversions[0]);
        assertEquals(-Math.toDegrees(0.7), first[5], 0.0001);
    }

    @Test
    void everyAnimationFrameIncludesTheCapturedBiomeRgb() {
        float[] forest = {0x59 / 255f, 0xAE / 255f, 0x30 / 255f};
        for (float angle : new float[]{0, 30, 60, 88}) {
            float[] frame = renderer.frame(new Quaternionf().rotationX((float) Math.toRadians(angle)), forest);
            assertEquals(9, frame.length);
            for (int i = 0; i < 3; i++) {
                assertEquals(0, frame[i]);
                assertEquals(forest[i], frame[6 + i]);
            }
            assertEquals(-angle, frame[3], 0.0001);
            frame[6] = 0;
            assertEquals(0x59 / 255f, forest[0]);
        }
    }

    @Test
    void worldCarrierCenterFallsTowardsEveryServerHeading() {
        for (int heading = 0; heading < 360; heading += 15) {
            double radians = Math.toRadians(heading);
            Vector3f direction = new Vector3f((float) Math.sin(radians), 0, (float) Math.cos(radians));
            Quaternionf rotation = new Quaternionf().rotationAxis((float) Math.toRadians(60),
                    new Vector3f(direction.z, 0, -direction.x));
            Vector3f center = BedrockTreeRenderer.center(new Vector3f(-0.5f, 9.5f, -0.5f), rotation);
            assertEquals(10 * Math.sin(Math.toRadians(60)), center.dot(direction), 0.0001);
            assertEquals(5, center.y, 0.0001);
            assertEquals(10, center.length(), 0.0001);
        }
    }

    @Test
    void convertedCubeVerticesMatchJavaAcrossDirectionsAndBounceAngles() {
        for (int heading = 0; heading < 360; heading += 45) {
            double radians = Math.toRadians(heading);
            Vector3f axis = new Vector3f((float) Math.cos(radians), 0, (float) -Math.sin(radians));
            for (float angle : new float[]{0, 23, 60, 83.5f, 88}) {
                Quaternionf javaRotation = new Quaternionf().rotationAxis((float) Math.toRadians(angle), axis);
                Vector3f offset = new Vector3f(2.5f, 8, -3.5f);
                float[] converted = BedrockTreeRenderer.transform(offset, javaRotation);
                Quaternionf modelRotation = new Quaternionf().rotationXYZ(
                        (float) Math.toRadians(converted[3]),
                        (float) Math.toRadians(converted[4]),
                        (float) Math.toRadians(converted[5]));
                for (int x = 0; x <= 1; x++) for (int y = 0; y <= 1; y++) for (int z = 0; z <= 1; z++) {
                    Vector3f expected = javaRotation.transform(new Vector3f(offset).add(x, y, z));
                    Vector3f model = modelRotation.transform(new Vector3f(-16 * (x - 0.5f), 16 * (y - 0.5f), -16 * (z - 0.5f)))
                            .add(converted[0], converted[1], converted[2]);
                    assertEquals(expected.x, -model.x / 16, 0.0001);
                    assertEquals(expected.y, model.y / 16, 0.0001);
                    assertEquals(expected.z, -model.z / 16, 0.0001);
                }
            }
        }
    }
}
