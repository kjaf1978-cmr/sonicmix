package de.jules.sonicmix;

import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;

import java.util.Locale;

/**
 * The effects attached to one Android audio session.
 * Main engine: DynamicsProcessing (16-band EQ, per-channel gain for balance + amplifier, limiter/compressor).
 * Fallback when the phone refuses it or gives us no control: classic Equalizer (interpolated from the
 * 16-band curve) + LoudnessEnhancer for the amplifier.
 * Plus a Virtualizer (surround / spatial).
 */
final class EffectChain {
    /** Band centre frequencies (Hz) shown in the UI. */
    static final float[] CENTER = {25, 40, 63, 100, 160, 250, 400, 630, 1000, 1600, 2500, 4000, 6300, 10000, 16000, 20000};
    /** Upper edge of every band = geometric middle between neighbouring centres; the last band ends at 20 kHz. */
    static final float[] CUTOFF = new float[FxSettings.BANDS];
    /** How strongly the bass booster lifts each band (low shelf shape). */
    static final float[] BASS_SHAPE = {1f, 1f, 1f, 0.85f, 0.6f, 0.35f, 0.15f, 0.05f, 0, 0, 0, 0, 0, 0, 0, 0};
    static final float BASS_MAX_DB = 12f;
    static final float AMP_MAX_DB = 12f;
    static final int PRIORITY = 1000;

    static {
        for (int i = 0; i < CENTER.length - 1; i++) CUTOFF[i] = (float) Math.sqrt(CENTER[i] * CENTER[i + 1]);
        CUTOFF[CENTER.length - 1] = 20000f;
    }

    final int session;
    DynamicsProcessing dp;
    Equalizer legacyEq;
    LoudnessEnhancer loud;
    Virtualizer virt;
    String error = "";
    private float[] lastGains = new float[FxSettings.BANDS];
    private boolean lastActive;

    final boolean surroundOnly;

    EffectChain(int session, int priority) {
        this(session, priority, false);
    }

    /** @param surroundOnly true for SonicMix's own players: EQ/bass/balance/amp run in DspProcessor */
    EffectChain(int session, int priority, boolean surroundOnly) {
        this.session = session;
        this.surroundOnly = surroundOnly;
        if (!surroundOnly) initEq(priority);
        try {
            virt = new Virtualizer(priority, session);
        } catch (Throwable t) {
            virt = null;
        }
    }

    private void initEq(int priority) {
        try {
            dp = new DynamicsProcessing(priority, session, buildConfig());
            if (!dp.hasControl()) {
                error = "16-band engine: another app has control";
                dp.release();
                dp = null;
            }
        } catch (Throwable t) {
            dp = null;
            error = "16-band engine refused: " + t.getClass().getSimpleName()
                    + (t.getMessage() != null ? " " + t.getMessage() : "");
        }
        if (dp == null) {
            try {
                legacyEq = new Equalizer(priority, session);
            } catch (Throwable t) {
                legacyEq = null;
                error += " · classic EQ refused: " + t.getClass().getSimpleName();
            }
            try {
                loud = new LoudnessEnhancer(session);
            } catch (Throwable t) {
                loud = null;
            }
        }
    }

    boolean ok() {
        return surroundOnly || dp != null || legacyEq != null;
    }

    private static DynamicsProcessing.Config buildConfig() {
        DynamicsProcessing.Config.Builder b = new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                true, FxSettings.BANDS,   // pre-EQ: our 16 bands
                false, 0,                 // multi-band compressor: unused
                false, 0,                 // post-EQ: unused
                true);                    // limiter
        DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, FxSettings.BANDS);
        for (int i = 0; i < FxSettings.BANDS; i++) {
            eq.setBand(i, new DynamicsProcessing.EqBand(true, CUTOFF[i], 0f));
        }
        b.setPreEqAllChannelsTo(eq);
        b.setLimiterAllChannelsTo(limiter(0));
        b.setInputGainAllChannelsTo(0f);
        return b.build();
    }

    private static DynamicsProcessing.Limiter limiter(int compress) {
        float threshold = -1f - compress * 0.24f;   // -1 dB .. -25 dB
        float ratio = 4f + compress * 0.16f;        // 4:1 .. 20:1
        float postGain = compress * 0.10f;          // make-up gain 0 .. +10 dB
        return new DynamicsProcessing.Limiter(true, true, 0, 1f, 80f, ratio, threshold, postGain);
    }

    private static float toDb(float linear) {
        if (linear <= 0.001f) return -60f;
        return (float) (20.0 * Math.log10(linear));
    }

    /** Value of the 16-band curve at any frequency (log-frequency interpolation). */
    private static float curveAt(float[] g, float hz) {
        if (hz <= CENTER[0]) return g[0];
        for (int i = 0; i < CENTER.length - 1; i++) {
            if (hz <= CENTER[i + 1]) {
                double t = Math.log(hz / CENTER[i]) / Math.log(CENTER[i + 1] / CENTER[i]);
                return (float) (g[i] + (g[i + 1] - g[i]) * t);
            }
        }
        return g[g.length - 1];
    }

    /**
     * @param s       master settings
     * @param offset  extra per-band dB for this session only (DJ deck EQ), may be null
     * @param neutral true = no master processing here
     */
    void apply(FxSettings s, float[] offset, boolean neutral) {
        boolean bypass = neutral || !s.enabled;
        float[] g = new float[FxSettings.BANDS];
        boolean anyOffset = false;
        for (int i = 0; i < FxSettings.BANDS; i++) {
            float v = 0f;
            if (!bypass) v = s.eq[i] + s.bass / 100f * BASS_MAX_DB * BASS_SHAPE[i];
            if (offset != null) {
                v += offset[i];
                if (offset[i] != 0f) anyOffset = true;
            }
            g[i] = Math.max(-40f, Math.min(30f, v));
        }
        lastGains = g;
        float amp = bypass ? 0f : s.amp / 100f * AMP_MAX_DB;
        lastActive = !bypass || anyOffset;

        if (dp != null) {
            try {
                for (int i = 0; i < FxSettings.BANDS; i++) {
                    dp.setPreEqBandAllChannelsTo(i, new DynamicsProcessing.EqBand(true, CUTOFF[i], g[i]));
                }
                float left = 0f, right = 0f;
                if (!bypass) {
                    if (s.balance > 0) left = toDb(1f - s.balance / 100f);
                    else if (s.balance < 0) right = toDb(1f + s.balance / 100f);
                }
                dp.setInputGainbyChannel(0, amp + left);
                dp.setInputGainbyChannel(1, amp + right);
                dp.setLimiterAllChannelsTo(limiter(bypass ? 0 : s.compress));
                dp.setEnabled(lastActive);
            } catch (Throwable t) {
                error = "16-band update failed: " + t.getClass().getSimpleName();
            }
        } else if (legacyEq != null) {
            try {
                short n = legacyEq.getNumberOfBands();
                short[] range = legacyEq.getBandLevelRange();
                for (short b = 0; b < n; b++) {
                    float hz = legacyEq.getCenterFreq(b) / 1000f;   // milliHertz -> Hz
                    int mb = Math.round(curveAt(g, hz) * 100f);      // dB -> millibel
                    mb = Math.max(range[0], Math.min(range[1], mb));
                    legacyEq.setBandLevel(b, (short) mb);
                }
                legacyEq.setEnabled(lastActive);
            } catch (Throwable t) {
                error = "classic EQ update failed: " + t.getClass().getSimpleName();
            }
            if (loud != null) {
                try {
                    loud.setTargetGain(Math.round(amp * 100f));
                    loud.setEnabled(amp > 0f);
                } catch (Throwable ignored) {
                }
            }
        }
        if (virt != null) {
            try {
                int strength = bypass ? 0 : s.virt * 10;
                if (strength > 0) {
                    if (virt.getStrengthSupported()) virt.setStrength((short) Math.min(1000, strength));
                    int mode = Virtualizer.VIRTUALIZATION_MODE_AUTO;
                    if (s.virtMode == 1) mode = Virtualizer.VIRTUALIZATION_MODE_BINAURAL;
                    else if (s.virtMode == 2) mode = Virtualizer.VIRTUALIZATION_MODE_TRANSAURAL;
                    try {
                        virt.forceVirtualizationMode(mode);
                    } catch (Throwable ignored) {
                    }
                    virt.setEnabled(true);
                } else {
                    virt.setEnabled(false);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** One line saying which engine runs and whether the phone really accepted the values. */
    String describe() {
        StringBuilder b = new StringBuilder();
        if (dp != null) {
            b.append("16-band engine");
            try {
                b.append(dp.hasControl() ? " ✓ control" : " ✗ no control");
                b.append(dp.getEnabled() ? ", ON" : ", off");
                // read back the 1 kHz band to prove the phone holds our value
                float rb = dp.getPreEqBandByChannelIndex(0, 8).getGain();
                b.append(String.format(Locale.US, ", 1 kHz = %+.1f dB (set %+.1f)", rb, lastGains[8]));
            } catch (Throwable t) {
                b.append(" (read-back failed: ").append(t.getClass().getSimpleName()).append(")");
            }
        } else if (legacyEq != null) {
            b.append("classic ").append(bandsOf(legacyEq)).append("-band EQ (fallback)");
            try {
                b.append(legacyEq.hasControl() ? " ✓ control" : " ✗ no control");
                b.append(legacyEq.getEnabled() ? ", ON" : ", off");
            } catch (Throwable ignored) {
            }
        } else if (surroundOnly) {
            b.append("surround effect");
            if (virt == null) b.append(" not supported by this phone");
        } else {
            b.append("✗ no EQ engine");
        }
        if (virt != null) {
            try {
                b.append(virt.getEnabled() ? " · surround ON" : " · surround off");
            } catch (Throwable ignored) {
            }
        }
        if (!error.isEmpty()) b.append(" · ").append(error);
        return b.toString();
    }

    private static int bandsOf(Equalizer e) {
        try {
            return e.getNumberOfBands();
        } catch (Throwable t) {
            return 0;
        }
    }

    void release() {
        try {
            if (dp != null) dp.release();
        } catch (Throwable ignored) {
        }
        try {
            if (legacyEq != null) legacyEq.release();
        } catch (Throwable ignored) {
        }
        try {
            if (loud != null) loud.release();
        } catch (Throwable ignored) {
        }
        try {
            if (virt != null) virt.release();
        } catch (Throwable ignored) {
        }
        dp = null;
        legacyEq = null;
        loud = null;
        virt = null;
    }
}
