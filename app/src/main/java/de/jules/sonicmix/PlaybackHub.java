package de.jules.sonicmix;

import android.content.Context;
import android.media.AudioManager;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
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
            main = build(c, true);
            register(c, main, "Player");
        }
        return main;
    }

    static ExoPlayer deck(Context c, int i) {
        if (decks[i] == null) {
            ExoPlayer p = build(c, false);
            // decks only need the sound
            p.setTrackSelectionParameters(p.getTrackSelectionParameters().buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build());
            decks[i] = p;
            register(c, p, i == 0 ? "Deck A" : "Deck B");
        }
        return decks[i];
    }

    static boolean anyDeckPlaying() {
        for (ExoPlayer p : decks) if (p != null && p.isPlaying()) return true;
        return false;
    }

    private static void register(Context c, ExoPlayer p, String label) {
        AudioManager am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        int session = am.generateAudioSessionId();
        p.setAudioSessionId(session);
        AudioEngine eng = AudioEngine.get(c);
        eng.attachOwn(session, label, p);
        p.addListener(new androidx.media3.common.Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (isPlaying) eng.onOwnPlaybackStarted(session);
            }
        });
    }

    private static ExoPlayer build(Context c, boolean handleFocus) {
        Context a = c.getApplicationContext();
        DefaultExtractorsFactory extractors = new DefaultExtractorsFactory()
                .setConstantBitrateSeekingEnabled(true);           // fast, accurate seeking in MP3/AAC without index
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)              // internet radio often redirects http <-> https
                .setUserAgent("SonicMix");
        DefaultDataSource.Factory data = new DefaultDataSource.Factory(a, http);
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(a).setEnableDecoderFallback(true);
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
