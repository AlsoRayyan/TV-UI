package com.tvui.home;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.ThumbnailUtils;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Photos, videos and music from USB drives, picked with the remote.
 * EXTRA_KIND "usb" browses the drives folder by folder; "videos", "photos" and
 * "music" list every file of that kind on all drives. OK opens a file here:
 * photos full screen (left and right step through them), videos and songs in a
 * player (OK pauses, left and right skip 10 seconds).
 */
public class MediaActivity extends Activity {

    static final String EXTRA_KIND = "kind";
    /** For tests: browse this folder as if it were a drive. */
    static final String EXTRA_ROOT = "root";

    private static final String[] PHOTO = {"jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif"};
    private static final String[] VIDEO = {"mp4", "mkv", "avi", "mov", "m4v", "webm", "ts", "3gp", "wmv", "flv", "mpg", "mpeg"};
    private static final String[] MUSIC = {"mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma"};

    private String kind;
    private final List<File> roots = new ArrayList<>();
    private File dir;              // null: the list of drives (or the flat list)
    private final List<File> items = new ArrayList<>();
    private GridView grid;
    private TextView title, empty;
    private FrameLayout viewer;
    private ImageView photo;
    private VideoView video;
    private TextView caption;
    private int shown = -1;
    private final ExecutorService bg = Executors.newFixedThreadPool(2);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private int loadToken;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        kind = getIntent().getStringExtra(EXTRA_KIND);
        if (kind == null) kind = "usb";
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(14, 14, 18));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(56), dp(36), dp(56), dp(24));
        title = text(30, Color.WHITE, true);
        col.addView(title);
        TextView hint = text(16, Color.rgb(156, 156, 168), false);
        hint.setText("OK opens  ·  Back goes back");
        hint.setPadding(0, dp(4), 0, dp(20));
        col.addView(hint);
        grid = new GridView(this);
        grid.setNumColumns(5);
        grid.setHorizontalSpacing(dp(18));
        grid.setVerticalSpacing(dp(18));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        grid.setDrawSelectorOnTop(false);
        grid.setClipToPadding(false);
        grid.setPadding(dp(6), dp(6), dp(6), dp(6));
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> open(pos));
        col.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        empty = text(22, Color.rgb(201, 201, 210), false);
        empty.setGravity(Gravity.CENTER);
        empty.setVisibility(View.GONE);
        root.addView(empty, new FrameLayout.LayoutParams(-1, -1));

        viewer = new FrameLayout(this);
        viewer.setBackgroundColor(Color.BLACK);
        viewer.setVisibility(View.GONE);
        photo = new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        viewer.addView(photo, new FrameLayout.LayoutParams(-1, -1));
        video = new VideoView(this);
        FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(-1, -1);
        vlp.gravity = Gravity.CENTER;
        viewer.addView(video, vlp);
        caption = text(20, Color.WHITE, true);
        caption.setShadowLayer(8, 0, 2, Color.BLACK);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-2, -2);
        clp.gravity = Gravity.TOP | Gravity.START;
        clp.setMargins(dp(40), dp(30), dp(40), 0);
        viewer.addView(caption, clp);
        root.addView(viewer, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        MediaController mc = new MediaController(this);
        mc.setAnchorView(video);
        video.setMediaController(mc);
        video.setOnCompletionListener(mp -> step(1, true));
        video.setOnErrorListener((mp, what, extra) -> { caption.setText(caption.getText() + "  ·  can't play this file"); return true; });

        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
            title.setText(heading());
        } else start();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) start();
        else showEmpty("TV Home needs permission to read the USB drive.\nPress OK on Allow next time, or allow Storage for TV Home in the TV's app settings.");
    }

    private void start() {
        roots.clear();
        String test = getIntent().getStringExtra(EXTRA_ROOT);
        if (test != null) roots.add(new File(test));
        else roots.addAll(drives(this));
        if (roots.isEmpty()) { showEmpty("No USB drive found.\nPlug one into the TV and open this again."); return; }
        if (kind.equals("usb")) {
            if (roots.size() == 1) browse(roots.get(0)); else browse(null);
        } else collect();
    }

    private String heading() {
        switch (kind) {
            case "videos": return "Videos";
            case "photos": return "Photos";
            case "music": return "Music";
            default: return "USB drive";
        }
    }

    // ------------------------------------------------------------------ drives

    /** Mounted removable drives (USB sticks, SD cards). */
    static List<File> drives(Context c) {
        List<File> out = new ArrayList<>();
        StorageManager sm = (StorageManager) c.getSystemService(Context.STORAGE_SERVICE);
        if (sm != null && Build.VERSION.SDK_INT >= 24) {
            for (StorageVolume v : sm.getStorageVolumes()) {
                if (!v.isRemovable() || !Environment.MEDIA_MOUNTED.equals(v.getState())) continue;
                File f = volumeDir(v);
                if (f != null && f.canRead()) out.add(f);
            }
        }
        if (out.isEmpty()) {
            // Some TVs don't report USB drives as storage volumes; look in /storage.
            File[] all = new File("/storage").listFiles();
            if (all != null) for (File f : all) {
                String n = f.getName();
                if (n.equals("emulated") || n.equals("self") || n.equals("sdcard0") || !f.canRead()) continue;
                out.add(f);
            }
        }
        return out;
    }

    static String driveName(Context c, File f) {
        StorageManager sm = (StorageManager) c.getSystemService(Context.STORAGE_SERVICE);
        if (sm != null && Build.VERSION.SDK_INT >= 24) {
            StorageVolume v = sm.getStorageVolume(f);
            if (v != null) { String d = v.getDescription(c); if (!TextUtils.isEmpty(d)) return d; }
        }
        return f.getName();
    }

    private static File volumeDir(StorageVolume v) {
        if (Build.VERSION.SDK_INT >= 30) return v.getDirectory();
        try {
            Object p = StorageVolume.class.getMethod("getPath").invoke(v);
            return p == null ? null : new File(p.toString());
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ lists

    private void browse(File d) {
        dir = d;
        items.clear();
        if (d == null) {
            items.addAll(roots);
            title.setText("USB drives");
        } else {
            File[] fs = d.listFiles();
            if (fs != null) for (File f : fs) {
                if (f.getName().startsWith(".")) continue;
                if (f.isDirectory() || type(f) != null) items.add(f);
            }
            Collections.sort(items, (a, b) -> a.isDirectory() != b.isDirectory() ? (a.isDirectory() ? -1 : 1)
                    : a.getName().compareToIgnoreCase(b.getName()));
            title.setText(roots.contains(d) ? driveName(this, d) : d.getName());
        }
        refresh(items.isEmpty() ? "Nothing to show here: no photos, videos or music in this folder." : null);
    }

    private void collect() {
        title.setText(heading() + "  ·  looking…");
        final int token = ++loadToken;
        bg.execute(() -> {
            final List<File> found = new ArrayList<>();
            for (File r : roots) walk(r, 0, found);
            Collections.sort(found, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            ui.post(() -> {
                if (token != loadToken) return;
                items.clear();
                items.addAll(found);
                title.setText(heading() + "  ·  " + found.size() + (found.size() == 1 ? " file" : " files"));
                refresh(found.isEmpty() ? "No " + heading().toLowerCase(Locale.US) + " on the USB drive." : null);
            });
        });
    }

    private void walk(File d, int depth, List<File> out) {
        if (depth > 6 || out.size() >= 3000) return;
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) walk(f, depth + 1, out);
            else if (want(f)) out.add(f);
        }
    }

    private boolean want(File f) {
        String t = type(f);
        if (t == null) return false;
        return kind.equals("usb") || kind.equals(t.equals("photo") ? "photos" : t.equals("video") ? "videos" : "music");
    }

    static String type(File f) {
        if (f.isDirectory()) return null;
        String n = f.getName().toLowerCase(Locale.US);
        int dot = n.lastIndexOf('.');
        if (dot < 0) return null;
        String ext = n.substring(dot + 1);
        if (Arrays.asList(PHOTO).contains(ext)) return "photo";
        if (Arrays.asList(VIDEO).contains(ext)) return "video";
        if (Arrays.asList(MUSIC).contains(ext)) return "music";
        return null;
    }

    private void refresh(String emptyText) {
        adapter.notifyDataSetChanged();
        if (emptyText != null) showEmpty(emptyText);
        else {
            empty.setVisibility(View.GONE);
            grid.setVisibility(View.VISIBLE);
            grid.setSelection(0);
            grid.requestFocus();
        }
    }

    private void showEmpty(String t) {
        if (title.getText().length() == 0) title.setText(heading());
        empty.setText(t);
        empty.setVisibility(View.VISIBLE);
        grid.setVisibility(View.INVISIBLE);
    }

    // ------------------------------------------------------------------ open

    private void open(int pos) {
        if (pos < 0 || pos >= items.size()) return;
        File f = items.get(pos);
        if (f.isDirectory()) { browse(f); return; }
        show(pos);
    }

    private void show(int pos) {
        File f = items.get(pos);
        String t = type(f);
        if (t == null) return;
        shown = pos;
        viewer.setVisibility(View.VISIBLE);
        caption.setText(f.getName());
        if (t.equals("photo")) {
            video.stopPlayback();
            video.setVisibility(View.GONE);
            photo.setVisibility(View.VISIBLE);
            photo.setImageBitmap(null);
            final int token = ++loadToken;
            bg.execute(() -> {
                final Bitmap b = decode(f, 1920, 1080);
                ui.post(() -> { if (token == loadToken) photo.setImageBitmap(b); });
            });
        } else {
            photo.setVisibility(View.GONE);
            video.setVisibility(View.VISIBLE);
            if (t.equals("music")) caption.setText("♪  " + f.getName());
            video.setVideoPath(f.getAbsolutePath());
            video.start();
        }
        viewer.requestFocus();
    }

    private void closeViewer() {
        video.stopPlayback();
        viewer.setVisibility(View.GONE);
        photo.setImageBitmap(null);
        if (shown >= 0) grid.setSelection(shown);
        shown = -1;
        grid.requestFocus();
    }

    /** Next or previous file of the same kind; at the end, back to the list. */
    private void step(int d, boolean fromEnd) {
        if (shown < 0) return;
        String t = type(items.get(shown));
        for (int i = shown + d; i >= 0 && i < items.size(); i += d) {
            if (t != null && t.equals(type(items.get(i)))) { show(i); return; }
        }
        if (fromEnd) closeViewer();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (viewer.getVisibility() == View.VISIBLE) {
            boolean isPhoto = photo.getVisibility() == View.VISIBLE;
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) { if (!down) closeViewer(); return true; }
            if (!down) return true;
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_MEDIA_NEXT) {
                if (isPhoto || k == KeyEvent.KEYCODE_MEDIA_NEXT) step(1, false); else seek(10_000);
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                if (isPhoto || k == KeyEvent.KEYCODE_MEDIA_PREVIOUS) step(-1, false); else seek(-10_000);
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN && !isPhoto) step(1, false);
            if (k == KeyEvent.KEYCODE_DPAD_UP && !isPhoto) step(-1, false);
            if (!isPhoto && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                    || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PAUSE)) {
                if (video.isPlaying()) video.pause(); else video.start();
                return true;
            }
            if (isPhoto && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) { step(1, false); return true; }
            return true;
        }
        if ((k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) && kind.equals("usb") && dir != null
                && !(roots.contains(dir) && roots.size() == 1)) {
            if (!down) {
                File up = roots.contains(dir) ? null : dir.getParentFile();
                File was = dir;
                browse(up);
                int i = items.indexOf(was);
                if (i >= 0) grid.setSelection(i);
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void seek(int ms) {
        int p = Math.max(0, video.getCurrentPosition() + ms);
        if (video.getDuration() > 0) p = Math.min(p, video.getDuration() - 1000);
        video.seekTo(p);
    }

    @Override
    protected void onPause() {
        if (video.isPlaying()) video.pause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        bg.shutdownNow();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ tiles

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View v, ViewGroup parent) {
            Tile t = v instanceof Tile ? (Tile) v : new Tile(MediaActivity.this);
            t.bind(items.get(i));
            return t;
        }
    };

    private final class Tile extends LinearLayout {
        final ImageView img;
        final TextView label, badge;
        String path;

        Tile(Context c) {
            super(c);
            setOrientation(VERTICAL);
            setPadding(dp(8), dp(8), dp(8), dp(10));
            StateListDrawable bg = new StateListDrawable();
            GradientDrawable on = new GradientDrawable();
            on.setCornerRadius(dp(22));
            on.setColor(Color.WHITE);
            GradientDrawable off = new GradientDrawable();
            off.setCornerRadius(dp(22));
            off.setColor(Color.argb(20, 255, 255, 255));
            bg.addState(new int[] {android.R.attr.state_selected}, on);
            bg.addState(new int[] {android.R.attr.state_focused}, on);
            bg.addState(new int[] {android.R.attr.state_pressed}, on);
            bg.addState(new int[] {}, off);
            setBackground(bg);
            FrameLayout box = new FrameLayout(c);
            GradientDrawable boxBg = new GradientDrawable();
            boxBg.setCornerRadius(dp(16));
            boxBg.setColor(Color.rgb(38, 38, 46));
            box.setBackground(boxBg);
            box.setClipToOutline(true);
            img = new ImageView(c);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            box.addView(img, new FrameLayout.LayoutParams(-1, -1));
            badge = text(34, Color.rgb(201, 201, 210), true);
            badge.setGravity(Gravity.CENTER);
            box.addView(badge, new FrameLayout.LayoutParams(-1, -1));
            addView(box, new LayoutParams(-1, dp(150)));
            label = new TextView(c);
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(17));
            label.setTextColor(Color.WHITE);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPadding(dp(6), dp(10), dp(6), 0);
            addView(label);
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            boolean hi = isSelected() || isPressed() || isFocused();
            if (label != null) label.setTextColor(hi ? Color.rgb(20, 20, 24) : Color.WHITE);
        }

        void bind(File f) {
            path = f.getAbsolutePath();
            boolean isRoot = roots.contains(f);
            label.setText(isRoot ? driveName(MediaActivity.this, f) : f.getName());
            img.setImageBitmap(null);
            String t = type(f);
            badge.setText(f.isDirectory() ? (isRoot ? "USB" : "\uD83D\uDCC1") : t == null ? "" : t.equals("music") ? "♪" : t.equals("video") ? "▶" : "");
            badge.setVisibility(View.VISIBLE);
            if (t == null || t.equals("music")) return;
            Bitmap cached = thumbs.get(path);
            if (cached != null) { img.setImageBitmap(cached); if (t.equals("photo")) badge.setVisibility(View.GONE); return; }
            final String p = path;
            final boolean isVideo = t.equals("video");
            bg.execute(() -> {
                Bitmap b = isVideo ? ThumbnailUtils.createVideoThumbnail(p, MediaStore.Images.Thumbnails.MINI_KIND) : decode(new File(p), 320, 200);
                if (b == null) return;
                thumbs.put(p, b);
                ui.post(() -> { if (p.equals(path)) { img.setImageBitmap(b); if (!isVideo) badge.setVisibility(View.GONE); } });
            });
        }
    }

    // ------------------------------------------------------------------ helpers

    static Bitmap decode(File f, int w, int h) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int s = 1;
            while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= h) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    private TextView text(int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(sp));
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(int v) {
        // The design is 1920 wide; scale to the screen so it looks the same on 720p and 4K panels.
        return Math.round(v * getResources().getDisplayMetrics().widthPixels / 1920f);
    }
}
