package ca.saboor.lumitimber.bedrock;

/** A 24-bit RGB value fits exactly in the client's single-precision query.variant. */
final class FoliageColor {
    static final int UNTINTED = 0xFFFFFF;

    private FoliageColor() {}

    static int pack(float[] tint) {
        return channel(tint[0]) << 16 | channel(tint[1]) << 8 | channel(tint[2]);
    }

    private static int channel(float value) {
        return Math.round(Math.clamp(value, 0f, 1f) * 255);
    }
}
