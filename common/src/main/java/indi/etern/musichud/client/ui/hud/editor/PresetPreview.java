package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Canvas;
import icyllis.modernui.graphics.Paint;
import icyllis.modernui.view.View;
import indi.etern.musichud.client.ui.hud.layout.doc.*;
import indi.etern.musichud.client.ui.hud.presentation.HudSignals;
import indi.etern.musichud.client.ui.hud.presentation.ResolvedLayout;
import indi.etern.musichud.client.ui.render.SceneStyle;
import org.jetbrains.annotations.NotNull;

/** Fixed sample content and real layout geometry, without a renderer or texture per card. */
final class PresetPreview extends View {
    private static final HudTextMetrics METRICS = new HudTextMetrics() {
        public float displayWidth(String text, float size) { return text.length() * size * .56f; }
        public float lyricsHeight(float line, float sub, float spacing) { return line + sub + spacing; }
    };
    private final Paint paint = new Paint();
    private final ResolvedLayout layout = new ResolvedLayout(new SceneStyle(0, 0, 0, 0, 0), METRICS,
            s -> s.replace("{name}", "Midnight on the water").replace("{artists}", "Music HUD"));
    private float scale, dx, dy;

    PresetPreview(Context context, HudLayoutDocument doc) {
        super(context);
        update(doc);
    }

    void update(HudLayoutDocument doc) {
        if (doc.equals(layout.document())) return;
        layout.apply(doc);
        layout.snapAnimations();
        layout.arrange(HudSignals.ALL, 360, 180, 0, true);
        invalidate();
    }

    @Override protected void onDraw(@NotNull Canvas canvas) {
        float w = Math.max(1, layout.contentWidth()), h = Math.max(1, layout.contentHeight());
        scale = Math.min(getWidth() / Math.max(128, w), getHeight() / Math.max(52, h));
        dx = (getWidth() - w * scale) / 2;
        dy = (getHeight() - h * scale) / 2;
        drawNode(canvas, layout.document().root());
    }

    private void drawNode(Canvas canvas, NodeDoc node) {
        var geometry = layout.tree().node(node.id());
        if (geometry == null || !geometry.isLayoutVisible()) return;
        float x = dx + geometry.getX() * scale, y = dy + geometry.getY() * scale;
        float w = geometry.getWidth() * scale, h = geometry.getHeight() * scale;
        if (w <= 0 || h <= 0) return;
        float radius = node.style().radius() instanceof RadiusDoc.Auto ? Math.min(w, h) * .18f :
                node.style().radius().values()[0].resolve(scale * layout.document().scale(), Math.min(w, h));
        if (node instanceof NodeDoc.BoxDoc box) {
            if (node.style().background() != null) {
                paint.setColor(0x99536184);
                canvas.drawRoundRect(x, y, x + w, y + h, radius, paint);
            }
            for (var child : box.children()) drawNode(canvas, child);
            return;
        }
        switch (((NodeDoc.LeafDoc) node).kind()) {
            case COVER, HEAD, STATUS -> {
                paint.setColor(0xff89b7d4);
                canvas.drawRoundRect(x, y, x + w, y + h, radius, paint);
                paint.setColor(0xff33517b);
                canvas.drawCircle(x + w / 2, y + h / 2, Math.min(w, h) * .29f, paint);
            }
            case PROGRESS -> {
                paint.setColor(0x55ffffff);
                canvas.drawRoundRect(x, y, x + w, y + h, radius, paint);
                paint.setColor(0xff92e2cd);
                canvas.drawRoundRect(x, y, x + w * .6f, y + h, radius, paint);
            }
            default -> {
                ColorDoc color = node.style().color("textColor");
                paint.setColor(color == null ? 0xcceef5ff : color.value());
                canvas.drawRoundRect(x, y + h * .27f, x + w * .85f, y + h * .73f, h * .2f, paint);
            }
        }
    }
}
