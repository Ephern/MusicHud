package indi.etern.musichud.client.ui.hud.layout.doc;

import com.google.gson.JsonParser;
import indi.etern.musichud.client.ui.hud.layout.Corners;
import indi.etern.musichud.client.ui.hud.presentation.HudSignals;
import indi.etern.musichud.client.ui.hud.presentation.ResolvedLayout;
import indi.etern.musichud.client.ui.render.SceneStyle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RadiusDocTest {
    private final HudLayoutJsonCodec codec = new HudLayoutJsonCodec();

    private HudLayoutJsonCodec.LoadResult read(String radius) {
        String json = """
                {"root":{"type":"box","id":"root","direction":"row","radius":%s,"children":[]}}
                """.formatted(radius);
        return codec.read(JsonParser.parseString(json).getAsJsonObject(), "test");
    }

    @Test
    void autoUsesArrangedAncestorCornersThroughNestedInsets() {
        var result = codec.read(JsonParser.parseString("""
                {"scale":1,"root":{"type":"box","id":"root","direction":"row",
                  "width":100,"height":40,"padding":2,"radius":[6,"25%",0,"50%"],"children":[
                    {"type":"box","id":"panel","direction":"row","radius":"auto",
                     "width":60,"height":36,"padding":1,"children":[
                      {"type":"leaf","id":"ab0123456789","kind":"cover","width":34,"height":34,"radius":"auto"}]}
                  ]}}
                """).getAsJsonObject(), "test");
        assertTrue(result.ok(), result::firstError);
        var layout = new ResolvedLayout(new SceneStyle(0, 0, 0, 0, 0), null, null);
        layout.apply(result.document());
        layout.arrange(HudSignals.ALL, 300, 200, 0);
        assertEquals(new Corners(3, 7, 0, 17), layout.style(HudElementKind.COVER).getCorners());
        layout.setScaleMultiplier(2);
        layout.arrange(HudSignals.ALL, 300, 200, 1);
        assertEquals(new Corners(6, 14, 0, 34), layout.style(HudElementKind.COVER).getCorners());
    }

    private RadiusDoc roundTrip(String radius) {
        var input = read(radius);
        assertTrue(input.ok(), input::firstError);
        var saved = JsonParser.parseString(codec.write(input.document())).getAsJsonObject();
        var output = codec.read(saved, "saved");
        assertTrue(output.ok(), output::firstError);
        RadiusDoc result = output.document().root().style().radius();
        assertEquals(input.document().root().style().radius(), result);
        return result;
    }

    @Test
    void mixedCornersScaleIndependently() {
        var radius = assertInstanceOf(RadiusDoc.PerCorner.class, roundTrip("[6,\"25%\",0,\"50%\"]"));
        assertEquals(new Corners(12, 10, 0, 20), radius.resolve(2, 40));
        assertEquals(new Corners(6, 20, 0, 40), radius.resolve(1, 80));
    }

    @Test
    void changingOnePercentLeavesOtherCornersIntact() {
        var corners = roundTrip("\"50%\"").values();
        corners[2] = RadiusDoc.Value.parse("12.5%");
        var radius = assertInstanceOf(RadiusDoc.PerCorner.class,
                RadiusDoc.of(corners[0], corners[1], corners[2], corners[3]));
        assertEquals(new Corners(20, 20, 5, 20), radius.resolve(1, 40));
        assertEquals(radius, roundTrip("[\"50%\",\"50%\",\"12.5%\",\"50%\"]"));
    }

    @Test
    void legacyRadiiStillLoad() {
        assertEquals(RadiusDoc.AUTO, roundTrip("\"auto\""));
        assertEquals(new RadiusDoc.Fixed(Corners.all(6)), roundTrip("6"));
        assertEquals(new RadiusDoc.Fixed(Corners.all(6)), roundTrip("[\"6du\"]"));
        assertEquals(new RadiusDoc.Fixed(new Corners(1, 2, 3, 4)), roundTrip("[1,2,3,4]"));
        assertEquals(new RadiusDoc.Percent(50), roundTrip("\"50%\""));
    }

    @Test
    void onlyBoxesCoversAndProgressKeepRadius() {
        var result = codec.read(JsonParser.parseString("""
                {"root":{"type":"box","id":"root","radius":6,"children":[
                  {"type":"box","id":"panel","background":{},"radius":4,"children":[]},
                  {"type":"leaf","id":"cover","radius":"auto"},
                  {"type":"leaf","id":"progress","radius":"50%"},
                  {"type":"leaf","id":"head","radius":2},
                  {"type":"leaf","id":"status","radius":2},
                  {"type":"leaf","id":"lyrics","radius":2},
                  {"type":"leaf","id":"caption","fontSize":7,"template":"hello","radius":2}
                ]}}
                """).getAsJsonObject(), "test");
        assertTrue(result.ok(), result::firstError);
        var root = result.document().root();
        assertEquals(new RadiusDoc.Fixed(Corners.all(6)), root.style().radius());
        var children = JsonParser.parseString(codec.write(result.document())).getAsJsonObject()
                .getAsJsonObject("root").getAsJsonArray("children");
        for (int i = 0; i < children.size(); i++) {
            var child = children.get(i).getAsJsonObject();
            boolean supported = switch (child.get("id").getAsString()) {
                case "panel", "cover", "progress" -> true;
                default -> false;
            };
            assertEquals(supported, child.has("radius"), child.toString());
        }
    }

    @Test
    void invalidCornersAreRejected() {
        assertFalse(read("[1,2,\"oops%\",4]").ok());
        assertFalse(read("[1,2,\"-5%\",4]").ok());
        assertFalse(read("[1,2,\"NaN%\",4]").ok());
    }
}
