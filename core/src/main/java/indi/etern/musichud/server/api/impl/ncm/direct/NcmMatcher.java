package indi.etern.musichud.server.api.impl.ncm.direct;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import indi.etern.musichud.MusicHud;
import org.apache.logging.log4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;

// Source matching ported from @neteasecloudmusicapienhanced/unblockmusic-utils modules/*.
// The heavyweight `unm` source (@unblockneteasemusic/server pyncmd/bodian/qq matching) is not ported;
// it returns no URL here, matching runs through the other sources first anyway.
public final class NcmMatcher {
    private static final Logger LOGGER = MusicHud.getLogger(NcmMatcher.class);
    private static final HttpClient HTTP_NO_REDIRECT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10))
            .executor(Executors.newVirtualThreadPerTaskExecutor())
            .build();
    private static final HttpClient HTTP_FOLLOW = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .executor(Executors.newVirtualThreadPerTaskExecutor())
            .build();

    private interface Source {
        String name();

        String match(String id) throws Exception;
    }

    private record Resp(int status, Optional<String> location, String body) {
    }

    private NcmMatcher() {
    }

    public static String matchID(String id, String source, boolean flacEnabled) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        List<Source> sources = sources(flacEnabled);
        if (source != null && !source.isEmpty()) {
            for (Source candidate : sources) {
                if (candidate.name().equals(source)) {
                    try {
                        return candidate.match(id);
                    } catch (Exception e) {
                        LOGGER.debug("unblock source {} failed for {}: {}", source, id, e.getMessage());
                        return null;
                    }
                }
            }
            return null;
        }
        for (Source candidate : sources) {
            try {
                String url = candidate.match(id);
                if (url != null && !url.isEmpty()) {
                    return url;
                }
            } catch (Exception e) {
                LOGGER.debug("unblock source {} failed for {}: {}", candidate.name(), id, e.getMessage());
            }
        }
        return null;
    }

    private static List<Source> sources(boolean flacEnabled) {
        List<Source> list = new ArrayList<>();
        list.add(new Source() {
            @Override
            public String name() {
                return "byfuns";
            }

            @Override
            public String match(String id) throws Exception {
                String br = flacEnabled ? "lossless" : "exhigh";
                Resp resp = getNoRedirect("https://api.byfuns.top/1/?id=" + id + "&level=" + br);
                if (resp.location().isPresent()) {
                    return resp.location().get();
                }
                String trimmed = resp.body().trim();
                return trimmed.startsWith("http") ? trimmed : null;
            }
        });
        list.add(new Source() {
            @Override
            public String name() {
                return "ddyr";
            }

            @Override
            public String match(String id) throws Exception {
                String br = flacEnabled ? "hires" : "standard";
                Resp resp = getFollow("https://yy.zddyr.top/lx/api/?source=netease&songmid=" + id + "&quality=" + br);
                JsonObject json = parseObjectOrNull(resp.body());
                if (json != null && json.has("url") && !json.get("url").isJsonNull()) {
                    return json.get("url").getAsString();
                }
                return null;
            }
        });
        list.add(new Source() {
            @Override
            public String name() {
                return "gdmusic";
            }

            @Override
            public String match(String id) throws Exception {
                String br = flacEnabled ? "999" : "320";
                Resp resp = getFollow("https://music-api.gdstudio.xyz/api.php?types=url&source=netease&id=" + id + "&br=" + br);
                JsonObject json = parseObjectOrNull(resp.body());
                if (json != null && json.has("url") && !json.get("url").isJsonNull()) {
                    return json.get("url").getAsString();
                }
                return null;
            }
        });
        list.add(new Source() {
            @Override
            public String name() {
                return "msls";
            }

            @Override
            public String match(String id) throws Exception {
                String url = "https://api.msls1441.com/?type=url&id=" + id;
                try {
                    Resp resp = getNoRedirect(url);
                    if (resp.location().isPresent()) {
                        return resp.location().get();
                    }
                    JsonObject json = parseObjectOrNull(resp.body());
                    if (json != null && json.has("url") && !json.get("url").isJsonNull()) {
                        return json.get("url").getAsString();
                    }
                    return null;
                } catch (Exception e) {
                    Resp resp = getFollow(url);
                    String trimmed = resp.body().trim();
                    return trimmed.startsWith("http") ? trimmed : null;
                }
            }
        });
        list.add(new Source() {
            @Override
            public String name() {
                return "oi";
            }

            @Override
            public String match(String id) throws Exception {
                Resp resp = getFollow("https://oiapi.net/api/Music_163?id=" + id);
                JsonObject json = parseObjectOrNull(resp.body());
                if (json != null && json.has("data") && json.get("data").isJsonArray()
                        && !json.getAsJsonArray("data").isEmpty()) {
                    JsonObject first = json.getAsJsonArray("data").get(0).getAsJsonObject();
                    if (first.has("url") && !first.get("url").isJsonNull()) {
                        return first.get("url").getAsString();
                    }
                }
                return null;
            }
        });
        list.add(new Source() {
            @Override
            public String name() {
                return "qijieya";
            }

            @Override
            public String match(String id) throws Exception {
                String url = "https://api.qijieya.cn/meting/?type=url&id=" + id;
                try {
                    Resp resp = getNoRedirect(url);
                    if (resp.location().isPresent()) {
                        return resp.location().get();
                    }
                    JsonObject json = parseObjectOrNull(resp.body());
                    if (json != null && json.has("url") && !json.get("url").isJsonNull()) {
                        return json.get("url").getAsString();
                    }
                    return null;
                } catch (Exception e) {
                    Resp resp = getFollow(url);
                    String trimmed = resp.body().trim();
                    return trimmed.startsWith("http") ? trimmed : null;
                }
            }
        });
        list.add(new Source() {
            @Override
            public String name() {
                return "unm";
            }

            @Override
            public String match(String id) {
                return null;
            }
        });
        return list;
    }

    private static Resp getNoRedirect(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        HttpResponse<String> response = HTTP_NO_REDIRECT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 400) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        return new Resp(response.statusCode(), response.headers().firstValue("Location"), response.body());
    }

    private static Resp getFollow(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        HttpResponse<String> response = HTTP_FOLLOW.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Resp(response.statusCode(), response.headers().firstValue("Location"), response.body());
    }

    private static JsonObject parseObjectOrNull(String body) {
        try {
            var element = JsonParser.parseString(body);
            return element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (Exception e) {
            return null;
        }
    }
}
