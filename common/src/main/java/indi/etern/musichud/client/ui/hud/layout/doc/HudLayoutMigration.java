package indi.etern.musichud.client.ui.hud.layout.doc;

import indi.etern.musichud.client.ui.hud.layout.Corners;
import indi.etern.musichud.interfaces.ClientConfig;

import java.util.LinkedHashMap;
import java.util.Map;

/** Folds the legacy panel geometry (width/height/radius) into a layout document. */
public final class HudLayoutMigration {
    /** The legacy layout unit is {@code hudHeight / 40}. */
    private static final float DESIGN_HEIGHT = 40f;

    private HudLayoutMigration() {
    }

    public static HudLayoutDocument migrate(ClientConfig config, HudLayoutDocument base) {
        float scale = Math.max(1, config.getHudHeight()) / DESIGN_HEIGHT;
        float width = Math.max(1, config.getHudWidth()) / scale;
        float radius = Math.max(0, config.getHudCornerRadius()) / scale;
        NodeDoc.BoxDoc root = base.root();
        Map<String, Object> values = new LinkedHashMap<>(root.style().values());
        values.put("width", SizeDoc.fixed(Length.du(width)));
        values.put("radius", new RadiusDoc.Fixed(Corners.all(radius)));
        NodeDoc.BoxDoc migrated = new NodeDoc.BoxDoc(
                root.id(), root.name(), root.direction(), StyleDoc.of(values), root.children());
        return base.withScale(scale).withRoot(migrated);
    }
}
