package org.json;

import java.util.LinkedHashMap;
import java.util.Map;

public class JSONObject {
    private final String raw;
    private final Map<String, Object> values = new LinkedHashMap<>();

    public JSONObject() {
        raw = null;
    }

    public JSONObject(String value) throws JSONException {
        if (value == null) throw new JSONException("JSON input is null");
        raw = value;
    }

    public JSONObject put(String key, Object value) throws JSONException {
        if (key == null) throw new JSONException("JSON key is null");
        values.put(key, value);
        return this;
    }

    public boolean optBoolean(String key) {
        return optBoolean(key, false);
    }

    public boolean optBoolean(String key, boolean fallback) {
        Object value = values.get(key);
        return value instanceof Boolean ? (Boolean) value : fallback;
    }

    public String optString(String key) {
        return optString(key, "");
    }

    public String optString(String key, String fallback) {
        Object value = values.get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    public int optInt(String key, int fallback) {
        Object value = values.get(key);
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    @Override
    public String toString() {
        if (raw != null) return raw;
        StringBuilder builder = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (!first) builder.append(',');
            first = false;
            builder.append('"').append(entry.getKey()).append("\":");
            Object value = entry.getValue();
            if (value instanceof Number || value instanceof Boolean) builder.append(value);
            else builder.append('"').append(String.valueOf(value)).append('"');
        }
        return builder.append('}').toString();
    }
}
