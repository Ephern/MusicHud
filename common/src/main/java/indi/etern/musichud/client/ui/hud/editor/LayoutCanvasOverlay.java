package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Canvas;
import icyllis.modernui.graphics.Paint;
import icyllis.modernui.view.MotionEvent;
import icyllis.modernui.view.View;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import net.minecraft.client.Minecraft;

/** Selection layer of the layout editor: draws node boxes and resolves clicks. */
public final class LayoutCanvasOverlay extends View {
    private static final float HANDLE_DP = 6f;
    private static final float TOUCH_SLOP_DP = 3f;

    public interface SelectionListener {
        void onSelect(String id);
    }

    public interface ViewportListener {
        void onPan(float dxGui, float dyGui);

        void onZoom(float notches, float anchorXGui, float anchorYGui);
    }

    private final Paint strokePaint = new Paint();
    private final Paint fillPaint = new Paint();
    private HudScene.EditorSnapshot snapshot;
    private SelectionListener listener;
    private ViewportListener viewportListener;
    private String selectedId;
    private String hoveredId;
    private String pendingId;
    private float downX;
    private float downY;
    private float lastX;
    private float lastY;
    private boolean panning;

    public LayoutCanvasOverlay(Context context) {
        super(context);
        setClickable(true);
    }

    public void setSnapshot(HudScene.EditorSnapshot snapshot) {
        this.snapshot = snapshot;
        invalidate();
    }

    public void setSelectedId(String selectedId) {
        this.selectedId = selectedId;
        invalidate();
    }

    public void setSelectionListener(SelectionListener listener) {
        this.listener = listener;
    }

    public void setViewportListener(ViewportListener listener) {
        this.viewportListener = listener;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        HudScene.EditorSnapshot current = snapshot;
        if (current == null || current.hudRect() == null) {
            return;
        }
        float scale = guiScale();
        for (HudScene.EditorNode node : current.nodes()) {
            if (!node.visible()) {
                continue;
            }
            boolean selected = node.id().equals(selectedId);
            boolean hovered = node.id().equals(hoveredId);
            if (selected) {
                drawNode(canvas, current, node, scale, Theme.HUD_EDIT_BORDER_COLOR, 1.5f, true);
            } else if (hovered) {
                drawNode(canvas, current, node, scale, 0x66FFFFFF, 1f, false);
            }
        }
    }

    private void drawNode(Canvas canvas, HudScene.EditorSnapshot snapshot, HudScene.EditorNode node,
                          float scale, int color, float widthDp, boolean handles) {
        float left = (snapshot.hudRect().left + node.left()) * scale;
        float top = (snapshot.hudRect().top + node.top()) * scale;
        float width = node.width() * scale;
        float height = node.height() * scale;
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(dp(widthDp));
        strokePaint.setColor(color);
        canvas.drawRect(left, top, left + width, top + height, strokePaint);
        if (!handles) {
            return;
        }
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(color);
        float half = dp(HANDLE_DP) / 2f;
        canvas.drawRect(left - half, top - half, left + half, top + half, fillPaint);
        canvas.drawRect(left + width - half, top - half, left + width + half, top + half, fillPaint);
        canvas.drawRect(left - half, top + height - half, left + half, top + height + half, fillPaint);
        canvas.drawRect(left + width - half, top + height - half, left + width + half, top + height + half, fillPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float scale = guiScale();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                downX = lastX = event.getX();
                downY = lastY = event.getY();
                pendingId = hitTest(downX / scale, downY / scale);
                panning = false;
                return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                if (!panning) {
                    float slop = dp(TOUCH_SLOP_DP);
                    if (Math.abs(event.getX() - downX) > slop
                            || Math.abs(event.getY() - downY) > slop) {
                        panning = true;
                        pendingId = null;
                    }
                }
                if (panning && viewportListener != null && scale > 0) {
                    viewportListener.onPan((event.getX() - lastX) / scale,
                            (event.getY() - lastY) / scale);
                }
                lastX = event.getX();
                lastY = event.getY();
                return true;
            }
            case MotionEvent.ACTION_UP -> {
                if (!panning && pendingId != null && listener != null) {
                    listener.onSelect(pendingId);
                    performClick();
                }
                pendingId = null;
                panning = false;
                return true;
            }
            case MotionEvent.ACTION_CANCEL -> {
                pendingId = null;
                panning = false;
                return true;
            }
            default -> {
                return super.onTouchEvent(event);
            }
        }
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_SCROLL) {
            float notches = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (notches != 0f && viewportListener != null) {
                float scale = guiScale();
                if (scale > 0) {
                    viewportListener.onZoom(notches, event.getX() / scale, event.getY() / scale);
                }
                return true;
            }
        }
        return super.onGenericMotionEvent(event);
    }

    @Override
    public boolean onHoverEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                String hit = hitTest(event.getX() / guiScale(), event.getY() / guiScale());
                if (!java.util.Objects.equals(hit, hoveredId)) {
                    hoveredId = hit;
                    invalidate();
                }
            }
            case MotionEvent.ACTION_HOVER_EXIT -> {
                if (hoveredId != null) {
                    hoveredId = null;
                    invalidate();
                }
            }
            default -> {
            }
        }
        return super.onHoverEvent(event);
    }

    private String hitTest(float guiX, float guiY) {
        HudScene.EditorSnapshot current = snapshot;
        if (current == null || current.hudRect() == null) {
            return null;
        }
        for (int i = current.nodes().size() - 1; i >= 0; i--) {
            HudScene.EditorNode node = current.nodes().get(i);
            if (!node.visible()) {
                continue;
            }
            float left = current.hudRect().left + node.left();
            float top = current.hudRect().top + node.top();
            float width = node.width();
            float height = node.height();
            if (guiX >= left && guiX <= left + width && guiY >= top && guiY <= top + height) {
                return node.id();
            }
        }
        return null;
    }

    private static float guiScale() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 1f;
        }
        return (float) minecraft.getWindow().getGuiScale();
    }
}
