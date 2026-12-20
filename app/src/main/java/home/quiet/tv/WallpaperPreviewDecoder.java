package home.quiet.tv;

import android.app.Activity;
import java.util.concurrent.Executor;

/** Keep only the latest waiting image. UI delivery must finish before another full bitmap is decoded. */
final class WallpaperPreviewDecoder {
    private final Activity activity;
    private final Executor worker;
    private volatile Runnable pending;
    private boolean decoding;
    private String key;
    private int version;

    WallpaperPreviewDecoder(Activity activity, Executor worker) {
        this.activity = activity;
        this.worker = worker;
    }

    boolean isPending(int request, String key) {
        return pending != null && version == request && key.equals(this.key);
    }

    void enqueue(int version, String key, Runnable decode) {
        this.version = version;
        this.key = key;
        pending = decode;
        start();
    }

    boolean clear() {
        if (pending == null) return false;
        pending = null;
        return true;
    }

    private void start() {
        if (decoding || pending == null) return;
        decoding = true;
        worker.execute(() -> {
            Runnable load = pending;
            try {
                if (load != null) load.run();
            } finally {
                activity.runOnUiThread(() -> {
                    decoding = false;
                    if (pending == load) pending = null;
                    else start();
                });
            }
        });
    }
}
