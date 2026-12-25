package android.content;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public interface SharedPreferences {
    interface Editor {
        Editor putString(String key, String value);
        Editor putInt(String key, int value);
        Editor putBoolean(String key, boolean value);
        Editor remove(String key);
        void apply();
        boolean commit();
    }

    String getString(String key, String defValue);
    int getInt(String key, int defValue);
    boolean getBoolean(String key, boolean defValue);
    Editor edit();

    final class MemPrefs implements SharedPreferences {
        private final Map<String, Object> data = new HashMap<>();

        @Override public synchronized String getString(String k, String def) {
            Object v = data.get(k);
            return v instanceof String ? (String) v : def;
        }

        @Override public synchronized int getInt(String k, int def) {
            Object v = data.get(k);
            return v instanceof Integer ? (Integer) v : def;
        }

        @Override public synchronized boolean getBoolean(String k, boolean def) {
            Object v = data.get(k);
            return v instanceof Boolean ? (Boolean) v : def;
        }

        @Override public Editor edit() {
            return new Editor() {
                private final Map<String, Object> pending = new HashMap<>();
                private final Set<String> removals = new HashSet<>();

                @Override public Editor putString(String k, String v) { pending.put(k, v); removals.remove(k); return this; }
                @Override public Editor putInt(String k, int v) { pending.put(k, v); removals.remove(k); return this; }
                @Override public Editor putBoolean(String k, boolean v) { pending.put(k, v); removals.remove(k); return this; }
                @Override public Editor remove(String k) { removals.add(k); pending.remove(k); return this; }
                @Override public void apply() { commit(); }
                @Override public boolean commit() {
                    synchronized (MemPrefs.this) {
                        for (String r : removals) data.remove(r);
                        data.putAll(pending);
                    }
                    return true;
                }
            };
        }
    }
}
