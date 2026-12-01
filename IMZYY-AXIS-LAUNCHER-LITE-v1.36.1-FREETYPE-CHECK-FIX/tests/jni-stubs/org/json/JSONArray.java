package org.json;

public class JSONArray {
    private final String raw;

    public JSONArray() {
        raw = "[]";
    }

    public JSONArray(String value) throws JSONException {
        if (value == null) throw new JSONException("JSON input is null");
        raw = value;
    }

    @Override
    public String toString() {
        return raw;
    }
}
