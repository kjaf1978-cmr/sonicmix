package de.jules.sonicmix;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One complete sound setting: 16-band EQ + all effect controls. Stored as JSON. */
public final class FxSettings {
    public static final int BANDS = 16;

    public String name = "Flat";
    /** Gain per band in dB, -15 .. +15. */
    public float[] eq = new float[BANDS];
    /** Bass booster 0..100 (= 0 .. +12 dB low shelf). */
    public int bass;
    /** Balance -100 (left only) .. 0 (centre) .. +100 (right only). */
    public int balance;
    /** Volume amplifier 0..100 (= 0 .. +12 dB, protected by the limiter). */
    public int amp;
    /** Surround / virtualizer strength 0..100. */
    public int virt;
    /** 0 = auto, 1 = headphones (binaural), 2 = speakers (transaural). */
    public int virtMode;
    /** Room preset 0..6 (none, small room, medium room, large room, medium hall, large hall, plate). */
    public int reverb;
    /** Room effect mix 0..100. */
    public int reverbMix = 25;
    /** Dynamic compression 0..100 (evens out loud/quiet parts). */
    public int compress;
    /** Master switch for all effects. */
    public boolean enabled = true;

    public FxSettings copy() {
        FxSettings s = new FxSettings();
        s.name = name;
        s.eq = eq.clone();
        s.bass = bass;
        s.balance = balance;
        s.amp = amp;
        s.virt = virt;
        s.virtMode = virtMode;
        s.reverb = reverb;
        s.reverbMix = reverbMix;
        s.compress = compress;
        s.enabled = enabled;
        return s;
    }

    public JSONObject toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("name", name);
            JSONArray a = new JSONArray();
            for (float g : eq) a.put((double) g);
            o.put("eq", a);
            o.put("bass", bass);
            o.put("balance", balance);
            o.put("amp", amp);
            o.put("virt", virt);
            o.put("virtMode", virtMode);
            o.put("reverb", reverb);
            o.put("reverbMix", reverbMix);
            o.put("compress", compress);
            o.put("enabled", enabled);
            return o;
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    public static FxSettings fromJson(JSONObject o) {
        FxSettings s = new FxSettings();
        if (o == null) return s;
        s.name = o.optString("name", "Custom");
        JSONArray a = o.optJSONArray("eq");
        if (a != null) {
            for (int i = 0; i < BANDS && i < a.length(); i++) s.eq[i] = (float) a.optDouble(i, 0);
        }
        s.bass = o.optInt("bass", 0);
        s.balance = o.optInt("balance", 0);
        s.amp = o.optInt("amp", 0);
        s.virt = o.optInt("virt", 0);
        s.virtMode = o.optInt("virtMode", 0);
        s.reverb = o.optInt("reverb", 0);
        s.reverbMix = o.optInt("reverbMix", 25);
        s.compress = o.optInt("compress", 0);
        s.enabled = o.optBoolean("enabled", true);
        return s;
    }

    public static FxSettings parse(String json) {
        if (json == null) return null;
        try {
            return fromJson(new JSONObject(json));
        } catch (JSONException e) {
            return null;
        }
    }
}
