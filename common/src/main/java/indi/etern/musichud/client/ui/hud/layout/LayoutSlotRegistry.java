package indi.etern.musichud.client.ui.hud.layout;

import java.util.HashMap;
import java.util.Map;

/** Maps layout element ids to their layout target and optional custom measure function. */
public final class LayoutSlotRegistry {
    private final Map<String, Slot> slots = new HashMap<>();
    private final Map<String, LayoutTarget> boxTargets = new HashMap<>();

    public void register(String elementId, LayoutTarget target) {
        register(elementId, target, null);
    }

    public void register(String elementId, LayoutTarget target, MeasureFunction measure) {
        if (slots.putIfAbsent(elementId, new Slot(target, measure)) != null) {
            throw new IllegalArgumentException("Duplicate layout element: " + elementId);
        }
    }

    /** Box targets receive the arranged bounds too, e.g. the box that owns the background. */
    public void registerBox(String boxId, LayoutTarget target) {
        if (boxTargets.putIfAbsent(boxId, target) != null) {
            throw new IllegalArgumentException("Duplicate layout box: " + boxId);
        }
    }

    public Slot slot(String elementId) {
        return slots.get(elementId);
    }

    public LayoutTarget boxTarget(String boxId) {
        return boxId == null ? null : boxTargets.get(boxId);
    }

    public record Slot(LayoutTarget target, MeasureFunction measure) {
    }
}
