package indi.etern.musichud.server.api;

import java.lang.reflect.Type;
import java.util.Set;

/**
 * Endpoint descriptor consumed by the in-process dispatcher. {@code url} is a dispatch key,
 * not an address served by a local HTTP API.
 */
public record UrlMeta<T> (
        String url,
        Set<String> requiredParams,
        Set<String> optionalParams,
        boolean noCache,
        boolean noCookie,
        boolean anonymous,
        boolean autoRetry,
        Set<Integer> allowedHttpCodes,
        /*
          Gson deserialization type. For responses without type variables this is just the
          response {@code Class}; for generic responses (e.g. a response wrapping
          {@code List<PlayRecord<T>>}) it must carry the full parameterized
          {@link java.lang.reflect.Type Type} so Gson does not erase the element type into
          {@code LinkedTreeMap}.
         */
        Type deserializationType) {
}
