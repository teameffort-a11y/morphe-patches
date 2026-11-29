package app.morphe.extension.edgevpn;

import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** In-memory SharedPreferences for JVM tests. */
final class FakePrefs implements SharedPreferences {
    final Map<String, Object> map = new HashMap<>();

    @Override public Map<String, ?> getAll() { return map; }
    @Override public String getString(String k, String d) { return map.containsKey(k) ? (String) map.get(k) : d; }
    @SuppressWarnings("unchecked")
    @Override public Set<String> getStringSet(String k, Set<String> d) { return map.containsKey(k) ? (Set<String>) map.get(k) : d; }
    @Override public int getInt(String k, int d) { return map.containsKey(k) ? (Integer) map.get(k) : d; }
    @Override public long getLong(String k, long d) { return map.containsKey(k) ? (Long) map.get(k) : d; }
    @Override public float getFloat(String k, float d) { return map.containsKey(k) ? (Float) map.get(k) : d; }
    @Override public boolean getBoolean(String k, boolean d) { return map.containsKey(k) ? (Boolean) map.get(k) : d; }
    @Override public boolean contains(String k) { return map.containsKey(k); }
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }

    @Override
    public Editor edit() {
        Map<String, Object> pending = new HashMap<>();
        return new Editor() {
            @Override public Editor putString(String k, String v) { pending.put(k, v); return this; }
            @Override public Editor putStringSet(String k, Set<String> v) { pending.put(k, v); return this; }
            @Override public Editor putInt(String k, int v) { pending.put(k, v); return this; }
            @Override public Editor putLong(String k, long v) { pending.put(k, v); return this; }
            @Override public Editor putFloat(String k, float v) { pending.put(k, v); return this; }
            @Override public Editor putBoolean(String k, boolean v) { pending.put(k, v); return this; }
            @Override public Editor remove(String k) { pending.put(k, null); return this; }
            @Override public Editor clear() { map.clear(); return this; }
            @Override public boolean commit() { apply(); return true; }
            @Override public void apply() {
                for (Map.Entry<String, Object> e : pending.entrySet()) {
                    if (e.getValue() == null) map.remove(e.getKey());
                    else map.put(e.getKey(), e.getValue());
                }
            }
        };
    }
}
