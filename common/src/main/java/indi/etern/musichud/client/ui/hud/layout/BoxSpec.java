package indi.etern.musichud.client.ui.hud.layout;

import java.util.List;

public record BoxSpec(FlexDirection direction, String id, BoxStyleSpec style,
                      List<LayoutSpec> children) implements LayoutSpec {
    public BoxSpec {
        children = List.copyOf(children);
    }
}
