package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.graphics.RectF;
import icyllis.modernui.widget.LinearLayout;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository;

/** Panel scaffolding owned by the config screen while the layout editor is open. */
public interface HudEditorPanelHost {
    /** Left panel content, already swapped in and visible. */
    LinearLayout structureContainer();

    /** Right panel content, already swapped in and visible (sliding in). */
    LinearLayout inspectorContainer();

    void beginEditorExit(HudPresetRepository repository, RectF finalHudGuiRect);

    /** Stops the panel scroll view from stealing a tree drag. */
    void setPanelDragLocked(boolean locked);

    /** Forces both rails to repaint after their content was rebuilt. */
    void invalidateRails();

    /**
     * Scrolls the structure rail towards {@code rawY} while a drag is held near an edge.
     *
     * @return the applied scroll delta in pixels (positive scrolls the content up)
     */
    int autoScrollStructure(float rawY);

    /** Canvas rect in GUI units between the two panels. */
    RectF canvasRectGui(float guiScale);
}
