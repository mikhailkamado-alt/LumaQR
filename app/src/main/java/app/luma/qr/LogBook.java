package app.luma.qr;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import org.json.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** The visible list is main-thread owned. Only snapshots cross the serial I/O queue. */
final class LogBook extends History {
    private static final Executor IO = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), r -> new Thread(r, "QR history"));

    private final SharedPreferences prefs;
    private final AtomicInteger revision = new AtomicInteger();
    boolean loaded;

    LogBook(SharedPreferences p, Runnable onLoaded) {
        prefs = p;
        Handler ui = new Handler(Looper.getMainLooper());
        IO.execute(() -> {
            ArrayList<Entry> restored = new ArrayList<>();
            HashSet<String> seen = new HashSet<>();
            try {
                JSONArray a = new JSONArray(prefs.getString("log", "[]"));
                for (int i = 0; i < a.length() && restored.size() < LIMIT; i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null || !o.has("s") || !o.has("t")) continue;
                    String s = o.optString("s", "");
                    if (!s.isEmpty() && !Codes.privateCode(s) && seen.add(s))
                        restored.add(new Entry(s, o.optLong("t"), o.optBoolean("g"), o.optBoolean("f")));
                }
            } catch (JSONException | ClassCastException ignored) {}
            ui.post(() -> {
                // A scan can finish before a large history is restored.
                boolean changed = !entries.isEmpty();
                merge(restored);
                loaded = true;
                if (changed) save();
                onLoaded.run();
            });
        });
    }

    void add(String s, boolean made) {
        if (record(s, made, prefs.getBoolean("history", true))) save();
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
        if (!loaded) return;
        ArrayList<Entry> snapshot = new ArrayList<>(entries.size());
        for (Entry e : entries) snapshot.add(new Entry(e.text, e.time, e.made, e.star));
        int version = revision.incrementAndGet();
        IO.execute(() -> {
            if (revision.get() != version) return;
            JSONArray a = new JSONArray();
            try {
                for (Entry e : snapshot) {
                    a.put(new JSONObject().put("s", e.text).put("t", e.time)
                            .put("g", e.made).put("f", e.star));
                }
                if (version == revision.get()) prefs.edit().putString("log", a.toString()).commit();
            } catch (JSONException ignored) {}
        });
    }
}
