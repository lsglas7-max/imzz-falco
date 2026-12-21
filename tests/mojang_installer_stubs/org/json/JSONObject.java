package org.json;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
public class JSONObject {
  private final Map<String, Object> values = new HashMap<>();
  public JSONObject() {}
  public JSONObject(String s) {}
  public JSONObject optJSONObject(String k) { Object v = values.get(k); return v instanceof JSONObject ? (JSONObject) v : null; }
  public JSONArray optJSONArray(String k) { Object v = values.get(k); return v instanceof JSONArray ? (JSONArray) v : null; }
  public String optString(String k) { return optString(k, ""); }
  public String optString(String k, String d) { Object v = values.get(k); return v == null ? d : String.valueOf(v); }
  public long optLong(String k, long d) { Object v = values.get(k); return v instanceof Number ? ((Number) v).longValue() : d; }
  public int optInt(String k, int d) { Object v = values.get(k); return v instanceof Number ? ((Number) v).intValue() : d; }
  public boolean optBoolean(String k, boolean d) { Object v = values.get(k); return v instanceof Boolean ? ((Boolean) v).booleanValue() : d; }
  public int length() { return values.size(); }
  public Iterator<String> keys() { return values.keySet().iterator(); }
  public JSONObject put(String k, Object v) { values.put(k, v); return this; }
  public String toString(int indent) { return values.toString(); }
}
