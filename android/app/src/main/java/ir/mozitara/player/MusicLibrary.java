package ir.mozitara.player;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.content.ContentUris;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.LruCache;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Offline music library — everything comes from MediaStore, nothing leaves the device.
 */
public final class MusicLibrary {

    public static final class Song {
        public long id, albumId, artistId;
        public String title, artist, album, folder, path;
        public int duration;

        public String sub() {
            return artist + " • " + album;
        }
    }

    public static final class Group {
        public long id;              // albumId / artistId / genreId or 0
        public String key;           // folder path for folders
        public String title;
        public String sub;
        public int count;
        public String icon;          // ic_album / ic_artist / ic_genre / ic_folder / ic_queue
    }

    private static final List<Song> SONGS = new ArrayList<>();
    private static final List<Group> ALBUMS = new ArrayList<>();
    private static final List<Group> ARTISTS = new ArrayList<>();
    private static final List<Group> FOLDERS = new ArrayList<>();
    private static final List<Group> GENRES = new ArrayList<>();
    private static final LruCache<String, Bitmap> ART = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap v) { return v.getByteCount(); }
    };

    private MusicLibrary() {}

    public static boolean ready() { return !SONGS.isEmpty(); }
    public static List<Song> songs() { return SONGS; }

    public static void scan(Context c) {
        SONGS.clear();
        ContentResolver r = c.getContentResolver();
        String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ARTIST_ID,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA};
        try (android.database.Cursor cu = r.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                MediaStore.Audio.Media.IS_MUSIC + " != 0 AND " + MediaStore.Audio.Media.DURATION + " >= 30000",
                null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC")) {
            if (cu == null) return;
            java.util.Set<String> excluded = Prefs.excluded(c);
            while (cu.moveToNext()) {
                Song s = new Song();
                s.id = cu.getLong(0);
                s.title = nz(cu.getString(1), "Unknown title");
                s.artist = nz(cu.getString(2), "Unknown artist");
                s.artistId = cu.getLong(3);
                s.album = nz(cu.getString(4), "Unknown album");
                s.albumId = cu.getLong(5);
                s.duration = (int) cu.getLong(6);
                String data = nz(cu.getString(7), "");
                s.path = data;
                int slash = data.lastIndexOf('/');
                s.folder = slash > 0 ? data.substring(0, slash) : "/";
                if (excluded.contains(s.folder)) continue;
                SONGS.add(s);
            }
        } catch (Exception ignored) {
        }
        rebuildGroups();
    }

    private static String nz(String v, String fb) { return v == null || v.trim().isEmpty() ? fb : v.trim(); }

    private static void rebuildGroups() {
        ALBUMS.clear(); ARTISTS.clear(); FOLDERS.clear();
        Map<Long, Group> al = new LinkedHashMap<>();
        Map<Long, Group> ar = new LinkedHashMap<>();
        Map<String, Group> fo = new LinkedHashMap<>();
        for (Song s : SONGS) {
            Group a = al.get(s.albumId);
            if (a == null) { a = new Group(); a.id = s.albumId; a.title = s.album; a.sub = s.artist; a.icon = "ic_album"; al.put(s.albumId, a); }
            a.count++;
            Group t = ar.get(s.artistId);
            if (t == null) { t = new Group(); t.id = s.artistId; t.title = s.artist; t.icon = "ic_artist"; ar.put(s.artistId, t); }
            t.count++;
            String key = s.folder;
            Group f = fo.get(key);
            if (f == null) { f = new Group(); f.key = key; f.title = lastSeg(key); f.icon = "ic_folder"; fo.put(key, f); }
            f.count++;
        }
        ALBUMS.addAll(al.values());
        ARTISTS.addAll(ar.values());
        FOLDERS.addAll(fo.values());
        Collections.sort(ALBUMS, byTitle());
        Collections.sort(ARTISTS, byTitle());
        Collections.sort(FOLDERS, byTitle());
    }

    private static String lastSeg(String path) {
        int i = path.lastIndexOf('/');
        return i >= 0 && i < path.length() - 1 ? path.substring(i + 1) : path;
    }

    private static Comparator<Group> byTitle() {
        return (x, y) -> x.title.toLowerCase().compareTo(y.title.toLowerCase());
    }


    /** Refresh tags from the selected audio file itself; MediaStore can contain stale or blank tags. */
    public static void refreshTags(Context c, Song song) {
        if (song == null || song.id <= 0) return;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id);
            mmr.setDataSource(c, uri);
            String title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            String album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            if (title != null && !title.trim().isEmpty()) song.title = title.trim();
            if (artist != null && !artist.trim().isEmpty()) song.artist = artist.trim();
            if (album != null && !album.trim().isEmpty()) song.album = album.trim();
        } catch (Exception ignored) {
        } finally {
            try { mmr.release(); } catch (Exception ignored) {}
        }
    }

    /** Resolve the artwork belonging to this exact audio file first. Album art is only a fallback. */
    public static Bitmap artForSong(Context c, Song song, int size) {
        if (song == null || song.id <= 0) return null;
        int target = Math.max(48, size);
        String key = "song:" + song.id + "@" + target;
        Bitmap hit = ART.get(key);
        if (hit != null && !hit.isRecycled()) return hit;

        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id);
            mmr.setDataSource(c, uri);
            byte[] data = mmr.getEmbeddedPicture();
            if (data != null && data.length > 0) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
                BitmapFactory.Options opts = new BitmapFactory.Options();
                int largest = Math.max(bounds.outWidth, bounds.outHeight);
                opts.inSampleSize = Math.max(1, largest / target);
                Bitmap raw = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                if (raw != null) {
                    Bitmap rounded = Util.rounded(raw, Math.max(6f, target / 14f));
                    if (rounded != raw) raw.recycle();
                    ART.put(key, rounded);
                    return rounded;
                }
            }
        } catch (Exception ignored) {
        } finally {
            try { mmr.release(); } catch (Exception ignored) {}
        }

        Bitmap fallback = art(c, song.albumId, target);
        if (fallback != null) ART.put(key, fallback);
        return fallback;
    }

    /** Genres require a resolver; called lazily from activities. */
    public static List<Group> genres(Context c) {
        List<Group> out = new ArrayList<>();
        try (android.database.Cursor cu = c.getContentResolver().query(
                MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME},
                null, null, MediaStore.Audio.Genres.NAME + " COLLATE NOCASE ASC")) {
            if (cu == null) return out;
            while (cu.moveToNext()) {
                long gid = cu.getLong(0);
                List<Song> ms = songsOfGenre(c, gid);
                if (!ms.isEmpty()) {
                    Group g = new Group();
                    g.id = gid;
                    g.title = nz(cu.getString(1), "Unknown genre");
                    g.sub = ms.size() + " songs";
                    g.count = ms.size();
                    g.icon = "ic_genre";
                    out.add(g);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static List<Song> songsOfGenre(Context c, long genreId) {
        List<Song> out = new ArrayList<>();
        try (android.database.Cursor cu = c.getContentResolver().query(
                MediaStore.Audio.Genres.Members.getContentUri("external", genreId),
                new String[]{MediaStore.Audio.Media._ID}, null, null, null)) {
            if (cu == null) return out;
            List<Long> ids = new ArrayList<>();
            while (cu.moveToNext()) ids.add(cu.getLong(0));
            out = byIds(ids);
        } catch (Exception ignored) {
        }
        return out;
    }

    public static List<Song> byIds(List<Long> ids) {
        List<Song> out = new ArrayList<>();
        for (Long id : ids) {
            for (Song s : SONGS) if (s.id == id) { out.add(s); break; }
        }
        return out;
    }

    public static Song byId(long id) {
        for (Song s : SONGS) if (s.id == id) return s;
        return null;
    }

    public static List<Song> songsOfAlbum(long albumId) {
        List<Song> out = new ArrayList<>();
        for (Song s : SONGS) if (s.albumId == albumId) out.add(s);
        return out;
    }

    public static List<Song> songsOfArtist(long artistId) {
        List<Song> out = new ArrayList<>();
        for (Song s : SONGS) if (s.artistId == artistId) out.add(s);
        return out;
    }

    public static List<Song> songsOfFolder(String key) {
        List<Song> out = new ArrayList<>();
        for (Song s : SONGS) if (key.equals(s.folder)) out.add(s);
        return out;
    }

    public static List<Song> search(String q) {
        String k = q.toLowerCase().trim();
        List<Song> out = new ArrayList<>();
        for (Song s : SONGS) {
            if (s.title.toLowerCase().contains(k) || s.artist.toLowerCase().contains(k)
                    || s.album.toLowerCase().contains(k)) out.add(s);
        }
        return out;
    }

    /** Album art from MediaStore (rounded, in-memory cached); null → caller uses default art. */
    public static Bitmap art(Context c, long albumId, int size) {
        if (albumId <= 0) return null;
        String key = albumId + "@" + size;
        Bitmap hit = ART.get(key);
        if (hit != null) return hit;
        // The "albums/{id}/art" URI is the documented one; "albumart/{id}" kept as legacy fallback.
        Uri[] candidates = {
                Uri.parse("content://media/external/audio/albums/" + albumId + "/art"),
                Uri.parse("content://media/external/audio/albumart/" + albumId)
        };
        for (Uri uri : candidates) {
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                InputStream in = c.getContentResolver().openInputStream(uri);
                if (in == null) continue;
                BitmapFactory.decodeStream(in, null, o);
                in.close();
                if (o.outWidth <= 0 || o.outHeight <= 0) continue;
                BitmapFactory.Options p = new BitmapFactory.Options();
                p.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / size);
                in = c.getContentResolver().openInputStream(uri);
                Bitmap bm = BitmapFactory.decodeStream(in, null, p);
                if (in != null) in.close();
                if (bm != null) {
                    Bitmap rounded = Util.rounded(bm, Math.max(4f, size / 5f));
                    if (rounded != bm) bm.recycle();
                    ART.put(key, rounded);
                    return rounded;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }
}
