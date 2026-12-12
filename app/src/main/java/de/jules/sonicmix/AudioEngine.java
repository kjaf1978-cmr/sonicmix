package de.jules.sonicmix;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.audiofx.PresetReverb;

import androidx.media3.common.AuxEffectInfo;
import androidx.media3.exoplayer.ExoPlayer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Central sound engine. Keeps the current settings and applies them to
 * - SonicMix's own players (main player, DJ deck A/B),
 * - the phone's global output mix (audio session 0) in global mode,
 * - audio sessions announced by other music apps in global mode.
 * All calls happen on the main thread.
 */
final class AudioEngine {
    static final String[] ROOMS = {"None", "Small room", "Medium room", "Large room", "Medium hall", "Large hall", "Plate (studio)"};
    static final int METHOD_ALL_AUDIO = 0;
    static final int METHOD_APP_SESSIONS = 1;

    private static AudioEngine inst;

    static synchronized AudioEngine get(Context c) {
        if (inst == null) inst = new AudioEngine(c.getApplicationContext());
        return inst;
    }

    private final Context app;
    private final SharedPreferences prefs;
    FxSettings cur;

    private final LinkedHashMap<Integer, EffectChain> own = new LinkedHashMap<>();
    private final HashMap<Integer, String> ownLabel = new HashMap<>();
    private final HashMap<Integer, float[]> offsets = new HashMap<>();
    private final LinkedHashMap<Integer, EffectChain> ext = new LinkedHashMap<>();
    private final LinkedHashMap<Integer, String> extLabel = new LinkedHashMap<>();
    private final List<ExoPlayer> auxPlayers = new ArrayList<>();
    private final HashMap<Integer, DspProcessor> dsps = new HashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();

    private EffectChain globalChain;
    private boolean globalOn;
    private String globalError;
    private PresetReverb reverb;
    private String reverbError;

    private AudioEngine(Context app) {
        this.app = app;
        prefs = app.getSharedPreferences("sonicmix", Context.MODE_PRIVATE);
        FxSettings s = FxSettings.parse(prefs.getString("cur", null));
        cur = s != null ? s : new FxSettings();
        DspProcessor.setMaster(cur);
    }

    int globalMethod() {
        return prefs.getInt("globalMethod2", METHOD_APP_SESSIONS);
    }

    void setGlobalMethod(int m) {
        prefs.edit().putInt("globalMethod2", m).apply();
        if (globalOn) {
            setGlobal(false);
            setGlobal(true);
        }
    }

    boolean isGlobalOn() {
        return globalOn;
    }

    /** True when session 0 is processed, i.e. every sound of the phone already passes our chain. */
    private boolean globalCoversAll() {
        return globalOn && globalChain != null;
    }

    // ------------------------------------------------------------------ own players
    void attachOwn(int session, String label, ExoPlayer player, DspProcessor dsp) {
        if (session <= 0 || own.containsKey(session)) return;
        if (dsp != null) dsps.put(session, dsp);
        EffectChain c = new EffectChain(session, EffectChain.PRIORITY, true);
        own.put(session, c);
        ownLabel.put(session, label);
        if (player != null && !auxPlayers.contains(player)) auxPlayers.add(player);
        applyAll(false);
    }

    void setOffset(int session, float[] off) {
        offsets.put(session, off == null ? null : off.clone());
        DspProcessor d = dsps.get(session);
        if (d != null) d.setOffset(off);
        EffectChain c = own.get(session);
        if (c != null) c.apply(cur, offsets.get(session), false);
    }

    private final java.util.HashSet<Integer> live = new java.util.HashSet<>();

    /**
     * Called when one of our players really starts sound output. Effects created before the audio
     * output existed can end up on the wrong output on some phones (e.g. Samsung deep-buffer),
     * so the chain is rebuilt once now that the session is in use.
     */
    void onOwnPlaybackStarted(int session) {
        if (!own.containsKey(session) || live.contains(session)) return;
        live.add(session);
        EffectChain old = own.get(session);
        if (old != null) old.release();
        EffectChain c = new EffectChain(session, EffectChain.PRIORITY, true);
        own.put(session, c);
        c.apply(cur, offsets.get(session), false);
        applyReverb();
        notifyListeners();
    }

    // ------------------------------------------------------------------ global mode
    void setGlobal(boolean on) {
        if (on == globalOn) return;
        if (on) {
            globalOn = true;
            globalError = null;
            if (globalMethod() == METHOD_ALL_AUDIO) {
                EffectChain g = new EffectChain(0, Integer.MAX_VALUE);
                if (g.ok()) {
                    globalChain = g;
                } else {
                    globalError = g.error;
                    g.release();
                }
            }
        } else {
            globalOn = false;
            if (globalChain != null) globalChain.release();
            globalChain = null;
            for (EffectChain c : ext.values()) if (c != null) c.release();
            ext.clear();
            extLabel.clear();
        }
        applyAll(false);
    }

    void attachExternal(int session, String pkg) {
        if (!globalOn || session <= 0 || own.containsKey(session)) return;
        extLabel.put(session, appName(pkg));
        if (!globalCoversAll() && !ext.containsKey(session)) {
            EffectChain c = new EffectChain(session, Integer.MAX_VALUE);
            if (c.ok()) {
                ext.put(session, c);
                c.apply(cur, null, false);
            } else {
                c.release();
                extLabel.put(session, appName(pkg) + " (refused)");
            }
        }
        notifyListeners();
    }

    void detachExternal(int session) {
        EffectChain c = ext.remove(session);
        if (c != null) c.release();
        extLabel.remove(session);
        notifyListeners();
    }

    private String appName(String pkg) {
        if (pkg == null) return "unknown app";
        try {
            PackageManager pm = app.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return String.valueOf(pm.getApplicationLabel(ai));
        } catch (Throwable t) {
            return pkg;
        }
    }

    // ------------------------------------------------------------------ settings
    void set(FxSettings s) {
        cur = s;
        applyAll(true);
    }

    private void applyAll(boolean persist) {
        DspProcessor.setMaster(cur);
        // own players are always processed directly: the phone-wide hook is not applied to media on every phone
        for (Map.Entry<Integer, EffectChain> e : own.entrySet()) {
            e.getValue().apply(cur, offsets.get(e.getKey()), false);
        }
        if (globalChain != null) globalChain.apply(cur, null, false);
        for (EffectChain c : ext.values()) if (c != null) c.apply(cur, null, false);
        applyReverb();
        if (persist) prefs.edit().putString("cur", cur.toJson().toString()).apply();
        notifyListeners();
    }

    private void applyReverb() {
        int preset = cur.enabled ? cur.reverb : 0;
        if (preset != 0 && reverb == null && reverbError == null) {
            try {
                reverb = new PresetReverb(1, 0);
            } catch (Throwable t) {
                reverbError = "Room effect not supported on this phone";
            }
        }
        int id = AuxEffectInfo.NO_AUX_EFFECT_ID;
        float level = 0f;
        if (reverb != null) {
            try {
                if (preset != 0) {
                    reverb.setPreset((short) preset);
                    reverb.setEnabled(true);
                    id = reverb.getId();
                    level = cur.reverbMix / 100f;
                } else {
                    reverb.setEnabled(false);
                }
            } catch (Throwable t) {
                id = AuxEffectInfo.NO_AUX_EFFECT_ID;
            }
        }
        for (ExoPlayer p : auxPlayers) {
            try {
                p.setAuxEffectInfo(new AuxEffectInfo(id, level));
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------------ listeners & status
    void addListener(Runnable r) {
        if (!listeners.contains(r)) listeners.add(r);
    }

    void removeListener(Runnable r) {
        listeners.remove(r);
    }

    private void notifyListeners() {
        for (Runnable r : new ArrayList<>(listeners)) r.run();
    }

    String status() {
        StringBuilder b = new StringBuilder();
        if (!globalOn) {
            b.append("Global mode is OFF: effects apply to SonicMix playback (player and DJ decks).");
        } else if (globalChain != null) {
            b.append("Global mode ON (experimental output-mix method). The phone accepted the hook, but many phones (Samsung included) do not apply it to music and video. If other apps sound unchanged, choose \"Music & video apps\".");
        } else {
            if (globalMethod() == METHOD_ALL_AUDIO) {
                b.append("✗ This phone refused the output-mix effect");
                if (globalError != null) b.append(" (").append(globalError).append(")");
                b.append(". Using per-app mode instead.\n");
            }
            b.append("Per-app mode: processing apps that announce their audio (Spotify, YouTube Music, Samsung Music, VLC, Deezer and most players).");
        }
        if (globalOn) {
            b.append("\nOther apps detected: ");
            if (extLabel.isEmpty()) b.append("none yet. Start playback in another app.");
            else {
                boolean first = true;
                for (String s : extLabel.values()) {
                    if (!first) b.append(", ");
                    b.append(s);
                    first = false;
                }
            }
        }
        b.append("\n\nEffect check (updates live while playing):");
        for (Map.Entry<Integer, EffectChain> e : own.entrySet()) {
            DspProcessor d = dsps.get(e.getKey());
            b.append("\n• ").append(ownLabel.get(e.getKey())).append(": ")
                    .append(d != null ? d.describe() : "no DSP")
                    .append(" · ").append(e.getValue().describe());
        }
        if (globalChain != null) b.append("\n• Phone output mix: ").append(globalChain.describe());
        for (Map.Entry<Integer, EffectChain> e : ext.entrySet()) {
            if (e.getValue() != null) b.append("\n• ").append(extLabel.get(e.getKey())).append(": ").append(e.getValue().describe());
        }
        if (reverbError != null) b.append("\n⚠ ").append(reverbError);
        return b.toString();
    }
}
