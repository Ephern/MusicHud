package indi.etern.musichud.client.ui.hud.layout.doc;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.utils.ClientDataFileStore;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Layout presets: built-in ones ship in the jar, user copies live in {@code music-hud/layout}.
 * A user copy shadows the built-in preset with the same id.
 */
public final class HudPresetRepository {
    public static final String DEFAULT_ID = "default";
    private static final List<String> BUILT_IN = List.of(DEFAULT_ID);
    private static final Path USER_DIR = Paths.get("music-hud", "layout");
    private static final String RESOURCE_DIR = "/assets/music_hud/hud/layout/";

    public record Preset(String id, boolean builtIn) {
    }

    private HudPresetRepository() {
    }

    public static List<Preset> list() {
        List<Preset> presets = new ArrayList<>();
        List<String> userIds = new ArrayList<>();
        if (Files.isDirectory(USER_DIR)) {
            try (var stream = Files.list(USER_DIR)) {
                stream.filter(path -> path.getFileName().toString().endsWith(".json"))
                        .forEach(path -> userIds.add(stripExtension(path.getFileName().toString())));
            } catch (IOException ignored) {
            }
        }
        for (String id : BUILT_IN) {
            presets.add(new Preset(id, !userIds.contains(id)));
        }
        for (String id : userIds) {
            if (!BUILT_IN.contains(id)) {
                presets.add(new Preset(id, false));
            }
        }
        return presets;
    }

    public static Path userPath(String id) {
        return USER_DIR.resolve(id + ".json");
    }

    public static boolean hasUserCopy(String id) {
        return Files.isRegularFile(userPath(id));
    }

    public static HudLayoutJsonCodec.LoadResult load(String id) {
        String text = readText(id);
        if (text == null) {
            return new HudLayoutJsonCodec.LoadResult(null,
                    List.of(LayoutIssue.error("$", "layout '" + id + "' not found")));
        }
        try {
            JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            return new HudLayoutJsonCodec().read(json, id);
        } catch (RuntimeException e) {
            return new HudLayoutJsonCodec.LoadResult(null,
                    List.of(LayoutIssue.error("$", "malformed layout '" + id + "': " + e.getMessage())));
        }
    }

    public static boolean save(String id, HudLayoutDocument document) {
        return ClientDataFileStore.writeString(userPath(id), new HudLayoutJsonCodec().write(document));
    }

    public static boolean delete(String id) {
        return ClientDataFileStore.delete(userPath(id));
    }

    private static String readText(String id) {
        Path user = userPath(id);
        if (Files.isRegularFile(user)) {
            try {
                return Files.readString(user, StandardCharsets.UTF_8);
            } catch (IOException e) {
                HudLog.error("Failed to read layout {}", user, e);
            }
        }
        if (!BUILT_IN.contains(id)) {
            return null;
        }
        try (InputStream stream = MusicHud.getResourceAsStream(RESOURCE_DIR + id + ".json")) {
            if (stream == null) {
                return null;
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            HudLog.error("Failed to read built-in layout {}", id, e);
            return null;
        }
    }

    private static String stripExtension(String name) {
        return name.substring(0, name.length() - ".json".length());
    }

    private static final class HudLog {
        private static final org.apache.logging.log4j.Logger LOGGER = MusicHud.getLogger(HudPresetRepository.class);

        static void error(String message, Object argument, Throwable throwable) {
            LOGGER.error(message, argument, throwable);
        }
    }
}
