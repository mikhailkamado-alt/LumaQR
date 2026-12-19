package app.luma.qr;

import java.util.ArrayList;
import java.util.Locale;

/** In-memory history policy, independent of the Android lifecycle and storage. */
class History {
    static final int LIMIT = 150;
    final ArrayList<Entry> entries = new ArrayList<>();

    static final class Entry {
        final String text;
        final long time;
        final boolean made;
        boolean star;
        private String searchText;
        private Codes.Data data;

        Entry(String text, long time, boolean made, boolean star) {
            this.text = text;
            this.time = time;
            this.made = made;
            this.star = star;
        }

        Codes.Data info() {
            if (data == null) data = Codes.parse(text);
            return data;
        }

        boolean matches(String query) {
            if (query.isEmpty()) return true;
            if (searchText == null) searchText = text.toLowerCase(Locale.ROOT);
            return searchText.contains(query);
        }
    }

    Entry find(String s) {
        for (Entry e : entries) if (e.text.equals(s)) return e;
        return null;
    }

    boolean record(String s, boolean made, boolean enabled) {
        if (!enabled || s.isEmpty() || Codes.privateCode(s)) return false;
        Entry prev = find(s);
        if (prev != null) entries.remove(prev);
        entries.add(0, new Entry(s, System.currentTimeMillis(), made, prev != null && prev.star));
        if (entries.size() > LIMIT) trim();
        return true;
    }

    private void trim() {
        int i = entries.size() - 1;
        while (i > 0 && entries.get(i).star) i--;
        entries.remove(i);
    }

    void merge(ArrayList<Entry> restored) {
        if (entries.isEmpty()) entries.addAll(restored);
        else {
            for (Entry e : restored) {
                Entry pending = find(e.text);
                if (pending == null) entries.add(e);
                else pending.star |= e.star;
            }
        }
        while (entries.size() > LIMIT) trim();
    }
}
