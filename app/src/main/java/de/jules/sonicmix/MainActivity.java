package de.jules.sonicmix;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public class MainActivity extends Activity {
    private static final int REQ_PERM = 1;
    private static final int REQ_OPEN_MAIN = 10;   // + deck index for decks (11, 12)
    private static final float[] SPEEDS = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f};

    private AudioEngine eng;
    private ExoPlayer player;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean syncing;

    // frame
    private final View[] pages = new View[5];
    private final Button[] tabs = new Button[5];
    private int currentTab;
    private TextView miniTitle;
    private Button miniPlay;

    // presets
    private final List<TextView> presetNames = new ArrayList<>();
    private final List<Button[]> slotRows = new ArrayList<>();

    // player page
    private PlayerView pv;
    private TextView npTitle, npArtist, posTv, durTv;
    private SeekBar posBar;
    private boolean userSeeking;
    private Button playBtn, shuffleBtn, repeatBtn, silenceBtn;
    private final Button[] speedBtns = new Button[SPEEDS.length];

    // equalizer
    private EqView eqView;

    // effects page
    private Switch fxOn, globalSw;
    private Spinner methodSp, virtModeSp, reverbSp;
    private SeekBar bassSb, balSb, ampSb, compSb, virtSb, mixSb;
    private TextView bassTv, balTv, ampTv, compTv, virtTv, mixTv, globalStatus, spatialTv;

    // library
    private List<Library.Track> audio = new ArrayList<>(), video = new ArrayList<>();
    private List<Library.Track> shown = new ArrayList<>();
    private boolean showVideo;
    private String filter = "";
    private BaseAdapter libAdapter;
    private TextView libInfo;
    private Button libMusicBtn, libVideoBtn;

    // DJ
    private final Deck[] decks = new Deck[2];
    private SeekBar xfader;
    private boolean sharpCurve;
    private int fadeSec = 8;
    private Runnable fadeRun;

    private final Runnable engListener = this::refreshFx;
    private int ticks;
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            for (Deck d : decks) if (d != null) d.tick();
            if (currentTab == 2 && globalStatus != null && (++ticks % 4) == 0) globalStatus.setText(eng.status());
            h.postDelayed(this, 300);
        }
    };

    // =====================================================================================
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        eng = AudioEngine.get(this);
        player = PlaybackHub.main(this);
        try {
            startService(new Intent(this, PlaybackService.class));
        } catch (Throwable ignored) {
        }
        setContentView(buildRoot());
        player.addListener(new Player.Listener() {
            @Override
            public void onEvents(Player p, Player.Events events) {
                refreshPlayer();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                toast("Cannot play this file: " + error.getErrorCodeName().replace("ERROR_CODE_", "").toLowerCase(Locale.US));
            }
        });
        eng.addListener(engListener);
        refreshFx();
        refreshPlayer();
        showTab(0);
        requestPerms();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        h.removeCallbacks(ticker);
        h.post(ticker);
        refreshFx();
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(ticker);
    }

    @Override
    protected void onDestroy() {
        eng.removeListener(engListener);
        if (pv != null) pv.setPlayer(null);
        super.onDestroy();
    }

    private void handleIntent(Intent i) {
        if (i == null || !Intent.ACTION_VIEW.equals(i.getAction()) || i.getData() == null) return;
        List<Library.Track> l = new ArrayList<>();
        l.add(Library.fromUri(this, i.getData()));
        playTracks(l, 0);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    // =====================================================================================
    // Frame: header, pages, mini player, tab bar
    private View buildRoot() {
        LinearLayout root = Ui.col(this);
        root.setBackgroundColor(Ui.BG);

        LinearLayout hdr = Ui.row(this);
        hdr.setPadding(dp(14), dp(10), dp(14), dp(6));
        TextView logo = Ui.text(this, "SonicMix", 20, Ui.ACCENT);
        logo.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.addView(logo);
        TextView ver = Ui.text(this, "  v" + BuildConfig.VERSION_NAME, 13, Ui.MUTED);
        hdr.addView(ver, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(hdr);

        FrameLayout content = new FrameLayout(this);
        pages[0] = scroll(buildPlayerPage());
        pages[1] = buildEqPage();
        pages[2] = scroll(buildFxPage());
        pages[3] = scroll(buildDjPage());
        pages[4] = buildLibraryPage();
        for (View p : pages) content.addView(p, new FrameLayout.LayoutParams(-1, -1));
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout mini = Ui.row(this);
        mini.setBackgroundColor(Ui.CARD);
        mini.setPadding(dp(10), dp(4), dp(6), dp(4));
        miniTitle = Ui.text(this, "Nothing playing", 13, Ui.TEXT);
        miniTitle.setSingleLine(true);
        miniTitle.setEllipsize(TextUtils.TruncateAt.END);
        miniTitle.setOnClickListener(v -> showTab(0));
        mini.addView(miniTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        mini.addView(Ui.btn(this, "⏮", v -> player.seekToPreviousMediaItem()));
        miniPlay = Ui.btn(this, "▶", v -> togglePlay());
        mini.addView(miniPlay);
        mini.addView(Ui.btn(this, "⏭", v -> player.seekToNextMediaItem()));
        root.addView(mini);

        LinearLayout nav = Ui.row(this);
        nav.setBackgroundColor(0xFF0A0D12);
        nav.setPadding(dp(4), dp(2), dp(4), dp(4));
        String[] names = {"Player", "EQ 16", "Effects", "DJ", "Library"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            tabs[i] = Ui.addW(nav, Ui.btn(this, names[i], v -> showTab(idx)));
        }
        root.addView(nav);
        return root;
    }

    private ScrollView scroll(View v) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.addView(v);
        return s;
    }

    private LinearLayout pageCol() {
        LinearLayout l = Ui.col(this);
        l.setPadding(dp(10), dp(4), dp(10), dp(12));
        return l;
    }

    private void showTab(int i) {
        currentTab = i;
        for (int k = 0; k < pages.length; k++) {
            pages[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
            Ui.highlight(this, tabs[k], k == i, Ui.ACCENT);
        }
    }

    // =====================================================================================
    // Presets (shared bar on several pages)
    private View presetBar() {
        LinearLayout box = Ui.card(this);
        LinearLayout r1 = Ui.row(this);
        TextView name = Ui.text(this, "", 14, Ui.TEXT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        presetNames.add(name);
        r1.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        r1.addView(Ui.btn(this, "Presets ▾", v -> choosePreset()));
        View gap = new View(this);
        r1.addView(gap, new LinearLayout.LayoutParams(dp(6), 1));
        r1.addView(Ui.btn(this, "Save as…", v -> savePresetDialog()));
        box.addView(r1);
        LinearLayout r2 = Ui.row(this);
        Button[] slots = new Button[Presets.SLOTS];
        for (int i = 0; i < Presets.SLOTS; i++) {
            final int k = i + 1;
            Button b = Ui.addW(r2, Ui.btn(this, "U" + k, v -> loadSlot(k)));
            b.setOnLongClickListener(v -> {
                storeSlot(k);
                return true;
            });
            slots[i] = b;
        }
        slotRows.add(slots);
        box.addView(r2);
        box.addView(Ui.text(this, "U1–U5 = your own settings: tap to load, long-press to store the current sound.", 11, Ui.MUTED));
        return box;
    }

    private void choosePreset() {
        new AlertDialog.Builder(this)
                .setTitle("Sound presets")
                .setItems(Presets.CATEGORIES, (d, w) -> choosePresetIn(Presets.CATEGORIES[w]))
                .show();
    }

    private void choosePresetIn(String cat) {
        final boolean mine = Presets.MINE.equals(cat);
        final List<Presets.P> list = new ArrayList<>();
        if (mine) list.addAll(Presets.user(this));
        else for (Presets.P p : Presets.builtIn()) if (p.cat.equals(cat)) list.add(p);
        if (list.isEmpty()) {
            toast("No saved presets yet. Use \"Save as…\" to create one.");
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(cat)
                .setItems(names, (d, w) -> applyPreset(list.get(w), mine));
        if (mine) b.setNeutralButton("Delete…", (d, w) -> deletePresetDialog(list));
        b.show();
    }

    private void deletePresetDialog(List<Presets.P> list) {
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
        new AlertDialog.Builder(this).setTitle("Delete which preset?")
                .setItems(names, (d, w) -> {
                    Presets.deleteUser(this, names[w]);
                    toast("Deleted \"" + names[w] + "\"");
                }).show();
    }

    private void applyPreset(Presets.P p, boolean full) {
        FxSettings s = p.s.copy();
        if (!full) {   // built-in presets keep your balance, amplifier and output choice
            s.balance = eng.cur.balance;
            s.amp = eng.cur.amp;
            s.virtMode = eng.cur.virtMode;
        }
        s.enabled = true;
        s.name = p.name;
        eng.set(s);
        toast("Sound: " + p.name);
    }

    private String baseName() {
        String n = eng.cur.name;
        return n.endsWith(" *") ? n.substring(0, n.length() - 2) : n;
    }

    private void savePresetDialog() {
        EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setText(baseName());
        et.selectAll();
        new AlertDialog.Builder(this).setTitle("Save current sound as preset")
                .setView(et)
                .setPositiveButton("Save", (d, w) -> {
                    String n = et.getText().toString().trim();
                    if (n.isEmpty()) n = "My sound";
                    Presets.saveUser(this, n, eng.cur);
                    FxSettings s = eng.cur.copy();
                    s.name = n;
                    eng.set(s);
                    toast("Saved \"" + n + "\" in My presets");
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void loadSlot(int k) {
        FxSettings s = Presets.slot(this, k);
        if (s == null) {
            toast("U" + k + " is empty: long-press it to store the current sound");
            return;
        }
        eng.set(s.copy());
        toast("U" + k + ": " + s.name);
    }

    private void storeSlot(int k) {
        FxSettings s = eng.cur.copy();
        if (!s.name.startsWith("U" + k)) s.name = "U" + k + " · " + baseName();
        Presets.saveSlot(this, k, s);
        eng.set(s);
        toast("Current sound stored in U" + k);
    }

    private void refreshSlots() {
        for (Button[] row : slotRows) {
            for (int i = 0; i < row.length; i++) {
                boolean filled = Presets.slot(this, i + 1) != null;
                row[i].setText(filled ? "U" + (i + 1) + " ●" : "U" + (i + 1));
            }
        }
    }

    /** Apply a change to the current settings (marks the preset as modified). */
    private void edit(Consumer<FxSettings> f) {
        if (syncing) return;
        FxSettings s = eng.cur.copy();
        f.accept(s);
        if (!s.name.endsWith(" *")) s.name = s.name + " *";
        eng.set(s);
    }

    // =====================================================================================
    // Player page
    private View buildPlayerPage() {
        LinearLayout page = pageCol();

        pv = new PlayerView(this);
        pv.setUseController(false);
        pv.setPlayer(player);
        pv.setDefaultArtwork(getDrawable(R.mipmap.ic_launcher));
        pv.setBackground(Ui.round(0xFF000000, dp(14)));
        pv.setOnClickListener(v -> openFullscreen());
        LinearLayout.LayoutParams pvlp = new LinearLayout.LayoutParams(-1, dp(220));
        pvlp.setMargins(0, dp(4), 0, dp(6));
        page.addView(pv, pvlp);

        npTitle = Ui.text(this, "Nothing playing", 19, Ui.TEXT);
        npTitle.setTypeface(Typeface.DEFAULT_BOLD);
        npTitle.setSingleLine(true);
        npTitle.setEllipsize(TextUtils.TruncateAt.END);
        page.addView(npTitle);
        npArtist = Ui.text(this, "Open the Library tab, pick a file, or share a file to SonicMix", 13, Ui.MUTED);
        page.addView(npArtist);

        posBar = new SeekBar(this);
        posBar.setMax(1000);
        posBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        posBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        posBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) {
                    long d = player.getDuration();
                    if (d > 0) posTv.setText(Ui.time(d * p / 1000));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                userSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                userSeeking = false;
                long d = player.getDuration();
                if (d > 0) player.seekTo(d * s.getProgress() / 1000);
            }
        });
        page.addView(posBar, Ui.matchWrap());
        LinearLayout times = Ui.row(this);
        posTv = Ui.text(this, "0:00", 12, Ui.MUTED);
        durTv = Ui.text(this, "0:00", 12, Ui.MUTED);
        durTv.setGravity(Gravity.END);
        times.addView(posTv, new LinearLayout.LayoutParams(0, -2, 1f));
        times.addView(durTv, new LinearLayout.LayoutParams(0, -2, 1f));
        page.addView(times);

        LinearLayout r1 = Ui.row(this);
        Ui.addW(r1, Ui.btn(this, "⏮", v -> player.seekToPrevious()));
        Ui.addW(r1, Ui.btn(this, "−30s", v -> seekBy(-30_000)));
        Ui.addW(r1, Ui.btn(this, "−10s", v -> seekBy(-10_000)));
        playBtn = Ui.addW(r1, Ui.btn(this, "▶", v -> togglePlay()));
        playBtn.setTextSize(20);
        Ui.addW(r1, Ui.btn(this, "+10s", v -> seekBy(10_000)));
        Ui.addW(r1, Ui.btn(this, "+30s", v -> seekBy(30_000)));
        Ui.addW(r1, Ui.btn(this, "⏭", v -> player.seekToNextMediaItem()));
        page.addView(r1);

        LinearLayout r2 = Ui.row(this);
        Ui.addW(r2, scanButton("◀◀ Rewind (hold)", -2_000));
        Ui.addW(r2, scanButton("Fast forward (hold) ▶▶", 2_000));
        page.addView(r2);

        page.addView(Ui.title(this, "Playback speed (pitch stays natural)"));
        LinearLayout r3 = Ui.row(this);
        for (int i = 0; i < SPEEDS.length; i++) {
            final float sp = SPEEDS[i];
            speedBtns[i] = Ui.addW(r3, Ui.btn(this, (sp == (int) sp ? String.valueOf((int) sp) : String.valueOf(sp)) + "×",
                    v -> player.setPlaybackSpeed(sp)));
            speedBtns[i].setTextSize(12);
        }
        page.addView(r3);

        LinearLayout r4 = Ui.row(this);
        shuffleBtn = Ui.addW(r4, Ui.btn(this, "Shuffle", v -> player.setShuffleModeEnabled(!player.getShuffleModeEnabled())));
        repeatBtn = Ui.addW(r4, Ui.btn(this, "Repeat: off", v -> cycleRepeat()));
        silenceBtn = Ui.addW(r4, Ui.btn(this, "Skip silence", v -> {
            player.setSkipSilenceEnabled(!player.getSkipSilenceEnabled());
            refreshPlayer();
        }));
        Ui.addW(r4, Ui.btn(this, "Queue", v -> showQueue()));
        page.addView(r4);

        LinearLayout r5 = Ui.row(this);
        Ui.addW(r5, Ui.btn(this, "Open files…", v -> openFiles(REQ_OPEN_MAIN)));
        Ui.addW(r5, Ui.btn(this, "Stream URL…", v -> urlDialog(-1)));
        Ui.addW(r5, Ui.btn(this, "Full screen", v -> openFullscreen()));
        page.addView(r5);

        page.addView(presetBar());
        page.addView(Ui.text(this, "Tip: \"Skip silence\" + 1.25–1.5× is great for lectures and podcasts. "
                + "Tap the picture for full-screen video.", 12, Ui.MUTED));
        return page;
    }

    private static final class Scanner implements Runnable {
        final MainActivity a;
        final int step;
        int n;

        Scanner(MainActivity a, int step) {
            this.a = a;
            this.step = step;
        }

        @Override
        public void run() {
            n++;
            a.seekBy(n > 20 ? step * 4L : n > 8 ? step * 2L : step);   // accelerates while held
            a.h.postDelayed(this, 150);
        }
    }

    private Button scanButton(String label, int step) {
        Button b = Ui.btn(this, label, null);
        b.setTextSize(13);
        final Scanner sc = new Scanner(this, step);
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    sc.n = 0;
                    Ui.highlight(this, b, true, Ui.ACCENT);
                    h.post(sc);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    h.removeCallbacks(sc);
                    Ui.highlight(this, b, false, Ui.ACCENT);
                    return true;
                default:
                    return false;
            }
        });
        return b;
    }

    void seekBy(long ms) {
        if (player.getMediaItemCount() == 0) return;
        long d = player.getDuration();
        long t = Math.max(0, player.getCurrentPosition() + ms);
        if (d != C.TIME_UNSET && d > 0 && t > d - 300) t = Math.max(0, d - 300);
        player.seekTo(t);
    }

    private void togglePlay() {
        if (player.getMediaItemCount() == 0) {
            showTab(4);
            toast("Choose something to play");
            return;
        }
        if (player.isPlaying()) player.pause();
        else {
            if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0);
            if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
            player.play();
        }
    }

    private void cycleRepeat() {
        int m = player.getRepeatMode();
        player.setRepeatMode(m == Player.REPEAT_MODE_OFF ? Player.REPEAT_MODE_ALL
                : m == Player.REPEAT_MODE_ALL ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
    }

    private void showQueue() {
        int n = player.getMediaItemCount();
        if (n == 0) {
            toast("The queue is empty");
            return;
        }
        String[] items = new String[n];
        for (int i = 0; i < n; i++) {
            MediaMetadata md = player.getMediaItemAt(i).mediaMetadata;
            items[i] = (i == player.getCurrentMediaItemIndex() ? "▶ " : "   ") + (md.title != null ? md.title : "Track " + (i + 1));
        }
        new AlertDialog.Builder(this).setTitle("Queue (" + n + ")")
                .setItems(items, (d, w) -> {
                    player.seekTo(w, 0);
                    player.play();
                })
                .setNegativeButton("Clear queue", (d, w) -> player.clearMediaItems())
                .setPositiveButton("Close", null).show();
    }

    private void openFullscreen() {
        if (player.getMediaItemCount() == 0) return;
        Dialog dlg = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        PlayerView full = new PlayerView(this);
        full.setUseController(true);
        full.setShowFastForwardButton(true);
        full.setShowRewindButton(true);
        full.setDefaultArtwork(getDrawable(R.mipmap.ic_launcher));
        dlg.setContentView(full);
        PlayerView.switchTargetView(player, pv, full);
        dlg.setOnDismissListener(d -> PlayerView.switchTargetView(player, full, pv));
        dlg.show();
    }

    private void updateProgress() {
        if (posBar == null) return;
        long d = player.getDuration();
        long p = player.getCurrentPosition();
        if (!userSeeking) {
            posBar.setProgress(d > 0 ? (int) (p * 1000 / d) : 0);
            posTv.setText(Ui.time(p));
        }
        durTv.setText(d == C.TIME_UNSET || d <= 0 ? (player.isCurrentMediaItemLive() ? "LIVE" : "--:--") : Ui.time(d));
    }

    private void refreshPlayer() {
        if (npTitle == null) return;
        MediaMetadata md = player.getMediaMetadata();
        boolean has = player.getMediaItemCount() > 0;
        String t = md.title != null ? md.title.toString() : (has ? "Track" : "Nothing playing");
        String a = md.artist != null ? md.artist.toString() : "";
        npTitle.setText(t);
        npArtist.setText(a.isEmpty() ? (has ? (player.getCurrentMediaItemIndex() + 1) + " / " + player.getMediaItemCount() : "") : a);
        miniTitle.setText(has ? t + (a.isEmpty() ? "" : " — " + a) : "Nothing playing");
        boolean playing = player.isPlaying();
        playBtn.setText(playing ? "❚❚" : "▶");
        miniPlay.setText(playing ? "❚❚" : "▶");
        Ui.highlight(this, playBtn, playing, Ui.ACCENT);
        Ui.highlight(this, shuffleBtn, player.getShuffleModeEnabled(), Ui.ACCENT);
        int m = player.getRepeatMode();
        repeatBtn.setText(m == Player.REPEAT_MODE_OFF ? "Repeat: off" : m == Player.REPEAT_MODE_ALL ? "Repeat: all" : "Repeat: one");
        Ui.highlight(this, repeatBtn, m != Player.REPEAT_MODE_OFF, Ui.ACCENT);
        Ui.highlight(this, silenceBtn, player.getSkipSilenceEnabled(), Ui.ACCENT);
        float speed = player.getPlaybackParameters().speed;
        for (int i = 0; i < SPEEDS.length; i++) Ui.highlight(this, speedBtns[i], Math.abs(SPEEDS[i] - speed) < 0.01f, Ui.ACCENT);
        updateProgress();
    }

    // =====================================================================================
    // Equalizer page
    private View buildEqPage() {
        LinearLayout page = pageCol();
        page.addView(presetBar());
        TextView info = Ui.text(this, "16-band equalizer · 25 Hz – 20 kHz · ±15 dB. Drag a column up or down. "
                + "Dashed line = result including the bass booster.", 12, Ui.MUTED);
        page.addView(info);
        eqView = new EqView(this);
        eqView.setListener((band, db) -> edit(s -> s.eq[band] = db));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1f);
        lp.setMargins(0, dp(6), 0, dp(6));
        page.addView(eqView, lp);
        LinearLayout r = Ui.row(this);
        Ui.addW(r, Ui.btn(this, "Reset flat", v -> edit(s -> s.eq = new float[FxSettings.BANDS])));
        Ui.addW(r, Ui.btn(this, "All −1 dB", v -> edit(s -> shiftAll(s, -1f))));
        Ui.addW(r, Ui.btn(this, "All +1 dB", v -> edit(s -> shiftAll(s, 1f))));
        Ui.addW(r, Ui.btn(this, "Effects ›", v -> showTab(2)));
        page.addView(r);
        return page;
    }

    private static void shiftAll(FxSettings s, float d) {
        for (int i = 0; i < s.eq.length; i++) s.eq[i] = Math.max(-EqView.MAX, Math.min(EqView.MAX, s.eq[i] + d));
    }

    private static float[] bassCurve(FxSettings s) {
        float[] b = new float[FxSettings.BANDS];
        for (int i = 0; i < b.length; i++) b[i] = s.bass / 100f * EffectChain.BASS_MAX_DB * EffectChain.BASS_SHAPE[i];
        return b;
    }

    // =====================================================================================
    // Effects page
    private TextView label(LinearLayout parent, String s) {
        TextView t = Ui.text(this, s, 14, Ui.TEXT);
        t.setPadding(0, dp(8), 0, 0);
        parent.addView(t);
        return t;
    }

    private Spinner spinner(String[] items, Consumer<Integer> onSel) {
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, items);
        sp.setAdapter(ad);
        sp.setBackground(Ui.round(Ui.CARD2, dp(10)));
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (!syncing) onSel.accept(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        return sp;
    }

    private View buildFxPage() {
        LinearLayout page = pageCol();
        page.addView(presetBar());

        // master + global
        LinearLayout g = Ui.card(this);
        fxOn = new Switch(this);
        fxOn.setText("Sound effects ON");
        fxOn.setTextColor(Ui.TEXT);
        fxOn.setTextSize(15);
        fxOn.setOnCheckedChangeListener((b, on) -> {
            if (syncing) return;
            FxSettings s = eng.cur.copy();
            s.enabled = on;
            eng.set(s);
        });
        g.addView(fxOn);
        globalSw = new Switch(this);
        globalSw.setText("Apply to ALL phone sounds (global mode)");
        globalSw.setTextColor(Ui.TEXT);
        globalSw.setTextSize(15);
        globalSw.setPadding(0, dp(10), 0, 0);
        globalSw.setOnCheckedChangeListener((b, on) -> {
            if (!syncing) toggleGlobal(on);
        });
        g.addView(globalSw);
        g.addView(Ui.text(this, "Method", 12, Ui.MUTED));
        methodSp = spinner(new String[]{"Output mix (experimental, often ignored by Samsung)",
                "Music & video apps (per-app sessions) – recommended"}, pos -> {
            if (pos != eng.globalMethod()) eng.setGlobalMethod(pos);
        });
        g.addView(methodSp, Ui.matchWrap());
        globalStatus = Ui.text(this, "", 12, Ui.MUTED);
        globalStatus.setPadding(0, dp(6), 0, 0);
        g.addView(globalStatus);
        page.addView(g);

        // bass, balance, amplifier
        LinearLayout c1 = Ui.card(this);
        c1.addView(Ui.title(this, "Bass · Balance · Volume"));
        bassTv = label(c1, "");
        bassSb = Ui.seek(this, 100, 0, Ui.ACCENT, v -> edit(s -> s.bass = v));
        c1.addView(bassSb, Ui.matchWrap());
        balTv = label(c1, "");
        balSb = Ui.seek(this, 200, 100, Ui.ACCENT, v -> edit(s -> s.balance = Math.abs(v - 100) <= 3 ? 0 : v - 100));
        c1.addView(balSb, Ui.matchWrap());
        LinearLayout br = Ui.row(this);
        Ui.addW(br, Ui.btn(this, "◀ Left", v -> edit(s -> s.balance = Math.max(-100, s.balance - 10))));
        Ui.addW(br, Ui.btn(this, "Centre", v -> edit(s -> s.balance = 0)));
        Ui.addW(br, Ui.btn(this, "Right ▶", v -> edit(s -> s.balance = Math.min(100, s.balance + 10))));
        c1.addView(br);
        ampTv = label(c1, "");
        ampSb = Ui.seek(this, 100, 0, Ui.ACCENT2, v -> edit(s -> s.amp = v));
        c1.addView(ampSb, Ui.matchWrap());
        c1.addView(Ui.text(this, "The built-in limiter prevents clipping. High boost on the phone speaker can distort; "
                + "protect your hearing on headphones.", 11, Ui.WARN));
        compTv = label(c1, "");
        compSb = Ui.seek(this, 100, 0, Ui.ACCENT, v -> edit(s -> s.compress = v));
        c1.addView(compSb, Ui.matchWrap());
        c1.addView(Ui.text(this, "Compression evens out loud and quiet passages (night mode, speech, car).", 11, Ui.MUTED));
        page.addView(c1);

        // spatial
        LinearLayout c2 = Ui.card(this);
        c2.addView(Ui.title(this, "Spatial / surround for films"));
        virtTv = label(c2, "");
        virtSb = Ui.seek(this, 100, 0, Ui.ACCENT, v -> edit(s -> s.virt = v));
        c2.addView(virtSb, Ui.matchWrap());
        c2.addView(Ui.text(this, "Listening on", 12, Ui.MUTED));
        virtModeSp = spinner(new String[]{"Auto", "Headphones / earbuds (binaural 3D)", "Speakers (transaural wide)"},
                pos -> {
                    if (pos != eng.cur.virtMode) edit(s -> s.virtMode = pos);
                });
        c2.addView(virtModeSp, Ui.matchWrap());
        c2.addView(Ui.text(this, "Room effect (SonicMix player and DJ)", 12, Ui.MUTED));
        reverbSp = spinner(AudioEngine.ROOMS, pos -> {
            if (pos != eng.cur.reverb) edit(s -> s.reverb = pos);
        });
        c2.addView(reverbSp, Ui.matchWrap());
        mixTv = label(c2, "");
        mixSb = Ui.seek(this, 100, 25, Ui.ACCENT, v -> edit(s -> s.reverbMix = v));
        c2.addView(mixSb, Ui.matchWrap());
        spatialTv = Ui.text(this, "", 11, Ui.MUTED);
        spatialTv.setPadding(0, dp(6), 0, 0);
        c2.addView(spatialTv);
        page.addView(c2);
        return page;
    }

    private void toggleGlobal(boolean on) {
        Intent i = new Intent(this, GlobalFxService.class);
        try {
            if (on) startForegroundService(i);
            else stopService(i);
        } catch (Throwable t) {
            toast("Could not switch global mode: " + t.getMessage());
        }
    }

    private String spatialInfo() {
        StringBuilder b = new StringBuilder();
        if (Build.VERSION.SDK_INT >= 32) {
            try {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                android.media.Spatializer sp = am.getSpatializer();
                b.append("Android spatial audio: ")
                        .append(sp.getImmersiveAudioLevel() != android.media.Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE ? "supported" : "not supported")
                        .append(sp.isEnabled() ? ", ON" : ", off").append(".\n");
            } catch (Throwable ignored) {
            }
        }
        b.append("Film presets (Presets ▾ › Film & spatial) emulate cinema surround, 3D height and wide sound stages. "
                + "Real Dolby Atmos / DTS decoding is licensed and built into the phone: on Samsung go to Settings › "
                + "Sounds and vibration › Sound quality and effects › Dolby Atmos. It works together with SonicMix.");
        return b.toString();
    }

    private void refreshFx() {
        if (fxOn == null) return;
        syncing = true;
        try {
            FxSettings s = eng.cur;
            String nm = "Sound: " + s.name + (s.enabled ? "" : "  (effects OFF)");
            for (TextView t : presetNames) t.setText(nm);
            eqView.setGains(s.eq, bassCurve(s));
            fxOn.setChecked(s.enabled);
            globalSw.setChecked(eng.isGlobalOn());
            if (methodSp.getSelectedItemPosition() != eng.globalMethod()) methodSp.setSelection(eng.globalMethod());
            globalStatus.setText(eng.status());
            bassSb.setProgress(s.bass);
            bassTv.setText(String.format(Locale.US, "Bass booster: +%.1f dB", s.bass * EffectChain.BASS_MAX_DB / 100f));
            balSb.setProgress(s.balance + 100);
            if (s.balance == 0) balTv.setText("Balance: centre");
            else balTv.setText(String.format(Locale.US, "Balance: left %d%% · right %d%%",
                    s.balance > 0 ? 100 - s.balance : 100, s.balance < 0 ? 100 + s.balance : 100));
            ampSb.setProgress(s.amp);
            ampTv.setText(String.format(Locale.US, "Volume amplifier: +%.1f dB", s.amp * EffectChain.AMP_MAX_DB / 100f));
            compSb.setProgress(s.compress);
            compTv.setText("Compression: " + s.compress + "%");
            virtSb.setProgress(s.virt);
            virtTv.setText("Surround strength: " + s.virt + "%");
            if (virtModeSp.getSelectedItemPosition() != s.virtMode) virtModeSp.setSelection(s.virtMode);
            if (reverbSp.getSelectedItemPosition() != s.reverb) reverbSp.setSelection(s.reverb);
            mixSb.setProgress(s.reverbMix);
            mixTv.setText("Room mix: " + s.reverbMix + "%");
            spatialTv.setText(spatialInfo());
            refreshSlots();
        } finally {
            syncing = false;
        }
    }

    // =====================================================================================
    // Library page
    private View buildLibraryPage() {
        LinearLayout page = pageCol();
        LinearLayout r = Ui.row(this);
        libMusicBtn = Ui.addW(r, Ui.btn(this, "Music", v -> {
            showVideo = false;
            applyFilter();
        }));
        libVideoBtn = Ui.addW(r, Ui.btn(this, "Videos", v -> {
            showVideo = true;
            applyFilter();
        }));
        Ui.addW(r, Ui.btn(this, "Open files…", v -> openFiles(REQ_OPEN_MAIN)));
        Ui.addW(r, Ui.btn(this, "URL…", v -> urlDialog(-1)));
        page.addView(r);

        EditText search = new EditText(this);
        search.setHint("Search title or artist");
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.MUTED);
        search.setBackground(Ui.round(Ui.CARD2, dp(10)));
        search.setPadding(dp(12), dp(10), dp(12), dp(10));
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable e) {
                filter = e.toString().trim().toLowerCase(Locale.ROOT);
                applyFilter();
            }
        });
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.setMargins(dp(3), dp(4), dp(3), dp(4));
        page.addView(search, slp);

        LinearLayout r2 = Ui.row(this);
        libInfo = Ui.text(this, "", 12, Ui.MUTED);
        r2.addView(libInfo, new LinearLayout.LayoutParams(0, -2, 1f));
        r2.addView(Ui.btn(this, "Rescan", v -> {
            requestPerms();
            reloadLibrary();
        }));
        page.addView(r2);

        ListView list = new ListView(this);
        list.setDivider(new android.graphics.drawable.ColorDrawable(0xFF1E242D));
        list.setDividerHeight(1);
        libAdapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return shown.size();
            }

            @Override
            public Object getItem(int i) {
                return shown.get(i);
            }

            @Override
            public long getItemId(int i) {
                return i;
            }

            @Override
            public View getView(int i, View cv, ViewGroup parent) {
                LinearLayout l;
                TextView[] tv;
                if (cv == null) {
                    l = Ui.col(MainActivity.this);
                    l.setPadding(dp(8), dp(8), dp(8), dp(8));
                    TextView t1 = Ui.text(MainActivity.this, "", 15, Ui.TEXT);
                    t1.setSingleLine(true);
                    t1.setEllipsize(TextUtils.TruncateAt.END);
                    TextView t2 = Ui.text(MainActivity.this, "", 12, Ui.MUTED);
                    t2.setSingleLine(true);
                    l.addView(t1);
                    l.addView(t2);
                    tv = new TextView[]{t1, t2};
                    l.setTag(tv);
                } else {
                    l = (LinearLayout) cv;
                    tv = (TextView[]) l.getTag();
                }
                Library.Track t = shown.get(i);
                tv[0].setText((t.video ? "🎬  " : "♪  ") + t.title);
                String sub = t.artist;
                if (t.duration > 0) sub = (sub.isEmpty() ? "" : sub + " · ") + Ui.time(t.duration);
                tv[1].setText(sub);
                return l;
            }
        };
        list.setAdapter(libAdapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            playTracks(new ArrayList<>(shown), pos);
            showTab(0);
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            trackMenu(shown.get(pos), pos);
            return true;
        });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        page.addView(Ui.text(this, "Tap = play · long-press = play next, add to queue or load into a DJ deck", 11, Ui.MUTED));
        return page;
    }

    private void trackMenu(Library.Track t, int pos) {
        String[] opts = {"Play now", "Play next", "Add to queue", "Load into DJ deck A", "Load into DJ deck B"};
        new AlertDialog.Builder(this).setTitle(t.title).setItems(opts, (d, w) -> {
            switch (w) {
                case 0:
                    playTracks(new ArrayList<>(shown), pos);
                    showTab(0);
                    break;
                case 1:
                case 2:
                    boolean empty = player.getMediaItemCount() == 0;
                    if (empty || w == 2) player.addMediaItem(t.item());
                    else player.addMediaItem(player.getCurrentMediaItemIndex() + 1, t.item());
                    if (empty) {
                        player.prepare();
                        player.play();
                    }
                    toast(w == 1 ? "Plays next" : "Added to queue");
                    break;
                default:
                    decks[w - 3].load(t);
                    showTab(3);
            }
        }).show();
    }

    private void applyFilter() {
        if (libAdapter == null) return;
        List<Library.Track> src = showVideo ? video : audio;
        List<Library.Track> out = new ArrayList<>();
        for (Library.Track t : src) {
            if (filter.isEmpty() || t.title.toLowerCase(Locale.ROOT).contains(filter)
                    || t.artist.toLowerCase(Locale.ROOT).contains(filter)) out.add(t);
        }
        shown = out;
        libAdapter.notifyDataSetChanged();
        Ui.highlight(this, libMusicBtn, !showVideo, Ui.ACCENT);
        Ui.highlight(this, libVideoBtn, showVideo, Ui.ACCENT);
        if (src.isEmpty()) {
            libInfo.setText(hasMediaPermission() ? "No " + (showVideo ? "videos" : "music") + " found on this phone. Use \"Open files…\"."
                    : "Allow access to music and videos, then tap Rescan.");
        } else {
            libInfo.setText(out.size() + " of " + src.size() + (showVideo ? " videos" : " tracks"));
        }
    }

    private void reloadLibrary() {
        new Thread(() -> {
            List<Library.Track> a = Library.load(this, false);
            List<Library.Track> v = Library.load(this, true);
            runOnUiThread(() -> {
                audio = a;
                video = v;
                applyFilter();
            });
        }).start();
    }

    private void playTracks(List<Library.Track> list, int index) {
        if (list.isEmpty()) return;
        List<MediaItem> items = new ArrayList<>(list.size());
        for (Library.Track t : list) items.add(t.item());
        player.setMediaItems(items, index, 0);
        player.prepare();
        player.play();
        try {
            startService(new Intent(this, PlaybackService.class));
        } catch (Throwable ignored) {
        }
    }

    private void openFiles(int requestCode) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*", "application/ogg", "application/octet-stream"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, requestCode == REQ_OPEN_MAIN);
        try {
            startActivityForResult(i, requestCode);
        } catch (Throwable t) {
            toast("No file picker available");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        List<Library.Track> tracks = new ArrayList<>();
        for (Uri u : uris) {
            try {
                getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {
            }
            tracks.add(Library.fromUri(this, u));
        }
        if (tracks.isEmpty()) return;
        if (requestCode == REQ_OPEN_MAIN) {
            playTracks(tracks, 0);
            showTab(0);
        } else {
            int d = requestCode - REQ_OPEN_MAIN - 1;
            if (d >= 0 && d < 2) decks[d].load(tracks.get(0));
        }
    }

    /** @param deck -1 = main player, 0/1 = DJ deck */
    private void urlDialog(int deck) {
        EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setHint("https://… (mp3, aac, m3u8 radio, podcast episode)");
        et.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        new AlertDialog.Builder(this).setTitle("Play from the internet")
                .setView(et)
                .setPositiveButton("Play", (d, w) -> {
                    String u = et.getText().toString().trim();
                    if (u.isEmpty()) return;
                    if (!u.contains("://")) u = "https://" + u;
                    Library.Track t = Library.fromUrl(u);
                    if (deck < 0) {
                        List<Library.Track> l = new ArrayList<>();
                        l.add(t);
                        playTracks(l, 0);
                        showTab(0);
                    } else {
                        decks[deck].load(t);
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private boolean hasMediaPermission() {
        String p = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestPerms() {
        List<String> need = new ArrayList<>();
        String[] wanted = Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        for (String p : wanted) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        if (need.isEmpty()) reloadLibrary();
        else requestPermissions(need.toArray(new String[0]), REQ_PERM);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERM) reloadLibrary();
    }

    // =====================================================================================
    // DJ page
    private View buildDjPage() {
        LinearLayout page = pageCol();
        page.addView(Ui.text(this, "DJ mode: mix two sources (library, any file incl. SD card / USB / Drive, or internet streams). "
                + "The master EQ and effects apply to the mix.", 12, Ui.MUTED));
        decks[0] = new Deck(0);
        decks[1] = new Deck(1);
        page.addView(decks[0].build());

        LinearLayout x = Ui.card(this);
        TextView xt = Ui.text(this, "A  ◀  CROSSFADER  ▶  B", 14, Ui.TEXT);
        xt.setGravity(Gravity.CENTER);
        xt.setTypeface(Typeface.DEFAULT_BOLD);
        x.addView(xt, Ui.matchWrap());
        xfader = Ui.seek(this, 100, 50, Ui.ACCENT2, v -> {
            if (fadeRun != null) h.removeCallbacks(fadeRun);
            applyMix();
        });
        x.addView(xfader, Ui.matchWrap());
        LinearLayout xr = Ui.row(this);
        Ui.addW(xr, Ui.btn(this, "◀ Auto to A", v -> autoFade(0f)));
        Ui.addW(xr, Ui.btn(this, "Centre", v -> {
            if (fadeRun != null) h.removeCallbacks(fadeRun);
            xfader.setProgress(50);
            applyMix();
        }));
        Ui.addW(xr, Ui.btn(this, "Auto to B ▶", v -> autoFade(1f)));
        x.addView(xr);
        LinearLayout xr2 = Ui.row(this);
        Button fadeB = Ui.addW(xr2, Ui.btn(this, "Auto-fade: 8 s", null));
        fadeB.setOnClickListener(v -> {
            fadeSec = fadeSec == 4 ? 8 : fadeSec == 8 ? 16 : fadeSec == 16 ? 32 : 4;
            fadeB.setText("Auto-fade: " + fadeSec + " s");
        });
        Button curveB = Ui.addW(xr2, Ui.btn(this, "Curve: smooth", null));
        curveB.setOnClickListener(v -> {
            sharpCurve = !sharpCurve;
            curveB.setText(sharpCurve ? "Curve: sharp cut" : "Curve: smooth");
            applyMix();
        });
        x.addView(xr2);
        page.addView(x);

        page.addView(decks[1].build());
        page.addView(Ui.text(this, "How to mix: load a track on each deck, tap TAP on the beat (3+ times) on both decks, "
                + "press SYNC on the incoming deck, start it with ▶ and use the nudge buttons to align the beats. "
                + "Then move the crossfader or press Auto. CUE: while stopped, sets the cue point; while playing, "
                + "returns to it. Long-press CUE to play from the cue point.", 11, Ui.MUTED));
        applyMix();
        return page;
    }

    private void applyMix() {
        if (xfader == null || decks[0] == null || decks[1] == null) return;
        float x = xfader.getProgress() / 100f;
        float a, b;
        if (sharpCurve) {
            a = x <= 0.85f ? 1f : (1f - x) / 0.15f;
            b = x >= 0.15f ? 1f : x / 0.15f;
        } else {
            a = (float) Math.cos(x * Math.PI / 2);
            b = (float) Math.sin(x * Math.PI / 2);
        }
        decks[0].p.setVolume(Math.max(0f, a) * decks[0].vol);
        decks[1].p.setVolume(Math.max(0f, b) * decks[1].vol);
    }

    private void autoFade(float target) {
        if (fadeRun != null) h.removeCallbacks(fadeRun);
        Deck incoming = decks[target < 0.5f ? 0 : 1];
        if (incoming.p.getMediaItemCount() > 0 && !incoming.p.isPlaying()) incoming.togglePlay();
        final float start = xfader.getProgress() / 100f;
        final long t0 = SystemClock.uptimeMillis();
        final long dur = fadeSec * 1000L;
        fadeRun = new Runnable() {
            @Override
            public void run() {
                float k = Math.min(1f, (SystemClock.uptimeMillis() - t0) / (float) dur);
                xfader.setProgress(Math.round((start + (target - start) * k) * 100));
                applyMix();
                if (k < 1f) h.postDelayed(this, 40);
            }
        };
        h.post(fadeRun);
    }

    final class Deck {
        final int idx;
        final ExoPlayer p;
        final int color;
        final int session;
        TextView title, timeTv, tempoTv, bpmTv;
        SeekBar posBar, tempoBar;
        Button playB, keyB;
        float tempoPct = 0f, nudge = 0f, vol = 1f, baseBpm = 0f;
        boolean keyLock = true, seeking;
        long cue = 0;
        final ArrayList<Long> taps = new ArrayList<>();
        int low = 26, mid = 26, high = 26;   // 0 = kill, 26 = 0 dB, 32 = +6 dB

        Deck(int idx) {
            this.idx = idx;
            p = PlaybackHub.deck(MainActivity.this, idx);
            session = p.getAudioSessionId();
            color = idx == 0 ? Ui.DECK_A : Ui.DECK_B;
            p.addListener(new Player.Listener() {
                @Override
                public void onIsPlayingChanged(boolean isPlaying) {
                    updateButtons();
                }

                @Override
                public void onPlayerError(PlaybackException error) {
                    toast("Deck " + name() + ": cannot play (" + error.getErrorCodeName().replace("ERROR_CODE_", "").toLowerCase(Locale.US) + ")");
                }
            });
        }

        String name() {
            return idx == 0 ? "A" : "B";
        }

        View build() {
            LinearLayout c = Ui.card(MainActivity.this);
            LinearLayout top = Ui.row(MainActivity.this);
            TextView badge = Ui.text(MainActivity.this, "DECK " + name() + "  ", 16, color);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            top.addView(badge);
            title = Ui.text(MainActivity.this, "empty – tap Load", 14, Ui.TEXT);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
            c.addView(top);

            posBar = new SeekBar(MainActivity.this);
            posBar.setMax(1000);
            posBar.setProgressTintList(android.content.res.ColorStateList.valueOf(color));
            posBar.setThumbTintList(android.content.res.ColorStateList.valueOf(color));
            posBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar s, int v, boolean fromUser) {}

                @Override
                public void onStartTrackingTouch(SeekBar s) {
                    seeking = true;
                }

                @Override
                public void onStopTrackingTouch(SeekBar s) {
                    seeking = false;
                    long d = p.getDuration();
                    if (d > 0) p.seekTo(d * s.getProgress() / 1000);
                }
            });
            c.addView(posBar, Ui.matchWrap());
            timeTv = Ui.text(MainActivity.this, "0:00", 12, Ui.MUTED);
            c.addView(timeTv);

            LinearLayout r1 = Ui.row(MainActivity.this);
            Ui.addW(r1, Ui.btn(MainActivity.this, "Load ▾", v -> loadMenu()));
            playB = Ui.addW(r1, Ui.btn(MainActivity.this, "▶ Play", v -> togglePlay()));
            Button cueB = Ui.addW(r1, Ui.btn(MainActivity.this, "CUE", v -> cue()));
            cueB.setOnLongClickListener(v -> {
                p.seekTo(cue);
                if (player.isPlaying()) player.pause();
                p.play();
                return true;
            });
            c.addView(r1);

            tempoTv = Ui.text(MainActivity.this, "", 13, Ui.TEXT);
            tempoTv.setPadding(0, dp(6), 0, 0);
            c.addView(tempoTv);
            tempoBar = Ui.seek(MainActivity.this, 1000, 500, color, v -> {
                tempoPct = (v - 500) / 10f;
                if (Math.abs(tempoPct) < 0.3f) tempoPct = 0f;
                applyParams();
            });
            c.addView(tempoBar, Ui.matchWrap());
            LinearLayout r2 = Ui.row(MainActivity.this);
            Ui.addW(r2, nudgeButton("◂ Nudge", -0.04f));
            Ui.addW(r2, nudgeButton("Nudge ▸", 0.04f));
            keyB = Ui.addW(r2, Ui.btn(MainActivity.this, "Key lock", v -> {
                keyLock = !keyLock;
                applyParams();
            }));
            Ui.addW(r2, Ui.btn(MainActivity.this, "Tempo 0", v -> {
                tempoPct = 0;
                tempoBar.setProgress(500);
                applyParams();
            }));
            c.addView(r2);

            LinearLayout r3 = Ui.row(MainActivity.this);
            bpmTv = Ui.text(MainActivity.this, "", 13, Ui.TEXT);
            r3.addView(bpmTv, new LinearLayout.LayoutParams(0, -2, 1f));
            r3.addView(Ui.btn(MainActivity.this, "TAP", v -> tap()));
            View gap = new View(MainActivity.this);
            r3.addView(gap, new LinearLayout.LayoutParams(dp(6), 1));
            r3.addView(Ui.btn(MainActivity.this, "SYNC", v -> syncTo(decks[1 - idx])));
            c.addView(r3);

            c.addView(Ui.text(MainActivity.this, "Volume", 12, Ui.MUTED));
            c.addView(Ui.seek(MainActivity.this, 100, 100, color, v -> {
                vol = v / 100f;
                applyMix();
            }), Ui.matchWrap());
            c.addView(eqRow("Low", 0));
            c.addView(eqRow("Mid", 1));
            c.addView(eqRow("High", 2));
            applyParams();
            updateButtons();
            return c;
        }

        private View eqRow(String label, int which) {
            LinearLayout r = Ui.row(MainActivity.this);
            TextView t = Ui.text(MainActivity.this, label, 12, Ui.MUTED);
            r.addView(t, new LinearLayout.LayoutParams(dp(44), -2));
            TextView val = Ui.text(MainActivity.this, "0 dB", 12, Ui.MUTED);
            SeekBar s = Ui.seek(MainActivity.this, 32, 26, color, v -> {
                if (which == 0) low = v;
                else if (which == 1) mid = v;
                else high = v;
                val.setText(v == 0 ? "KILL" : String.format(Locale.US, "%+d dB", v - 26));
                applyEq();
            });
            r.addView(s, new LinearLayout.LayoutParams(0, -2, 1f));
            r.addView(val, new LinearLayout.LayoutParams(dp(52), -2));
            return r;
        }

        private Button nudgeButton(String label, float amount) {
            Button b = Ui.btn(MainActivity.this, label, null);
            b.setTextSize(12);
            b.setOnTouchListener((v, e) -> {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    nudge = amount;
                    Ui.highlight(MainActivity.this, b, true, color);
                    applyParams();
                    return true;
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    nudge = 0f;
                    Ui.highlight(MainActivity.this, b, false, color);
                    applyParams();
                    return true;
                }
                return false;
            });
            return b;
        }

        void loadMenu() {
            String[] opts = {"From music library", "Pick a file (phone, SD card, USB, Drive…)",
                    "Internet stream / radio URL", "Track from the main player"};
            new AlertDialog.Builder(MainActivity.this).setTitle("Load into deck " + name())
                    .setItems(opts, (d, w) -> {
                        if (w == 0) pickFromLibrary();
                        else if (w == 1) openFiles(REQ_OPEN_MAIN + 1 + idx);
                        else if (w == 2) urlDialog(idx);
                        else {
                            MediaItem it = player.getCurrentMediaItem();
                            if (it == null) {
                                toast("The main player is empty");
                                return;
                            }
                            loadItem(it, it.mediaMetadata.title != null ? it.mediaMetadata.title.toString() : "Track");
                        }
                    }).show();
        }

        void pickFromLibrary() {
            final List<Library.Track> src = new ArrayList<>(audio);
            if (src.isEmpty()) {
                toast("No music found in the library (allow access in the Library tab)");
                return;
            }
            String[] names = new String[src.size()];
            for (int i = 0; i < names.length; i++) {
                Library.Track t = src.get(i);
                names[i] = t.title + (t.artist.isEmpty() ? "" : " — " + t.artist);
            }
            new AlertDialog.Builder(MainActivity.this).setTitle("Deck " + name())
                    .setItems(names, (d, w) -> load(src.get(w))).show();
        }

        void load(Library.Track t) {
            loadItem(t.item(), t.title);
        }

        void loadItem(MediaItem item, String name) {
            p.setMediaItem(item);
            p.prepare();
            cue = 0;
            baseBpm = 0;
            taps.clear();
            title.setText(name);
            updateBpm();
            toast("Deck " + name() + ": " + name);
        }

        float speed() {
            return 1f + tempoPct / 100f;
        }

        void applyParams() {
            float sp = Math.max(0.25f, speed() * (1f + nudge));
            p.setPlaybackParameters(new PlaybackParameters(sp, keyLock ? 1f : sp));
            tempoTv.setText(String.format(Locale.US, "Tempo %+.1f %%  (×%.3f)%s", tempoPct, speed(),
                    keyLock ? "  · key lock" : "  · vinyl pitch"));
            Ui.highlight(MainActivity.this, keyB, keyLock, color);
            updateBpm();
        }

        void togglePlay() {
            if (p.getMediaItemCount() == 0) {
                toast("Load a track into deck " + name() + " first");
                return;
            }
            if (p.isPlaying()) {
                p.pause();
            } else {
                if (player.isPlaying()) player.pause();
                if (p.getPlaybackState() == Player.STATE_ENDED) p.seekTo(cue);
                if (p.getPlaybackState() == Player.STATE_IDLE) p.prepare();
                p.play();
            }
        }

        void cue() {
            if (p.isPlaying()) {
                p.pause();
                p.seekTo(cue);
            } else {
                cue = p.getCurrentPosition();
                toast("Deck " + name() + ": cue point at " + Ui.time(cue));
            }
        }

        void tap() {
            long now = SystemClock.uptimeMillis();
            if (!taps.isEmpty() && now - taps.get(taps.size() - 1) > 2000) taps.clear();
            taps.add(now);
            while (taps.size() > 8) taps.remove(0);
            if (taps.size() >= 3) {
                float avg = (taps.get(taps.size() - 1) - taps.get(0)) / (float) (taps.size() - 1);
                if (avg > 0) baseBpm = 60000f / avg / speed();
            }
            updateBpm();
        }

        void updateBpm() {
            if (bpmTv == null) return;
            if (baseBpm <= 0) bpmTv.setText(taps.isEmpty() ? "BPM: tap the beat" : "BPM: keep tapping… (" + taps.size() + ")");
            else bpmTv.setText(String.format(Locale.US, "BPM %.1f  (track %.1f)", baseBpm * speed(), baseBpm));
        }

        void syncTo(Deck o) {
            if (baseBpm <= 0 || o.baseBpm <= 0) {
                toast("Tap the beat on both decks first");
                return;
            }
            float target = o.baseBpm * o.speed();
            tempoPct = Math.max(-50f, Math.min(50f, (target / baseBpm - 1f) * 100f));
            tempoBar.setProgress(Math.round(tempoPct * 10) + 500);
            applyParams();
            toast(String.format(Locale.US, "Deck %s synced to %.1f BPM", name(), target));
        }

        void applyEq() {
            float l = low == 0 ? -40f : low - 26f;
            float m = mid == 0 ? -40f : mid - 26f;
            float hi = high == 0 ? -40f : high - 26f;
            float[] off = new float[FxSettings.BANDS];
            for (int i = 0; i < off.length; i++) off[i] = i < 6 ? l : i < 11 ? m : hi;
            eng.setOffset(session, off);
        }

        void tick() {
            if (timeTv == null) return;
            long d = p.getDuration(), pos = p.getCurrentPosition();
            if (!seeking) posBar.setProgress(d > 0 ? (int) (pos * 1000 / d) : 0);
            timeTv.setText(Ui.time(pos) + (d > 0 ? " / " + Ui.time(d) + "    remaining " + Ui.time(d - pos) : ""));
        }

        void updateButtons() {
            if (playB == null) return;
            boolean on = p.isPlaying();
            playB.setText(on ? "❚❚ Pause" : "▶ Play");
            Ui.highlight(MainActivity.this, playB, on, color);
        }
    }
}
