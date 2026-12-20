package home.quiet.tv;

import android.content.Context;
import android.content.res.AssetManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import org.json.JSONArray;
import org.json.JSONException;

/** Renders the bundled license notices for the TV and the phone settings. */
final class AboutLicenses {
    private AboutLicenses(){}

    static String read(Context context) throws IOException {
        AssetManager assets = context.getAssets();
        StringBuilder output = new StringBuilder();
        try {
            JSONArray sections = new JSONArray(readAsset(assets, "about/license-index.json"));
            for (int index = 0; index < sections.length(); index++) {
                JSONArray section = sections.getJSONArray(index);
                String name = section.getString(0);
                String content = readAsset(assets, section.getString(1)).replace("\r\n", "\n").replace('\r', '\n');
                if (index > 0) output.append("\n\n");
                if (!"LICENSE".equals(name)) output.append(name).append("\n\n");
                output.append(content);
            }
        } catch (JSONException invalidIndex) {
            throw new IOException("Invalid offline license index", invalidIndex);
        }
        return output.toString().trim();
    }

    private static String readAsset(AssetManager assets, String name) throws IOException {
        try (InputStream input = assets.open(name); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int size; (size = input.read(buffer)) != -1;) out.write(buffer, 0, size);
            return out.toString("UTF-8");
        }
    }
}
