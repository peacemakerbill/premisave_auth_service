package com.premisave.auth.service.oauth;

import java.util.LinkedHashMap;
import java.util.Map;

/** Small helpers shared by the OAuth provider clients. */
final class OAuthUtils {

    private OAuthUtils() {
    }

    static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    static String asString(Object value) {
        return value == null ? null : value.toString();
    }

    /** The value as a map with text keys, or an empty map when it is not an object. The result is a copy. */
    static Map<String, Object> asMap(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : map.entrySet()) {
            out.put(String.valueOf(e.getKey()), e.getValue());
        }
        return out;
    }
}