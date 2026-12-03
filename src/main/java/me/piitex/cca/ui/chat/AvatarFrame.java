package me.piitex.cca.ui.chat;

import me.piitex.cca.ui.Components;
import me.piitex.engine.gl.renderer.Renderer;
import me.piitex.engine.gl.renderer.SkiaRenderer;
import me.piitex.engine.ui.Element;
import me.piitex.engine.ui.color.Color;
import me.piitex.engine.ui.containers.Container;
import org.jetbrains.skia.Canvas;
import org.jetbrains.skia.ClipMode;
import org.jetbrains.skia.Path;
import org.jetbrains.skia.PathBuilder;
import org.jetbrains.skia.impl.Managed;

// Cuts an avatar to its shape and draws the border around it. The border and the gap inside it come out of the
// avatar's own size, so the message layout is the same with or without them. Children are square, the cut is done here.
final class AvatarFrame extends Container {

    private final AvatarShape shape;
    private final int roundness;
    private final float border;
    private final float inset;
    private final Color borderColor;

    AvatarFrame(double width, double height, AvatarLook look, Color borderColor) {
        super(width, height);
        Components.clearStyle(this);
        double shortSide = Math.min(width, height);
        this.shape = look.shape();
        this.roundness = look.roundness();
        this.border = (float) Math.clamp(look.borderWidth(), 0, shortSide / 4);
        this.inset = border > 0 ? border + (float) Math.clamp(look.borderGap(), 0, shortSide / 6) : 0f;
        this.borderColor = borderColor;
    }

    double innerWidth() {
        return getWidth() - 2 * inset;
    }

    double innerHeight() {
        return getHeight() - 2 * inset;
    }

    // Places an element over the part inside the border, innerWidth by innerHeight.
    void addInside(Element element) {
        element.setPosition(inset, inset);
        addElement(element);
    }

    @Override
    public void render(Renderer renderer) {
        if (!isEnabled()) return;
        float x = (float) getX(), y = (float) getY(), width = (float) getWidth(), height = (float) getHeight();
        float outerRadius = shape.radius(width, height, roundness);

        float[] cut = shape.polygon(x + inset, y + inset, width - 2 * inset, height - 2 * inset);
        if (cut == null) {
            // Concentric with the border's corners.
            renderer.pushClip(x + inset, y + inset, width - 2 * inset, height - 2 * inset, Math.max(0f, outerRadius - inset));
            super.render(renderer);
            renderer.popClip();
        } else if (renderer instanceof SkiaRenderer skia && skia.getCanvas() != null) {
            Canvas canvas = skia.getCanvas();
            canvas.save();
            clip(canvas, cut);
            super.render(renderer);
            canvas.restore();
        } else {
            super.render(renderer);
        }

        if (border <= 0) return;
        // The line is centered on its path, so the path is half a line in from the edge.
        float half = border / 2;
        float[] outline = shape.polygon(x + half, y + half, width - border, height - border);
        if (outline == null) {
            renderer.drawBorder(x + half, y + half, width - border, height - border, borderColor, border, Math.max(0f, outerRadius - half));
        } else {
            renderer.drawPolygonOutline(outline, outline.length / 2, borderColor, border);
        }
    }

    private static void clip(Canvas canvas, float[] points) {
        try (PathBuilder builder = new PathBuilder()) {
            builder.moveTo(points[0], points[1]);
            for (int i = 2; i < points.length; i += 2) {
                builder.lineTo(points[i], points[i + 1]);
            }
            builder.closePath();
            // Closed through its Managed superclass, the way the engine does it.
            Path path = builder.detach();
            Managed handle = path;
            try {
                canvas.clipPath(path, ClipMode.INTERSECT, true);
            } finally {
                handle.close();
            }
        }
    }
}
