package de.jules.sonicmix;

import android.content.Context;
import android.media.AudioManager;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;

/** Owns the app's players: the main player and the two DJ decks. They live as long as the app process. */
final class PlaybackHub {
    private static ExoPlayer main;
    private static final ExoPlayer[] decks = new ExoPlayer[2];

    private PlaybackHub() {}

    static ExoPlayer main(Context c) {
        if (main == null) {
            DspProcessor dsp = new DspProcessor();
            main = build(c, true, dsp);
            register(c, main, "Player", dsp);
        }
        return main;
    }

    static ExoPlayer deck(Context c, int i) {
        if (decks[i] == null) {
            DspProcessor dsp = new DspProcessor();
            ExoPlayer p = build(c, false, dsp);
            // decks only need the sound
            p.setTrackSelectionParameters(p.getTrackSelectionParameters().buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build());
            decks[i] = p;
            register(c, p, i == 0 ? "Deck A" : "Deck B", dsp);
        }
        return decks[i];
    }

    static boolean anyDeckPlaying() {
        for (ExoPlayer p : decks) if (p != null && p.isPlaying()) return true;
        return false;
    }

    private static void register(Context c, ExoPlayer p, String label, DspProcessor dsp) {
        AudioManager am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        int session = am.generateAudioSessionId();
        p.setAudioSessionId(session);
        AudioEngine eng = AudioEngine.get(c);
        eng.attachOwn(session, label, p, dsp);
        p.addListener(new androidx.media3.common.Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (isPlaying) eng.onOwnPlaybackStarted(session);
            }
        });
    }

    private static ExoPlayer build(Context c, boolean handleFocus, DspProcessor dsp) {
        Context a = c.getApplicationContext();
        DefaultExtractorsFactory extractors = new DefaultExtractorsFactory()
                .setConstantBitrateSeekingEnabled(true);           // fast, accurate seeking in MP3/AAC without index
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)              // internet radio often redirects http <-> https
                .setUserAgent("SonicMix");
        DefaultDataSource.Factory data = new DefaultDataSource.Factory(a, http);
        // SonicMix's own DSP is inserted into the player's audio pipeline: works on every phone
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(a) {
            @Override
            protected AudioSink buildAudioSink(Context context, boolean enableFloatOutput,
                                               boolean enableAudioTrackPlaybackParams) {
                return new DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(new AudioProcessor[]{dsp})
                        .build();
            }
        }.setEnableDecoderFallback(true);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();
        return new ExoPlayer.Builder(a, renderers)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(data, extractors))
                .setAudioAttributes(attrs, handleFocus)
                .setHandleAudioBecomingNoisy(handleFocus)
                .setSeekBackIncrementMs(10_000)
                .setSeekForwardIncrementMs(10_000)
                .build();
    }
}
