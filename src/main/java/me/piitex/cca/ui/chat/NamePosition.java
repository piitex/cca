package me.piitex.cca.ui.chat;

// Where a name sits around the picture, by the id saved as chat.name.position.
public enum NamePosition {
    TOP("top", "Beside picture, top"),
    MIDDLE("middle", "Beside picture, middle"),
    BOTTOM("bottom", "Beside picture, bottom"),
    ABOVE("above", "Above picture"),
    BELOW("below", "Below picture");

    private final String id;
    private final String label;

    NamePosition(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String getId() {
        return id;
    }

    public String getLabel() {
        return label;
    }

    // Anything unknown is beside the top.
    public static NamePosition fromId(String id) {
        for (NamePosition position : values()) {
            if (position.id.equalsIgnoreCase(id)) return position;
        }
        return TOP;
    }
}
