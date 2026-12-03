package me.piitex.cca.ui.chat;

// Where an avatar's border gets its color, by the id saved as chat.avatar.borderColorMode.
public enum AvatarBorderColor {
    ACCENT("accent", "Theme accent"),
    SPEAKER("speaker", "Per character"),
    CUSTOM("custom", "Custom");

    private final String id;
    private final String label;

    AvatarBorderColor(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String getId() {
        return id;
    }

    public String getLabel() {
        return label;
    }

    // Anything unknown is the accent.
    public static AvatarBorderColor fromId(String id) {
        for (AvatarBorderColor color : values()) {
            if (color.id.equalsIgnoreCase(id)) return color;
        }
        return ACCENT;
    }
}
