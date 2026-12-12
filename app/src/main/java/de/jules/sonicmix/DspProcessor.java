package de.jules.sonicmix;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;

import java.nio.ByteBuffer;

/**
 * SonicMix's own digital signal processing, running inside the player before the sound reaches Android.
 * Works on every phone because it does not depend on the phone's audio-effect support:
 * 16 peaking filters (25 Hz … 20 kHz) incl. bass booster, balance, volume amplifier,
 * compressor with make-up gain and a final -1 dB limiter so nothing clips.
 */
final class DspProcessor extends BaseAudioProcessor {

    /** Immutable snapshot of the master settings, swapped atomically from the UI thread. */
    static final class Params {
        final float[] gainsDb = new float[FxSettings.BANDS];
        float ampLin = 1f, leftLin = 1f, rightLin = 1f;
        float compThr = 1f, compRatio = 1f, makeupLin = 1f;
        boolean active;
    }

    private static volatile Params master = new Params();

    /** Called whenever the settings change. */
    static void setMaster(FxSettings s) {
        Params p = new Params();
        p.active = s.enabled;
        if (s.enabled) {
            for (int i = 0; i < FxSettings.BANDS; i++) {
                p.gainsDb[i] = s.eq[i] + s.bass / 100f * EffectChain.BASS_MAX_DB * EffectChain.BASS_SHAPE[i];
            }
            p.ampLin = dbToLin(s.amp / 100f * EffectChain.AMP_MAX_DB);
            if (s.balance > 0) p.leftLin = 1f - s.balance / 100f;
            else if (s.balance < 0) p.rightLin = 1f + s.balance / 100f;
            if (s.compress > 0) {
                p.compThr = dbToLin(-1f - s.compress * 0.24f);   // -1 dB .. -25 dB
                p.compRatio = 1.5f + s.compress * 0.10f;          // 1.5:1 .. 11.5:1
                p.makeupLin = dbToLin(s.compress * 0.10f);        // 0 .. +10 dB
            }
        }
        master = p;
    }

    static float dbToLin(float db) {
        return (float) Math.pow(10.0, db / 20.0);
    }

    private static final double Q = 1.8;
    private static final float LIMIT = 0.891f;   // -1 dBFS

    private volatile float[] offset;              // DJ deck EQ (dB per band), may be null
    private Params usedMaster;
    private float[] usedOffset;
    private int usedRate;
    private final double[][] coef = new double[FxSettings.BANDS][5];   // b0 b1 b2 a1 a2 (normalised)
    private final boolean[] bandOn = new boolean[FxSettings.BANDS];
    private boolean anyBand;
    private double[][] z1, z2;                    // [band][channel] transposed direct form II state
    private float[] frame = new float[2];
    private double compEnv, limEnv;

    // statistics for the "Effect check"
    volatile long framesProcessed;
    volatile int sampleRate;
    volatile int channels;
    volatile float lastPeakReductionDb;

    void setOffset(float[] off) {
        offset = off == null ? null : off.clone();
    }

    @Override
    protected AudioFormat onConfigure(AudioFormat in) throws UnhandledAudioFormatException {
        if (in.encoding != C.ENCODING_PCM_16BIT && in.encoding != C.ENCODING_PCM_FLOAT) {
            throw new UnhandledAudioFormatException(in);
        }
        return in;   // same format out
    }

    @Override
    protected void onFlush() {
        allocState();
    }

    @Override
    protected void onReset() {
        z1 = z2 = null;
        usedRate = 0;
        compEnv = limEnv = 0;
    }

    private void allocState() {
        int ch = Math.max(1, inputAudioFormat.channelCount);
        z1 = new double[FxSettings.BANDS][ch];
        z2 = new double[FxSettings.BANDS][ch];
        frame = new float[ch];
        compEnv = limEnv = 0;
    }

    private void updateCoefficients(Params m, float[] off, int rate) {
        anyBand = false;
        for (int b = 0; b < FxSettings.BANDS; b++) {
            float g = (m.active ? m.gainsDb[b] : 0f) + (off != null ? off[b] : 0f);
            g = Math.max(-40f, Math.min(24f, g));
            bandOn[b] = Math.abs(g) >= 0.05f;
            if (!bandOn[b]) continue;
            anyBand = true;
            double f0 = Math.min(EffectChain.CENTER[b], rate * 0.45);
            double A = Math.pow(10.0, g / 40.0);
            double w0 = 2 * Math.PI * f0 / rate;
            double cs = Math.cos(w0), alpha = Math.sin(w0) / (2 * Q);
            double a0 = 1 + alpha / A;
            coef[b][0] = (1 + alpha * A) / a0;
            coef[b][1] = (-2 * cs) / a0;
            coef[b][2] = (1 - alpha * A) / a0;
            coef[b][3] = (-2 * cs) / a0;
            coef[b][4] = (1 - alpha / A) / a0;
        }
        usedMaster = m;
        usedOffset = off;
        usedRate = rate;
    }

    @Override
    public void queueInput(ByteBuffer in) {
        in.order(java.nio.ByteOrder.nativeOrder());   // PCM is in native byte order
        int remaining = in.remaining();
        if (remaining == 0) return;
        ByteBuffer out = replaceOutputBuffer(remaining);
        if (z1 == null || z1[0].length != Math.max(1, inputAudioFormat.channelCount)) allocState();

        Params m = master;
        float[] off = offset;
        int rate = inputAudioFormat.sampleRate;
        if (m != usedMaster || off != usedOffset || rate != usedRate) updateCoefficients(m, off, rate);

        int ch = Math.max(1, inputAudioFormat.channelCount);
        boolean isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT;
        int frameBytes = ch * (isFloat ? 4 : 2);
        int frames = remaining / frameBytes;
        boolean dynamics = m.active && (m.ampLin != 1f || m.leftLin != 1f || m.rightLin != 1f || m.compRatio != 1f);
        boolean process = anyBand || dynamics;

        // envelope time constants
        double compAtt = Math.exp(-1.0 / (0.005 * rate)), compRel = Math.exp(-1.0 / (0.150 * rate));
        double limRel = Math.exp(-1.0 / (0.080 * rate));
        float maxRed = 1f;

        for (int f = 0; f < frames; f++) {
            for (int c = 0; c < ch; c++) frame[c] = isFloat ? in.getFloat() : in.getShort() / 32768f;
            if (process) {
                // 16-band EQ
                if (anyBand) {
                    for (int c = 0; c < ch; c++) {
                        double x = frame[c];
                        for (int b = 0; b < FxSettings.BANDS; b++) {
                            if (!bandOn[b]) continue;
                            double[] k = coef[b];
                            double y = k[0] * x + z1[b][c];
                            z1[b][c] = k[1] * x - k[3] * y + z2[b][c];
                            z2[b][c] = k[2] * x - k[4] * y;
                            x = y;
                        }
                        frame[c] = (float) x;
                    }
                }
                // amplifier + balance
                if (m.active) {
                    for (int c = 0; c < ch; c++) {
                        float g = m.ampLin;
                        if (ch >= 2 && c == 0) g *= m.leftLin;
                        else if (ch >= 2 && c == 1) g *= m.rightLin;
                        frame[c] *= g;
                    }
                }
                float peak = 0f;
                for (int c = 0; c < ch; c++) peak = Math.max(peak, Math.abs(frame[c]));
                float gain = 1f;
                // compressor (stereo-linked)
                if (m.active && m.compRatio > 1f) {
                    compEnv = peak > compEnv ? compAtt * compEnv + (1 - compAtt) * peak : compRel * compEnv + (1 - compRel) * peak;
                    if (compEnv > m.compThr) {
                        double outLvl = m.compThr * Math.pow(compEnv / m.compThr, 1.0 / m.compRatio);
                        gain = (float) (outLvl / compEnv);
                    }
                    gain *= m.makeupLin;
                }
                // limiter at -1 dBFS: instant attack, smooth release
                float p2 = peak * gain;
                limEnv = p2 > limEnv ? p2 : limRel * limEnv + (1 - limRel) * p2;
                if (limEnv > LIMIT) gain *= (float) (LIMIT / limEnv);
                if (gain < maxRed) maxRed = gain;
                for (int c = 0; c < ch; c++) frame[c] = Math.max(-1f, Math.min(1f, frame[c] * gain));
            }
            for (int c = 0; c < ch; c++) {
                if (isFloat) out.putFloat(frame[c]);
                else out.putShort((short) Math.round(frame[c] * 32767f));
            }
        }
        // copy any incomplete trailing bytes unchanged (should not happen)
        while (in.hasRemaining()) out.put(in.get());
        out.flip();

        framesProcessed += frames;
        sampleRate = rate;
        channels = ch;
        lastPeakReductionDb = (float) (20 * Math.log10(Math.max(1e-4f, maxRed)));
    }

    String describe() {
        if (framesProcessed == 0) return "built-in 16-band DSP ready (starts with playback)";
        return String.format(java.util.Locale.US, "built-in 16-band DSP ✓ running · %d Hz · %d ch · %.0f s processed%s",
                sampleRate, channels, framesProcessed / (double) Math.max(1, sampleRate),
                master.active ? "" : " · effects OFF (bypass)");
    }
}
