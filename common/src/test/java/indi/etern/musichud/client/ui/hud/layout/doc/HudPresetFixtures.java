package indi.etern.musichud.client.ui.hud.layout.doc;

import java.nio.file.Path;
import java.util.Map;

public final class HudPresetFixtures {
    private HudPresetFixtures() {}

    public static HudPresetRepository open(Path directory) {
        return new HudPresetRepository(directory, new HudPresetResources(Map.of()), false);
    }
}
