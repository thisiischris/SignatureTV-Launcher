package com.chris.shieldhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Thumbnail loader. v138: one download per image (was two), an on-disk cache of downloaded bytes, newest-first
 * scheduling on a dedicated pool so the tab on screen beats requests from tabs already left, one shared load per
 * image however many views want it, redirect-following with one retry, and bitmaps scaled to the size shown.
 * Detached views are ignored.
 */
class ImageLoader {
    static final int THREADS=4, CONNECT_MS=6000, READ_MS=10000, MAX_REDIRECTS=5, MAX_BYTES=12<<20;
    static final long DISK_BYTES=48L<<20, TRIM_EVERY=24;
    static final String UA="SignatureTV/1.0 (Android TV)";

    final Context ctx;
    final Handler h;
    final ExecutorService pool;
    final LruCache<String, Bitmap> cache;
    final File diskDir;
    /** Loads in flight, by cache key, and the views waiting on each. Main thread only. */
    final Map<String, List<Want>> inFlight = new HashMap<>();
    /** Queued jobs by key (main thread), so a card that wants an image already queued as a prefetch can move it to the front. */
    final Map<String, Job> queued = new HashMap<>();
    /** A queued load; prefetch jobs wait at the back of the queue until a visible card asks for the same image. */
    static final class Job implements Runnable { final Runnable body; volatile boolean prefetch, started; Job(Runnable b, boolean p){ body=b; prefetch=p; } public void run(){ started=true; body.run(); } }
    int writesSinceTrim;

    static final class Want {
        final ImageView iv; final String tag; final boolean fit;
        Want(ImageView iv, String tag, boolean fit){ this.iv=iv; this.tag=tag; this.fit=fit; }
        /** Still showing this image's card. No window check: at startup the first cards are built before the window is attached, and an
         *  image served fast from the disk cache arrived before attach, was dropped, and left those cards blank until a tab switch. */
        boolean live(){ return tag.equals(iv.getTag()); }
    }

    /** {@code dataPool} is unused since v138 (images run on their own pool); kept so callers need not change. */
    ImageLoader(Context ctx, ExecutorService dataPool, Handler h) {
        this.ctx = ctx.getApplicationContext();
        this.h = h;
        // v138 priority queue: loads for cards on screen go to the front (newest first, so the tab now showing wins); background
        // prefetches go to the back in order, so a big startup prefetch never makes the first visible cards wait behind it.
        LinkedBlockingDeque<Runnable> lifo = new LinkedBlockingDeque<Runnable>() {
            @Override public boolean offer(Runnable r) { return r instanceof Job && ((Job) r).prefetch ? offerLast(r) : offerFirst(r); }
        };
        ThreadPoolExecutor ex = new ThreadPoolExecutor(THREADS, THREADS, 30, TimeUnit.SECONDS, lifo);
        ex.allowCoreThreadTimeOut(true);
        this.pool = ex;
        int kb = (int) (Runtime.getRuntime().maxMemory() / 1024 / 6);
        cache = new LruCache<String, Bitmap>(Math.max(1024, kb)) {
            protected int sizeOf(String k, Bitmap b) { return Math.max(1, b.getByteCount() / 1024); }
        };
        diskDir = new File(this.ctx.getCacheDir(), "thumbs");
        diskDir.mkdirs();
    }

    void load(ImageView iv, String uri0, boolean fit, int tw, int th) {
        if (uri0 == null || iv == null) return;
        iv.setTag(uri0);
        String k = key(uri0, tw, th);
        Bitmap hit = cache.get(k);
        if (hit != null) { apply(iv, hit, fit); return; }
        enqueue(k, uri0, tw, th, new Want(iv, uri0, fit));
    }

    /** Fills the memory (and disk) cache ahead of time; safe from any thread. */
    void prefetch(String uri0, int tw, int th) {
        if (uri0 == null || uri0.isEmpty()) return;
        h.post(() -> { String k = key(uri0, tw, th); if (cache.get(k) == null) enqueue(k, uri0, tw, th, null); });
    }

    /** Main thread. Joins a load already running for this key, else starts one. want==null: prefetch. */
    void enqueue(String k, String uri0, int tw, int th, Want want) {
        List<Want> waiting = inFlight.get(k);
        if (waiting != null) {
            if (want == null) return;
            waiting.add(want);
            Job j = queued.get(k); // still waiting at the back as a prefetch: a card on screen needs it now
            if (j != null && j.prefetch && !j.started && ((ThreadPoolExecutor) pool).remove(j)) { j.prefetch = false; pool.execute(j); }
            return;
        }
        List<Want> ws = new CopyOnWriteArrayList<>();
        if (want != null) ws.add(want);
        final boolean prefetch = want == null;
        inFlight.put(k, ws);
        Job job = new Job(() -> {
            Bitmap bm = cache.get(k);
            // Skip work nobody is waiting for any more (the user already moved to another tab); a prefetch always runs.
            boolean skipped = bm == null && !prefetch && !anyLive(ws);
            if (bm == null && !skipped) {
                bm = decode(uri0, tw, th);
                if (bm != null) cache.put(k, bm);
            }
            final Bitmap result = bm;
            h.post(() -> {
                inFlight.remove(k); queued.remove(k);
                if (result == null) {
                    // A view may have joined after the skip check (switched away and straight back): load for it now.
                    if (skipped) for (Want w : ws) if (w.live()) enqueue(k, uri0, tw, th, w); // the first starts a load, the rest join it
                    return;
                }
                for (Want w : ws) if (w.live()) apply(w.iv, result, w.fit);
            });
        }, prefetch);
        queued.put(k, job);
        pool.execute(job);
    }

    static boolean anyLive(List<Want> ws) {
        for (Want w : ws) {
            Object tag = w.iv.getTag(); // read off the main thread: a stale answer only costs or saves one load
            if (w.tag.equals(tag)) return true;
        }
        return false;
    }

    void loadFirstAvailable(ImageView iv, String[] uris, boolean fit, int tw, int th) {
        if (iv == null || uris == null || uris.length == 0) return;
        StringBuilder tag = new StringBuilder("fallback:");
        for (String uri : uris) if (uri != null && !uri.isEmpty()) tag.append(uri).append('|');
        final String t = tag.toString();
        iv.setTag(t);
        pool.execute(() -> {
            Bitmap bm = null;
            for (String uri : uris) {
                if (uri == null || uri.isEmpty()) continue;
                String k = key(uri, tw, th);
                bm = cache.get(k);
                if (bm == null) {
                    bm = decode(uri, tw, th);
                    if (bm != null) cache.put(k, bm);
                }
                if (bm != null) break;
            }
            final Bitmap result = bm;
            h.post(() -> {
                if (result == null || !t.equals(iv.getTag())) return;
                apply(iv, result, fit);
            });
        });
    }

    static void apply(ImageView iv, Bitmap bm, boolean fit) {
        if (iv.getScaleType() != ImageView.ScaleType.FIT_END)
            iv.setScaleType(fit ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        iv.setImageBitmap(bm);
    }

    static String key(String u, int w, int h) { return u + "|" + w + "x" + h; }

    /** Fetches once (disk cache first for http), decodes sampled, then scales down to just cover tw x th. */
    Bitmap decode(String uri0, int tw, int th) {
        boolean crop = uri0.endsWith("#cwcrop");
        String uri = crop ? uri0.substring(0, uri0.length() - 7) : uri0;
        try {
            byte[] data = bytes(uri);
            if (data == null || data.length == 0) return null;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) { forget(uri); return null; } // not an image: drop it from disk
            int ss = 1;
            if (tw > 0 && th > 0)
                while (bounds.outWidth / ss / 2 >= tw && bounds.outHeight / ss / 2 >= th) ss *= 2;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = ss;
            Bitmap b0 = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (b0 == null) { forget(uri); return null; }
            if (crop) {
                int nh = Math.max(1, Math.round(b0.getHeight() * 0.80f));
                Bitmap cut = Bitmap.createBitmap(b0, 0, 0, b0.getWidth(), nh);
                if (cut != b0) b0.recycle();
                b0 = cut;
            }
            return fitTo(b0, tw, th);
        } catch (Exception | OutOfMemoryError e) {
            android.util.Log.w("ShieldHome", "img " + uri + " " + e);
            return null;
        }
    }

    /** Scales down so the bitmap just covers tw x th (centre-crop size), keeping memory per thumbnail small. */
    static Bitmap fitTo(Bitmap b, int tw, int th) {
        if (tw <= 0 || th <= 0) return b;
        float s = Math.max(tw / (float) b.getWidth(), th / (float) b.getHeight());
        if (s >= 0.9f) return b; // close enough: not worth a resample
        int w = Math.max(1, Math.round(b.getWidth() * s)), ht = Math.max(1, Math.round(b.getHeight() * s));
        Bitmap out = Bitmap.createScaledBitmap(b, w, ht, true);
        if (out != b) b.recycle();
        return out;
    }

    byte[] bytes(String uri) throws Exception {
        if (!uri.startsWith("http")) {
            try (InputStream in = ctx.getContentResolver().openInputStream(Uri.parse(uri))) { return in == null ? null : readAll(in); }
        }
        File f = diskFile(uri);
        if (f != null && f.length() > 0) {
            try (InputStream in = new java.io.FileInputStream(f)) { byte[] b = readAll(in); f.setLastModified(System.currentTimeMillis()); return b; }
            catch (IOException e) { f.delete(); }
        }
        byte[] data;
        try { data = download(uri); }
        catch (IOException first) { data = download(uri); } // one retry: a TV on Wi-Fi drops the odd connection
        if (data != null && f != null) store(f, data);
        return data;
    }

    /** GET with manual redirects (HttpURLConnection will not follow http to https on its own). */
    static byte[] download(String uri) throws IOException {
        String at = uri;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(at).openConnection();
            try {
                c.setConnectTimeout(CONNECT_MS);
                c.setReadTimeout(READ_MS);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent", UA);
                c.setRequestProperty("Accept", "image/webp,image/*;q=0.9,*/*;q=0.5");
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = c.getHeaderField("Location");
                    if (loc == null) return null;
                    at = new URL(new URL(at), loc).toString();
                    continue;
                }
                if (code != HttpURLConnection.HTTP_OK) { android.util.Log.w("ShieldHome", "img http " + code + " " + uri); return null; }
                try (InputStream in = c.getInputStream()) { return readAll(in); }
            } finally { c.disconnect(); }
        }
        return null;
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        byte[] buf = new byte[16 * 1024];
        int n, total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_BYTES) throw new IOException("image over " + MAX_BYTES + " bytes");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    File diskFile(String uri) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(uri.getBytes("UTF-8"));
            StringBuilder s = new StringBuilder(40);
            for (byte b : d) s.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            return new File(diskDir, s.toString());
        } catch (Exception e) { return null; }
    }

    void forget(String uri) { if (uri.startsWith("http")) { File f = diskFile(uri); if (f != null) f.delete(); } }

    /** Write to a temp file, then rename, so a half-written file is never read back. */
    void store(File f, byte[] data) {
        File tmp = new File(diskDir, f.getName() + "." + Thread.currentThread().getId() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(data); }
        catch (IOException e) { tmp.delete(); return; }
        if (!tmp.renameTo(f)) { tmp.delete(); return; }
        boolean trim;
        synchronized (this) { trim = ++writesSinceTrim >= TRIM_EVERY; if (trim) writesSinceTrim = 0; }
        if (trim) trimDisk();
    }

    /** Oldest-used first until the folder is under DISK_BYTES. */
    synchronized void trimDisk() {
        File[] files = diskDir.listFiles();
        if (files == null) return;
        long total = 0;
        for (File f : files) total += f.length();
        if (total <= DISK_BYTES) return;
        List<File> sorted = new ArrayList<>(java.util.Arrays.asList(files));
        java.util.Collections.sort(sorted, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
        for (File f : sorted) { if (total <= DISK_BYTES) break; total -= f.length(); f.delete(); }
    }
}
