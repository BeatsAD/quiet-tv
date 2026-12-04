package home.quiet.tv;

import android.content.Context;
import androidx.core.util.AtomicFile;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import org.json.JSONException;
import org.json.JSONObject;

/** Retains QWeather credentials from direct-connection builds across app updates. */
final class WeatherConfiguration {
    private static final String QWEATHER_HOST = "qweatherHost";
    private static final String QWEATHER_KEY = "qweatherApiKey";

    final String host,key,openWeatherKey;
    WeatherConfiguration(String host,String key){this(host,key,"");}
    WeatherConfiguration(String host,String key,String openWeatherKey){
        if(!host.isEmpty()&&!host.matches("[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)*\\.qweatherapi\\.com"))throw new IllegalArgumentException("Invalid QWeather host");
        this.host=host;this.key=key;this.openWeatherKey=openWeatherKey;
    }
    boolean configured(){return !host.isEmpty()&&!key.isEmpty();}
    static synchronized WeatherConfiguration load(Context context) {
        WeatherConfiguration bundled;
        try {
            bundled = read(context.getAssets().open("weather-config.json"));
        } catch (IOException | JSONException | IllegalArgumentException invalid) {
            bundled = new WeatherConfiguration("", "");
        }
        if (!BuildConfig.QWEATHER_PROXY_ORIGIN.isEmpty()) {
            return bundled;
        }
        return retainQWeather(bundled, new File(context.getFilesDir(), "qweather-credentials.json"));
    }

    static WeatherConfiguration retainQWeather(WeatherConfiguration bundled, File path) {
        AtomicFile credentials = new AtomicFile(path);
        WeatherConfiguration saved;
        try {
            saved = read(credentials.openRead());
        } catch (IOException | JSONException | IllegalArgumentException invalid) {
            saved = new WeatherConfiguration("", "");
        }
        if (!bundled.configured()) {
            return saved.configured()
                    ? new WeatherConfiguration(saved.host, saved.key, bundled.openWeatherKey)
                    : bundled;
        }
        if (!bundled.host.equals(saved.host) || !bundled.key.equals(saved.key)) {
            FileOutputStream output = null;
            try {
                JSONObject data = new JSONObject().put(QWEATHER_HOST, bundled.host).put(QWEATHER_KEY, bundled.key);
                output = credentials.startWrite();
                output.write(data.toString().getBytes(Charsets.UTF_8));
                credentials.finishWrite(output);
            } catch (IOException | JSONException failed) {
                if (output != null) credentials.failWrite(output);
                DiagnosticLog.info("weather.config.persist_failed", "QWeather credentials");
            }
        }
        return bundled;
    }

    private static WeatherConfiguration read(InputStream source) throws IOException, JSONException {
        try (InputStream input = source; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[1024];
            int count;
            while ((count = input.read(bytes)) != -1) {
                if (out.size() + count > 8192) throw new IOException("Invalid weather configuration");
                out.write(bytes, 0, count);
            }
            JSONObject data = new JSONObject(out.toString("UTF-8"));
            return new WeatherConfiguration(data.optString(QWEATHER_HOST, ""), data.optString(QWEATHER_KEY, ""),
                    data.optString("openWeatherApiKey", ""));
        }
    }
}
