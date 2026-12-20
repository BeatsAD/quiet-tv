package home.quiet.tv;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.ImageView;

/**
 * Captures and caches phone settings and desktop preview frames from the active
 * wallpaper source (static, live video, GPU weather, or static weather).
 */
final class WallpaperPhonePreview {
    interface Host {
        Activity activity();
        WallpaperStore store();
        WallpaperBlur wallpaperBlur();
        WallpaperAppearance appearance();
        WallpaperGpuView gpu();
        StaticWeatherWallpaper staticWeather();
        VideoWallpaperPlayer video();
        View root();
        ImageView current();
        ImageView incoming();
        View ambient();
        boolean active();
        boolean destroyed();
        boolean previewOnly();
        boolean temporaryOrPickerShowing();
        boolean chinese();
        boolean weatherSelected();
        boolean visibleGpuWeather();
        boolean staticSelected(WeatherData data);
        boolean followWeatherDayNight();
        int desktopBlur();
        String gpuWeatherKey();
        Bitmap weatherStill();
        boolean weatherStillRaw();
        String weatherStillKey();
    }

    private final Host host;
    private Bitmap phoneWeatherStill;
    private String phoneWeatherKey = "";

    WallpaperPhonePreview(Host host) {
        this.host = host;
    }

    String settingsWeatherKey() {
        if (!host.previewOnly() || host.destroyed() || !host.weatherSelected()
                || !host.store().weatherEnabled() || host.followWeatherDayNight() != host.store().weatherDayNight()) {
            return null;
        }
        WeatherData data = new WeatherStore(host.activity()).cached(host.chinese());
        return (host.staticSelected(data) ? "static:" : "") + weatherPreviewKey(data);
    }

    void captureSettingsWeather(String key, int width, int height, WallpaperGpuView.Capture callback) {
        if (host.active() && key.startsWith("static:") && host.staticWeather().ready()) {
            callback.ready(WallpaperBlur.snapshot(width, height, null, host.current(), host.incoming()));
        } else if (host.active() && host.visibleGpuWeather() && key.equals(host.gpuWeatherKey())) {
            host.gpu().sourceSnapshot(width, height, callback);
        } else {
            callback.ready(null);
        }
    }

    void phoneDesktopBackground(WallpaperGpuView.Capture callback) {
        phoneBackground(source -> host.wallpaperBlur().preparePreview(source, host.desktopBlur(), image -> {
            if (image != null) host.appearance().drawShade(new Canvas(image));
            callback.ready(image);
        }));
    }

    void phoneBackground(WallpaperGpuView.Capture callback) {
        View root = host.root();
        if (host.destroyed() || host.temporaryOrPickerShowing() || root.getWidth() < 1) {
            callback.ready(null);
            return;
        }
        int width = Math.min(640, root.getWidth());
        int height = Math.max(1, Math.round(width * root.getHeight() / (float) root.getWidth()));
        if (host.staticWeather().showing()) {
            callback.ready(WallpaperBlur.snapshot(width, height, null, host.current(), host.incoming()));
        } else if (host.weatherSelected()) {
            WallpaperGpuView gpu = host.gpu();
            String sourceKey = weatherPreviewKey();
            if (gpu != null && host.gpuWeatherKey().equals(sourceKey)) {
                gpu.sourceSnapshot(width, height, image -> {
                    if (host.destroyed() || !sourceKey.equals(weatherPreviewKey())) {
                        if (image != null) image.recycle();
                        callback.ready(null);
                        return;
                    }
                    if (image == null) {
                        callback.ready(phoneWeatherFrame(width, height));
                        return;
                    }
                    try {
                        Bitmap cached = image.copy(Bitmap.Config.ARGB_8888, false);
                        if (cached != null) {
                            clearWeatherStill();
                            phoneWeatherStill = cached;
                            phoneWeatherKey = sourceKey;
                        }
                    } catch (OutOfMemoryError unavailable) {}
                    callback.ready(image);
                });
            } else {
                callback.ready(phoneWeatherFrame(width, height));
            }
        } else if (host.video().visible() && host.video().ready()) {
            host.video().snapshot(width, height, callback::ready);
        } else {
            callback.ready(WallpaperBlur.snapshot(width, height, null, host.current(), host.incoming(), host.ambient()));
        }
    }

    private Bitmap phoneWeatherFrame(int width, int height) {
        String key = weatherPreviewKey();
        Bitmap weatherStill = host.weatherStill();
        Bitmap source = phoneWeatherStill != null && !phoneWeatherStill.isRecycled() && phoneWeatherKey.equals(key)
                ? phoneWeatherStill
                : weatherStill != null && !weatherStill.isRecycled() && host.weatherStillRaw() && host.weatherStillKey().equals(key)
                        ? weatherStill
                        : null;
        if (source == null) return null;
        Bitmap image = Bitmap.createScaledBitmap(source, width, height, true);
        return image == source ? image.copy(Bitmap.Config.ARGB_8888, false) : image;
    }

    String weatherPreviewKey() {
        return weatherPreviewKey(new WeatherStore(host.activity()).cached(host.chinese()));
    }

    String weatherPreviewKey(WeatherData data) {
        return new WeatherStore(host.activity()).key(host.chinese()) + ":"
                + (data == null ? 0 : data.fetchedAt) + ":"
                + host.followWeatherDayNight() + ":"
                + (data != null && data.usable(System.currentTimeMillis()));
    }

    void clearWeatherStill() {
        if (phoneWeatherStill != null) {
            if (!phoneWeatherStill.isRecycled()) phoneWeatherStill.recycle();
            phoneWeatherStill = null;
            phoneWeatherKey = "";
        }
    }
}
