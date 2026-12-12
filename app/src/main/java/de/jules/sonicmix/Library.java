package de.jules.sonicmix;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

import java.util.ArrayList;
import java.util.List;

/** Reads music and videos from the phone's media library. */
final class Library {
    static final class Track {
        final Uri uri;
        final String title, artist;
        final long duration;
        final boolean video;

        Track(Uri uri, String title, String artist, long duration, boolean video) {
            this.uri = uri;
            this.title = title == null || title.isEmpty() ? "(untitled)" : title;
            this.artist = artist == null || artist.equals("<unknown>") ? "" : artist;
            this.duration = duration;
            this.video = video;
        }

        MediaItem item() {
            return MediaItem.fromUri(uri).buildUpon()
                    .setMediaMetadata(new MediaMetadata.Builder().setTitle(title).setArtist(artist).build())
                    .build();
        }
    }

    private Library() {}

    static List<Track> load(Context c, boolean video) {
        List<Track> out = new ArrayList<>();
        Uri coll = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {"_id", "title", "artist", "duration"};
        try (Cursor cur = c.getContentResolver().query(coll, proj, null, null, "title COLLATE NOCASE ASC")) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                long id = cur.getLong(0);
                long dur = cur.isNull(3) ? 0 : cur.getLong(3);
                if (!video && dur > 0 && dur < 3000) continue;   // skip tiny UI sounds
                out.add(new Track(ContentUris.withAppendedId(coll, id), cur.getString(1), cur.getString(2), dur, video));
            }
        } catch (Throwable ignored) {
            // permission missing or provider error: return what we have
        }
        return out;
    }

    /** Track for a file chosen with the system file picker or shared from another app. */
    static Track fromUri(Context c, Uri uri) {
        String name = null;
        ContentResolver cr = c.getContentResolver();
        if ("content".equals(uri.getScheme())) {
            try (Cursor cur = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cur != null && cur.moveToFirst()) name = cur.getString(0);
            } catch (Throwable ignored) {
            }
        }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) name = uri.toString();
        String type = null;
        try {
            type = cr.getType(uri);
        } catch (Throwable ignored) {
        }
        boolean video = type != null && type.startsWith("video");
        String lower = name.toLowerCase();
        if (lower.endsWith(".mp4") || lower.endsWith(".avi") || lower.endsWith(".mkv") || lower.endsWith(".webm")
                || lower.endsWith(".3gp") || lower.endsWith(".mov")) video = true;
        return new Track(uri, name, "", 0, video);
    }

    static Track fromUrl(String url) {
        Uri u = Uri.parse(url.trim());
        String name = u.getLastPathSegment();
        if (name == null || name.isEmpty()) name = u.getHost();
        return new Track(u, name, "Stream: " + u.getHost(), 0, false);
    }
}
