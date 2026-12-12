package de.jules.sonicmix;

import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Virtualizer;

/**
 * The effects attached to one Android audio session:
 * DynamicsProcessing (16-band EQ, per-channel gain for balance + amplifier, limiter/compressor)
 * and a Virtualizer (surround / spatial).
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

    static {
        for (int i = 0; i < CENTER.length - 1; i++) CUTOFF[i] = (float) Math.sqrt(CENTER[i] * CENTER[i + 1]);
        CUTOFF[CENTER.length - 1] = 20000f;
    }

    final int session;
    DynamicsProcessing dp;
    Virtualizer virt;
    String error = "";

    EffectChain(int session, int priority) {
        this.session = session;
        try {
            dp = new DynamicsProcessing(priority, session, buildConfig());
        } catch (Throwable t) {
            dp = null;
            error = "EQ engine: " + t.getClass().getSimpleName() + (t.getMessage() != null ? " " + t.getMessage() : "");
        }
        try {
            virt = new Virtualizer(priority, session);
        } catch (Throwable t) {
            virt = null;
        }
    }

    boolean ok() {
        return dp != null;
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

    /**
     * @param s        master settings
     * @param offset   extra per-band dB for this session only (DJ deck EQ), may be null
     * @param neutral  true = apply no master processing here (already done globally)
     */
    void apply(FxSettings s, float[] offset, boolean neutral) {
        boolean bypass = neutral || !s.enabled;
        if (dp != null) {
            try {
                boolean anyOffset = false;
                for (int i = 0; i < FxSettings.BANDS; i++) {
                    float g = 0f;
                    if (!bypass) g = s.eq[i] + s.bass / 100f * BASS_MAX_DB * BASS_SHAPE[i];
                    if (offset != null) {
                        g += offset[i];
                        if (offset[i] != 0f) anyOffset = true;
                    }
                    g = Math.max(-40f, Math.min(30f, g));
                    dp.setPreEqBandAllChannelsTo(i, new DynamicsProcessing.EqBand(true, CUTOFF[i], g));
                }
                float amp = bypass ? 0f : s.amp / 100f * AMP_MAX_DB;
                float left = 0f, right = 0f;
                if (!bypass) {
                    if (s.balance > 0) left = toDb(1f - s.balance / 100f);
                    else if (s.balance < 0) right = toDb(1f + s.balance / 100f);
                }
                dp.setInputGainbyChannel(0, amp + left);
                dp.setInputGainbyChannel(1, amp + right);
                dp.setLimiterAllChannelsTo(limiter(bypass ? 0 : s.compress));
                dp.setEnabled(!bypass || anyOffset);
            } catch (Throwable t) {
                error = "EQ update: " + t.getClass().getSimpleName();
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

    void release() {
        try {
            if (dp != null) dp.release();
        } catch (Throwable ignored) {
        }
        try {
            if (virt != null) virt.release();
        } catch (Throwable ignored) {
        }
        dp = null;
        virt = null;
    }
}
