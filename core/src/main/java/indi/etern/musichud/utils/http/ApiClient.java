package indi.etern.musichud.utils.http;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.interfaces.PostProcessable;
import indi.etern.musichud.server.api.UrlMeta;
import indi.etern.musichud.server.api.impl.ncm.direct.NcmDispatcher;
import indi.etern.musichud.utils.JsonUtil;
import lombok.SneakyThrows;
import org.apache.logging.log4j.Logger;

import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

// In-process replacement for the former localhost API server: requests are dispatched
// directly to the NCM upstream by NcmDispatcher (see impl/ncm/direct).
public class ApiClient {
    public static final HttpClient CLIENT;
    private static final int maxTrial = 5;
    private static final Set<String> COOKIE_ATTRIBUTE_NAMES = Set.of(
            "max-age", "expires", "path", "domain", "secure", "httponly", "samesite"
    );
    private static final Logger LOGGER = MusicHud.getLogger(ApiClient.class);

    static {
        CLIENT = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10))
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .build();
    }

    @SneakyThrows
    public static <T> T post(UrlMeta<T> urlMeta, Object requestBody, String formattedUserCookie) {
        JsonObject query = toQuery(requestBody);
        return execute(urlMeta, false, query, formattedUserCookie);
    }

    @SneakyThrows
    public static <T> T get(UrlMeta<T> urlMeta, String formattedUserCookie) {
        return execute(urlMeta, true, new JsonObject(), formattedUserCookie);
    }

    private static JsonObject toQuery(Object requestBody) {
        if (requestBody == null) {
            return new JsonObject();
        }
        JsonElement payload = requestBody instanceof JsonElement element ? element : JsonUtil.gson.toJsonTree(requestBody);
        if (!(payload instanceof JsonObject jsonObject)) {
            throw new IllegalStateException("Request body must serialize to a JSON object");
        }
        return jsonObject;
    }

    @SneakyThrows
    private static <T> T execute(UrlMeta<T> urlMeta, boolean isGet, JsonObject query, String formattedUserCookie) {
        String userCookie = cleanCookie(formattedUserCookie);
        T result = null;
        int trial = 0;
        do {
            trial++;
            if (trial != 1) {
                //noinspection BusyWait
                Thread.sleep(500);
            }
            JsonObject responseBody;
            try {
                LOGGER.debug("{} \"{}\"", isGet ? "GET" : "POST", urlMeta.url());
                responseBody = NcmDispatcher.dispatch(urlMeta.url(), query.deepCopy(), userCookie);
            } catch (JsonSyntaxException e) {
                LOGGER.error("Failed to parse response of {}", urlMeta.url(), e);
                throw e;
            }
            int code = NcmDispatcher.codeOf(responseBody);
            Set<Integer> allowedHttpCodes = urlMeta.allowedHttpCodes();
            boolean accepted = isGet
                    ? code == 200
                    : allowedHttpCodes == null || allowedHttpCodes.contains(code);
            if (accepted || trial == maxTrial || !urlMeta.autoRetry()) {
                if (urlMeta.deserializationType().equals(String.class)) {
                    //noinspection unchecked
                    result = (T) responseBody.toString();
                } else {
                    result = JsonUtil.gson.fromJson(responseBody, urlMeta.deserializationType());
                }
            }
        } while (result == null && trial < maxTrial && urlMeta.autoRetry());
        if (result instanceof PostProcessable postProcessable) {
            postProcessable.postProcess();
        }
        return result;
    }

    private static String cleanCookie(String rawCookie) {
        if (rawCookie == null || rawCookie.isEmpty()) {
            return "";
        }
        return Arrays.stream(rawCookie.split(";+"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .filter(s -> {
                    int eqIdx = s.indexOf('=');
                    if (eqIdx <= 0) {
                        return false;
                    }
                    String name = s.substring(0, eqIdx).trim().toLowerCase(Locale.ROOT);
                    return !COOKIE_ATTRIBUTE_NAMES.contains(name);
                })
                .collect(Collectors.joining("; "));
    }

    public static boolean checkUrlAvailable(String urlString, int timeoutMillis) {
        HttpURLConnection connection = null;
        try {
            URL url = new URI(urlString).toURL();
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("HEAD");
            connection.setConnectTimeout(timeoutMillis);
            connection.setReadTimeout(timeoutMillis);
            // A redirect is not an available endpoint; only a direct 200 passes.
            connection.setInstanceFollowRedirects(false);

            int responseCode = connection.getResponseCode();
            return responseCode == HttpURLConnection.HTTP_OK;
        } catch (Exception e) {
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    public record CodeOnlyResponse(int code) {
    }
}
