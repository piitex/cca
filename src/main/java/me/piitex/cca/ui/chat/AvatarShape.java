package me.piitex.cca.ui.chat;

// How avatars are cut, by the id saved as chat.avatar.shape. Circles and squares are rounded rectangles, the rest are polygons.
public enum AvatarShape {
    CIRCLE("circle", "Circle"),
    ROUNDED("rounded", "Rounded square"),
    SQUARE("square", "Square"),
    SQUIRCLE("squircle", "Squircle"),
    HEXAGON("hexagon", "Hexagon"),
    OCTAGON("octagon", "Octagon"),
    DIAMOND("diamond", "Diamond");

    private static final int SQUIRCLE_POINTS = 72;

    private final String id;
    private final String label;

    AvatarShape(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String getId() {
        return id;
    }

    public String getLabel() {
        return label;
    }

    // roundness is the corner radius of a rounded square, in percent of its short side.
    float radius(double width, double height, int roundness) {
        double shortSide = Math.min(width, height);
        return switch (this) {
            case CIRCLE -> (float) (shortSide / 2);
            case ROUNDED -> (float) (shortSide * Math.clamp(roundness, 0, 50) / 100.0);
            default -> 0f;
        };
    }

    // The corners as x, y pairs filling the box, or null for a shape that's a rounded rectangle.
    float[] polygon(float x, float y, float width, float height) {
        float[] unit = switch (this) {
            case SQUIRCLE -> squircle();
            case HEXAGON -> new float[]{0.5f, 0f, 1f, 0.25f, 1f, 0.75f, 0.5f, 1f, 0f, 0.75f, 0f, 0.25f};
            case OCTAGON -> new float[]{0.29f, 0f, 0.71f, 0f, 1f, 0.29f, 1f, 0.71f, 0.71f, 1f, 0.29f, 1f, 0f, 0.71f, 0f, 0.29f};
            case DIAMOND -> new float[]{0.5f, 0f, 1f, 0.5f, 0.5f, 1f, 0f, 0.5f};
            default -> null;
        };
        if (unit == null) return null;
        for (int i = 0; i < unit.length; i += 2) {
            unit[i] = x + unit[i] * width;
            unit[i + 1] = y + unit[i + 1] * height;
        }
        return unit;
    }

    // A superellipse, between a circle and a square.
    private static float[] squircle() {
        float[] points = new float[SQUIRCLE_POINTS * 2];
        for (int i = 0; i < SQUIRCLE_POINTS; i++) {
            double angle = 2 * Math.PI * i / SQUIRCLE_POINTS;
            double cos = Math.cos(angle), sin = Math.sin(angle);
            points[i * 2] = (float) (0.5 + 0.5 * Math.signum(cos) * Math.sqrt(Math.abs(cos)));
            points[i * 2 + 1] = (float) (0.5 + 0.5 * Math.signum(sin) * Math.sqrt(Math.abs(sin)));
        }
        return points;
    }

    // Anything unknown is a circle.
    public static AvatarShape fromId(String id) {
        for (AvatarShape shape : values()) {
            if (shape.id.equalsIgnoreCase(id)) return shape;
        }
        return CIRCLE;
    }
}
