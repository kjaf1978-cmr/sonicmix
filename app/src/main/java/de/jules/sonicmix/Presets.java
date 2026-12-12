package de.jules.sonicmix;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Built-in presets (music genres, film/spatial modes, spoken word) + user presets and 5 quick slots. */
final class Presets {
    static final String MUSIC = "Music genres";
    static final String FILM = "Film & spatial (surround)";
    static final String SPEECH = "Speech & spoken word";
    static final String MINE = "My presets";
    static final String[] CATEGORIES = {MUSIC, FILM, SPEECH, MINE};
    static final int SLOTS = 5;

    static final class P {
        final String cat, name;
        final FxSettings s;

        P(String cat, String name, FxSettings s) {
            this.cat = cat;
            this.name = name;
            this.s = s;
        }
    }

    private Presets() {}

    //            25  40  63 100 160 250 400 630  1k 1.6k 2.5k 4k 6.3k 10k 16k 20k
    private static float[] f(float... v) {
        if (v.length != FxSettings.BANDS) throw new IllegalArgumentException("16 bands expected");
        return v;
    }

    private static P mk(String cat, String name, float[] eq, int bass, int virt, int reverb, int mix, int comp) {
        FxSettings s = new FxSettings();
        s.name = name;
        s.eq = eq;
        s.bass = bass;
        s.virt = virt;
        s.reverb = reverb;
        s.reverbMix = mix;
        s.compress = comp;
        return new P(cat, name, s);
    }

    static List<P> builtIn() {
        List<P> l = new ArrayList<>();
        // ---- Music genres
        l.add(mk(MUSIC, "Flat (neutral)", f(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), 0, 0, 0, 25, 0));
        l.add(mk(MUSIC, "Pop", f(-1, 0, 1, 2, 3, 3, 2, 1, 0, -1, 0, 1, 2, 2, 2, 1), 0, 0, 0, 25, 10));
        l.add(mk(MUSIC, "Rock", f(5, 5, 4, 3, 1, -1, -2, -1, 0, 1, 2, 3, 4, 4, 4, 3), 0, 0, 0, 25, 10));
        l.add(mk(MUSIC, "Hip-Hop / Rap", f(7, 7, 6, 4, 2, 0, -1, -1, 0, 1, 1, 1, 2, 2, 2, 1), 0, 0, 0, 25, 15));
        l.add(mk(MUSIC, "Electronic / EDM", f(6, 6, 5, 3, 1, 0, -1, -1, 0, 1, 2, 3, 4, 5, 5, 4), 0, 15, 0, 25, 15));
        l.add(mk(MUSIC, "Afrobeat / Makossa", f(4, 4, 4, 3, 2, 0, -1, 0, 1, 2, 2, 2, 3, 3, 2, 1), 0, 0, 0, 25, 10));
        l.add(mk(MUSIC, "Reggae / Dancehall", f(6, 6, 5, 3, 0, -1, -2, -1, 0, 1, 1, 0, 1, 2, 2, 1), 0, 0, 0, 25, 10));
        l.add(mk(MUSIC, "R&B / Soul", f(5, 5, 4, 3, 2, 0, -1, 0, 1, 1, 1, 2, 2, 2, 2, 1), 0, 0, 0, 25, 10));
        l.add(mk(MUSIC, "Jazz", f(3, 3, 2, 2, 1, 0, -1, -1, 0, 1, 1, 2, 2, 3, 3, 2), 0, 0, 1, 15, 0));
        l.add(mk(MUSIC, "Classical", f(2, 2, 1, 1, 0, 0, 0, 0, 0, 0, 0, 1, 1, 2, 3, 2), 0, 20, 4, 15, 0));
        l.add(mk(MUSIC, "Metal", f(5, 5, 4, 2, 0, -2, -3, -1, 1, 2, 3, 4, 4, 3, 3, 2), 0, 0, 0, 25, 10));
        l.add(mk(MUSIC, "Acoustic / Folk", f(2, 2, 2, 1, 1, 0, 0, 1, 1, 2, 2, 2, 2, 2, 1, 1), 0, 0, 1, 10, 0));
        l.add(mk(MUSIC, "Vocal / Gospel", f(-2, -2, -1, 0, 1, 2, 3, 3, 3, 3, 2, 2, 1, 0, 0, 0), 0, 0, 4, 15, 10));
        l.add(mk(MUSIC, "Bass boost", f(8, 8, 7, 5, 3, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), 0, 0, 0, 25, 10));
        l.add(mk(MUSIC, "Treble boost", f(0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 2, 3, 5, 6, 7, 7), 0, 0, 0, 25, 0));
        l.add(mk(MUSIC, "Loudness (low volume)", f(6, 6, 5, 3, 1, 0, 0, -1, -1, 0, 1, 2, 3, 4, 5, 4), 0, 0, 0, 25, 25));
        l.add(mk(MUSIC, "Phone speaker", f(-6, -6, -4, -1, 1, 2, 2, 1, 0, 0, 1, 1, 2, 2, 1, 0), 0, 0, 0, 25, 30));

        // ---- Film & spatial. Dolby Atmos / DTS are licensed decoders; these are virtual-surround emulations.
        l.add(mk(FILM, "Cinema surround (virtual 5.1)", f(4, 4, 3, 2, 1, 0, 0, 0, 1, 1, 1, 2, 2, 2, 2, 1), 0, 70, 4, 15, 20));
        l.add(mk(FILM, "3D height (Atmos-style)", f(3, 3, 3, 2, 1, 0, -1, 0, 1, 1, 2, 3, 4, 4, 5, 4), 0, 100, 5, 12, 25));
        l.add(mk(FILM, "Wide sound stage (DTS-style)", f(5, 5, 4, 2, 1, 0, 0, 0, 1, 2, 2, 2, 3, 3, 3, 2), 0, 85, 3, 18, 15));
        l.add(mk(FILM, "Action / blockbuster", f(8, 7, 6, 4, 2, 0, -1, 0, 1, 2, 2, 3, 3, 3, 3, 2), 0, 80, 3, 10, 30));
        l.add(mk(FILM, "Dialogue enhance (TV, news)", f(-6, -6, -4, -2, 0, 1, 2, 3, 4, 4, 3, 2, 1, 0, -1, -2), 0, 30, 0, 25, 45));
        l.add(mk(FILM, "Night mode (quiet, even)", f(-2, -2, -1, 0, 0, 0, 1, 1, 2, 2, 2, 1, 0, 0, 0, 0), 0, 30, 0, 25, 85));
        l.add(mk(FILM, "Concert hall", f(2, 2, 2, 1, 0, 0, 0, 0, 0, 0, 1, 1, 1, 2, 2, 1), 0, 50, 5, 30, 0));
        l.add(mk(FILM, "Stadium / live", f(3, 3, 2, 1, 0, -1, 0, 1, 1, 1, 2, 2, 2, 2, 1, 0), 0, 60, 6, 35, 10));
        l.add(mk(FILM, "Music video", f(4, 4, 3, 2, 1, 0, 0, 0, 1, 1, 2, 2, 3, 3, 3, 2), 0, 45, 2, 12, 15));

        // ---- Speech & spoken word
        l.add(mk(SPEECH, "Podcast", f(-6, -5, -3, -1, 1, 1, 0, 1, 2, 3, 3, 2, 1, 0, -1, -2), 0, 0, 0, 25, 40));
        l.add(mk(SPEECH, "Conference / meeting", f(-12, -12, -9, -6, -2, 0, 1, 2, 3, 4, 4, 3, 1, -1, -3, -4), 0, 0, 0, 25, 60));
        l.add(mk(SPEECH, "Lecture / classroom", f(-10, -10, -8, -4, -1, 0, 1, 2, 3, 4, 4, 3, 2, 0, -2, -3), 0, 0, 0, 25, 50));
        l.add(mk(SPEECH, "Audiobook", f(-4, -4, -2, 0, 1, 1, 1, 1, 2, 2, 2, 1, 0, -1, -2, -2), 0, 0, 0, 25, 30));
        l.add(mk(SPEECH, "Sermon / church recording", f(-10, -9, -7, -4, -1, 0, 1, 2, 3, 4, 4, 3, 1, -1, -3, -4), 0, 0, 0, 25, 55));
        l.add(mk(SPEECH, "Voice clarity (noisy place)", f(-12, -12, -10, -6, -3, -1, 0, 2, 4, 5, 5, 4, 2, 0, -3, -5), 0, 0, 0, 25, 70));
        l.add(mk(SPEECH, "Language learning", f(-8, -8, -6, -3, 0, 1, 1, 2, 3, 4, 5, 4, 3, 1, -1, -2), 0, 0, 0, 25, 40));
        return l;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("sonicmix_presets", Context.MODE_PRIVATE);
    }

    static List<P> user(Context c) {
        List<P> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("user", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                FxSettings s = FxSettings.fromJson(o);
                l.add(new P(MINE, s.name, s));
            }
        } catch (JSONException ignored) {
        }
        return l;
    }

    private static void store(Context c, List<P> l) {
        JSONArray a = new JSONArray();
        for (P p : l) a.put(p.s.toJson());
        prefs(c).edit().putString("user", a.toString()).apply();
    }

    static void saveUser(Context c, String name, FxSettings s) {
        List<P> l = user(c);
        FxSettings copy = s.copy();
        copy.name = name;
        boolean replaced = false;
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).name.equalsIgnoreCase(name)) {
                l.set(i, new P(MINE, name, copy));
                replaced = true;
            }
        }
        if (!replaced) l.add(new P(MINE, name, copy));
        store(c, l);
    }

    static void deleteUser(Context c, String name) {
        List<P> l = user(c);
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).name.equals(name)) l.remove(i);
        store(c, l);
    }

    static FxSettings slot(Context c, int i) {
        return FxSettings.parse(prefs(c).getString("slot" + i, null));
    }

    static void saveSlot(Context c, int i, FxSettings s) {
        prefs(c).edit().putString("slot" + i, s.toJson().toString()).apply();
    }
}
