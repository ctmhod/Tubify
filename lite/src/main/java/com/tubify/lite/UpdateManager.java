package com.tubify.lite;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * Process-wide owner of the update flow: check, download and install. The
 * settings dialog only renders this state, so closing it never cancels or
 * duplicates a download, a second tap attaches to the running one, a finished
 * APK is reused instead of downloaded again, and coming back from the
 * unknown-apps permission screen launches the installer exactly once.
 */
public class UpdateManager {

    private static final String TAG = "TubifyUpdate";

    /** QA hook (intent extra tubify_slow_download): throttle the download so a
     *  cancel mid-download can be exercised even with a tiny APK. */
    public static volatile boolean slowDownloadForTesting = false;

    public enum State { IDLE, CHECKING, LATEST, AVAILABLE, DOWNLOADING, READY, NEED_PERMISSION, ERROR }

    public interface Listener {
        /** Called on the main thread whenever any field changes. */
        void onState();
    }

    private static UpdateManager sInstance;

    public static synchronized UpdateManager get(Context context) {
        if (sInstance == null) {
            sInstance = new UpdateManager(context.getApplicationContext());
        }
        return sInstance;
    }

    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();

    // Touched on the main thread only; the download thread posts its updates.
    private State state = State.IDLE;
    private String tag;
    private String assetName;
    private String assetUrl;
    private long sizeBytes;
    private int percent;
    private boolean errorWasDownload;
    private boolean installPending;
    private Thread downloadThread;
    private volatile boolean cancelRequested;

    private UpdateManager(Context app) {
        this.app = app;
    }

    public State getState() { return state; }
    public String getTag() { return tag; }
    public long getSizeBytes() { return sizeBytes; }
    public int getPercent() { return percent; }
    public boolean wasDownloadError() { return errorWasDownload; }

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
        l.onState();
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void emit() {
        for (Listener l : new ArrayList<>(listeners)) l.onState();
    }

    private File updatesDir() {
        return new File(app.getCacheDir(), "updates");
    }

    private File finalFile() {
        return assetName == null ? null : new File(updatesDir(), assetName);
    }

    private File partFile() {
        return assetName == null ? null : new File(updatesDir(), assetName + ".part");
    }

    /**
     * Called once per app launch: removes leftover .part files and any
     * downloaded update APK that is not newer than the installed version (the
     * update was installed, or the file is stale). A newer APK that was
     * downloaded but not yet installed is kept so it can still be installed.
     */
    public void purgeInstalled(final String installedVersion) {
        if (state != State.IDLE) return;
        new Thread(() -> {
            File[] files = updatesDir().listFiles();
            if (files == null) return;
            java.util.regex.Pattern p = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)+)");
            for (File f : files) {
                String n = f.getName();
                boolean stale = n.endsWith(".part");
                if (!stale) {
                    java.util.regex.Matcher m = p.matcher(n);
                    stale = !m.find() || !UpdateChecker.isNewer(m.group(1), installedVersion);
                }
                if (stale && f.delete()) {
                    Log.i(TAG, "purged update file " + n);
                }
            }
        }, "update-purge").start();
    }

    /** True when a complete, size-verified copy of this release's APK is already on disk. */
    private boolean hasReusableApk() {
        File f = finalFile();
        return f != null && f.isFile() && (sizeBytes <= 0 || f.length() == sizeBytes);
    }

    /**
     * Deletes everything in the updates folder except a complete copy of the
     * APK this flow is about: old versions, other variants and stale .part
     * files left by killed or cancelled downloads.
     */
    private void cleanUpdatesDir() {
        File[] files = updatesDir().listFiles();
        if (files == null) return;
        for (File f : files) {
            boolean keep = f.equals(finalFile()) && hasReusableApk();
            if (!keep && f.delete()) {
                Log.i(TAG, "deleted leftover update file " + f.getName());
            }
        }
    }

    /**
     * Starts a check unless the flow is already past that point (checking,
     * downloading, ready to install or waiting on the install permission).
     * Reopening the dialog then just renders the current state instead of
     * restarting everything.
     */
    public void startCheck(final String currentVersion) {
        if (state == State.CHECKING || state == State.DOWNLOADING
                || state == State.READY || state == State.NEED_PERMISSION) {
            emit();
            return;
        }
        state = State.CHECKING;
        errorWasDownload = false;
        emit();
        Log.i(TAG, "check started");
        UpdateChecker.check(currentVersion, new UpdateChecker.CheckListener() {
            @Override
            public void onLatest() {
                state = State.LATEST;
                emit();
            }

            @Override
            public void onUpdate(String t, String name, String url, long size) {
                tag = t;
                assetName = name;
                assetUrl = url;
                sizeBytes = size;
                Log.i(TAG, "update available: " + t + " (" + name + ")");
                cleanUpdatesDir();
                if (hasReusableApk()) {
                    Log.i(TAG, "reusing downloaded APK " + name + " (" + finalFile().length() + " bytes)");
                    state = State.READY;
                } else {
                    state = State.AVAILABLE;
                }
                emit();
            }

            @Override
            public void onError(String message) {
                state = State.ERROR;
                errorWasDownload = false;
                emit();
            }
        });
    }

    /** Starts the download, or attaches to the one already running. */
    public void startDownload() {
        if (state == State.DOWNLOADING || state == State.READY
                || state == State.NEED_PERMISSION || assetUrl == null) {
            emit();
            return;
        }
        cleanUpdatesDir();
        state = State.DOWNLOADING;
        percent = 0;
        cancelRequested = false;
        emit();
        final String url = assetUrl;
        final File part = partFile();
        final File dest = finalFile();
        Log.i(TAG, "download started");
        downloadThread = new Thread(() -> runDownload(url, part, dest), "update-download");
        downloadThread.start();
    }

    /** Cancels the running download; the flow returns to the update-available state. */
    public void cancelDownload() {
        if (state != State.DOWNLOADING) return;
        cancelRequested = true;
        Thread t = downloadThread;
        if (t != null) t.interrupt();
    }

    private void runDownload(String url, File part, File dest) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestProperty("User-Agent", "Tubify-update-check");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            int code = conn.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            long total = conn.getContentLength();
            File parent = part.getParentFile();
            if (parent != null) parent.mkdirs();
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[16384];
                long got = 0;
                int lastPct = -1;
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelRequested) throw new Exception("cancelled");
                    out.write(buf, 0, n);
                    got += n;
                    if (slowDownloadForTesting) {
                        // QA hook: stretch the whole download to ~45 s regardless
                        // of asset size, so a mid-download cancel is testable on
                        // any build (the APK is tiny).
                        long perChunk = total > 0 ? Math.max(40, 45000L * buf.length / total) : 400;
                        Thread.sleep(perChunk);
                    }
                    if (total > 0) {
                        int pct = (int) (got * 100 / total);
                        if (pct != lastPct) {
                            lastPct = pct;
                            final int p = pct;
                            ui.post(() -> {
                                if (state == State.DOWNLOADING) {
                                    percent = p;
                                    emit();
                                }
                            });
                        }
                    }
                }
            }
            if (cancelRequested) throw new Exception("cancelled");
            if (total > 0 && part.length() != total) throw new Exception("Download incomplete");
            if (dest.exists()) dest.delete();
            if (!part.renameTo(dest)) throw new Exception("Could not finalize download");
            Log.i(TAG, "download complete " + dest.getName());
            ui.post(() -> {
                if (state == State.DOWNLOADING) {
                    state = State.READY;
                    emit();
                }
            });
        } catch (Exception e) {
            part.delete();
            if (cancelRequested) {
                Log.i(TAG, "download cancelled, partial file deleted");
                ui.post(() -> {
                    if (state == State.DOWNLOADING) {
                        state = State.AVAILABLE;
                        percent = 0;
                        emit();
                    }
                });
            } else {
                Log.i(TAG, "download failed: " + e.getMessage());
                ui.post(() -> {
                    if (state == State.DOWNLOADING) {
                        state = State.ERROR;
                        errorWasDownload = true;
                        emit();
                    }
                });
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** After the download: install right away when allowed, otherwise show the permission message with its Open settings button. */
    public void autoInstallAfterDownload(Activity activity) {
        if (state != State.READY) return;
        if (UpdateChecker.canInstall(activity)) { launchInstaller(activity); return; }
        installPending = true;
        state = State.NEED_PERMISSION;
        emit();
    }

    /** The dialog's Install button. */
    public void onInstallClicked(Activity activity) {
        if (state != State.READY && state != State.NEED_PERMISSION) return;
        if (!UpdateChecker.canInstall(activity)) {
            installPending = true;
            state = State.NEED_PERMISSION;
            emit();
            Log.i(TAG, "install permission needed, opening Settings");
            UpdateChecker.openInstallPermission(activity);
        } else {
            launchInstaller(activity);
        }
    }

    /**
     * MainActivity.onResume. Coming back from the permission screen with the
     * permission now granted and an install pending launches the system
     * installer directly, exactly once: installPending is consumed before the
     * launch, so no extra or duplicate installer screen can appear.
     */
    public void onHostResume(Activity activity) {
        if (state == State.NEED_PERMISSION && installPending && UpdateChecker.canInstall(activity)) {
            installPending = false;
            state = State.READY;
            Log.i(TAG, "resumed with install permission granted");
            launchInstaller(activity);
            emit();
        }
    }

    private void launchInstaller(Activity activity) {
        File f = finalFile();
        if (f == null || !f.isFile()) {
            Log.i(TAG, "install requested but the APK is gone, back to update screen");
            state = State.AVAILABLE;
            emit();
            return;
        }
        Log.i(TAG, "launching installer");
        try {
            UpdateChecker.install(activity, f);
        } catch (Exception e) {
            Log.w(TAG, "installer could not start: " + e.getMessage());
            errorWasDownload = true;
            state = State.ERROR;
            emit();
        }
    }
}
