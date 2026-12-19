package app.luma.qr;

import android.content.SharedPreferences;

import org.json.*;

import java.util.ArrayList;

/** App-private, bounded history. A repeated code moves to the top without losing its star. */
final class LogBook {
    static final class Entry {
        final String text;
        final long time;
        final boolean made;
        boolean star;

        Entry(String text, long time, boolean made, boolean star) {
            this.text = text;
            this.time = time;
            this.made = made;
            this.star = star;
        }
    }

    private final SharedPreferences prefs;
    final ArrayList<Entry> entries = new ArrayList<>();

    LogBook(SharedPreferences p) {
        prefs = p;
        try {
            JSONArray a = new JSONArray(p.getString("log", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String s = o.getString("s");
                if (!Codes.privateCode(s))
                    entries.add(new Entry(s, o.getLong("t"), o.optBoolean("g"), o.optBoolean("f")));
            }
        } catch (JSONException ignored) {
        }
    }

    Entry find(String s) {
        for (Entry e : entries) if (e.text.equals(s)) return e;
        return null;
    }

    void add(String s, boolean made) {
        if (!prefs.getBoolean("history", true) || Codes.privateCode(s)) return;
        Entry prev = find(s);
        if (prev != null) entries.remove(prev);
        entries.add(0, new Entry(s, System.currentTimeMillis(), made, prev != null && prev.star));
        if (entries.size() > 150) {
            int i = entries.size() - 1;
            while (i > 0 && entries.get(i).star) i--;
            entries.remove(i);
        }
        save();
    }

    void remove(Entry e) {
        entries.remove(e);
        save();
    }

    void clear() {
        entries.clear();
        save();
    }

    void save() {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : entries)
                a.put(
                        new JSONObject()
                                .put("s", e.text)
                                .put("t", e.time)
                                .put("g", e.made)
                                .put("f", e.star));
            prefs.edit().putString("log", a.toString()).apply();
        } catch (JSONException ignored) {
        }
    }
}
