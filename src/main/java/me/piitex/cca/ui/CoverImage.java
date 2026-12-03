package me.piitex.cca.ui;

import me.piitex.engine.gl.renderer.Renderer;
import me.piitex.engine.ui.overlays.Overlay;
import org.jetbrains.skia.Image;

// A picture that fills its box without being stretched, what doesn't fit is cut off evenly on both sides.
// The engine's ImageOverlay stretches to the box, which squashes a square icon on a tall card.
final class CoverImage extends Overlay {
    private final Image image;
    private final float radius;

    CoverImage(Image image, double width, double height, float radius) {
        this.image = image;
        this.radius = radius;
        setWidth(width);
        setHeight(height);
    }

    @Override
    public void render(Renderer renderer) {
        if (!isEnabled()) return;
        double scale = Math.max(getWidth() / image.getWidth(), getHeight() / image.getHeight());
        double drawnWidth = image.getWidth() * scale, drawnHeight = image.getHeight() * scale;

        renderer.pushClip((float) getX(), (float) getY(), (float) getWidth(), (float) getHeight(), radius);
        renderer.drawImage(image, (float) (getX() + (getWidth() - drawnWidth) / 2.0), (float) (getY() + (getHeight() - drawnHeight) / 2.0),
                (float) drawnWidth, (float) drawnHeight, 0f, 1f);
        renderer.popClip();
    }
}
