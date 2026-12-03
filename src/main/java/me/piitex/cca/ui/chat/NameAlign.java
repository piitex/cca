package me.piitex.cca.ui.chat;

// How a name lines up in the room it has, by the id saved as chat.name.align.
public enum NameAlign {
    LEFT("left", "Left", 0),
    CENTER("center", "Center", 0.5),
    RIGHT("right", "Right", 1);

    private final String id;
    private final String label;
    private final double share;

    NameAlign(String id, String label, double share) {
        this.id = id;
        this.label = label;
        this.share = share;
    }

    public String getId() {
        return id;
    }

    public String getLabel() {
        return label;
    }

    // How far from the left of room something this wide starts. Never negative, so a long name stays put.
    double offset(double room, double width) {
        return Math.max(0, (room - width) * share);
    }

    // Anything unknown is left.
    public static NameAlign fromId(String id) {
        for (NameAlign align : values()) {
            if (align.id.equalsIgnoreCase(id)) return align;
        }
        return LEFT;
    }
}
