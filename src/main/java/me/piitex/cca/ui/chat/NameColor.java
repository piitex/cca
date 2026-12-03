package me.piitex.cca.ui.chat;

// Where a name gets its color, by the id saved as chat.name.colorMode.
public enum NameColor {
    TEXT("text", "Theme text"),
    ACCENT("accent", "Theme accent"),
    SPEAKER("speaker", "Per character"),
    CUSTOM("custom", "Custom");

    private final String id;
    private final String label;

    NameColor(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String getId() {
        return id;
    }

    public String getLabel() {
        return label;
    }

    // Anything unknown is the text color.
    public static NameColor fromId(String id) {
        for (NameColor color : values()) {
            if (color.id.equalsIgnoreCase(id)) return color;
        }
        return TEXT;
    }
}
