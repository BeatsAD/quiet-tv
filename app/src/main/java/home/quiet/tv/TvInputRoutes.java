package home.quiet.tv;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.util.*;

/** Declarative per-model input routes and exclusions loaded from tv-input-routes.json. */
final class TvInputRoutes {
    static final class Rule {
        final Set<String> models, excludeModels;
        final String provider, firmware, idSuffix, label, activity, action;
        final int type, source, minMajor, maxMajorExclusive;

        Rule(JSONObject item, boolean hasType, boolean hasTarget) throws JSONException {
            models = stringSet(item.optJSONArray("models"));
            excludeModels = stringSet(item.optJSONArray("excludeModels"));
            provider = item.getString("provider");
            firmware = item.optString("firmware");
            idSuffix = item.getString("idSuffix");
            label = item.has("label") ? item.getString("label") : null;
            activity = item.optString("activity");
            action = item.optString("action");
            type = hasType ? parseType(item.getString("type")) : -1;
            minMajor = item.has("minMajor") ? item.getInt("minMajor") : -1;
            maxMajorExclusive = item.has("maxMajorExclusive") ? item.getInt("maxMajorExclusive") : -1;
            if (hasTarget) {
                if (!activity.isEmpty() || !action.isEmpty()) {
                    if (activity.isEmpty() || action.isEmpty()) {
                        throw new JSONException("Activity route requires both activity and action");
                    }
                    source = -1;
                } else {
                    source = item.getInt("source");
                }
            } else {
                source = -1;
            }
        }

        boolean matches(String model, String providerName, int inputType, String id, String fw, boolean checkType) {
            if (!models.isEmpty() && !models.contains(model)) return false;
            if (!excludeModels.isEmpty() && excludeModels.contains(model)) return false;
            if (!provider.equals(providerName)) return false;
            if (checkType && type != inputType) return false;
            if (!firmware.isEmpty() && !firmware.equals(fw)) return false;
            if (minMajor >= 0 || maxMajorExclusive >= 0) {
                int major = majorVersion(fw);
                if (minMajor >= 0 && major < minMajor) return false;
                if (maxMajorExclusive >= 0 && major >= maxMajorExclusive) return false;
            }
            return id != null && id.endsWith(idSuffix);
        }

        TvInputController.Route toRoute() {
            if (!activity.isEmpty()) return new TvInputController.Route(activity, action);
            return new TvInputController.Route(label, source);
        }
    }

    static final class Catalog {
        final List<Rule> corrections, routes, hidden;

        Catalog(List<Rule> corrections, List<Rule> routes, List<Rule> hidden) {
            this.corrections = corrections;
            this.routes = routes;
            this.hidden = hidden;
        }

        TvInputController.Route correction(String model, String provider, int type, String id, String firmware) {
            for (Rule rule : corrections) {
                if (rule.matches(model, provider, type, id, firmware, true)) return rule.toRoute();
            }
            return null;
        }

        TvInputController.Route route(String model, String provider, int type, String id, String firmware) {
            TvInputController.Route corrected = correction(model, provider, type, id, firmware);
            if (corrected != null) return corrected;
            for (Rule rule : routes) {
                if (rule.matches(model, provider, type, id, firmware, true)) return rule.toRoute();
            }
            return null;
        }

        boolean hidden(String model, String provider, String id, String firmware) {
            for (Rule rule : hidden) {
                if (rule.matches(model, provider, -1, id, firmware, false)) return true;
            }
            return false;
        }
    }

    private static volatile Catalog loaded = new Catalog(
        Collections.<Rule>emptyList(),
        Collections.<Rule>emptyList(),
        Collections.<Rule>emptyList()
    );

    private static Set<String> stringSet(JSONArray array) throws JSONException {
        if (array == null || array.length() == 0) return Collections.emptySet();
        HashSet<String> result = new HashSet<>();
        for (int i = 0; i < array.length(); i++) result.add(array.getString(i));
        return Collections.unmodifiableSet(result);
    }

    private static int parseType(String value) throws JSONException {
        if ("tuner".equals(value)) return VendorTvInputs.TYPE_TUNER;
        if ("composite".equals(value)) return VendorTvInputs.TYPE_COMPOSITE;
        if ("svideo".equals(value)) return VendorTvInputs.TYPE_SVIDEO;
        if ("component".equals(value)) return VendorTvInputs.TYPE_COMPONENT;
        if ("vga".equals(value)) return VendorTvInputs.TYPE_VGA;
        if ("hdmi".equals(value)) return VendorTvInputs.TYPE_HDMI;
        if ("display_port".equals(value)) return VendorTvInputs.TYPE_DISPLAY_PORT;
        throw new JSONException("Unsupported input type: " + value);
    }

    private static int majorVersion(String firmware) {
        if (firmware == null || firmware.isEmpty()) return 0;
        try {
            return Integer.parseInt(firmware.split("\\.")[0]);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    static Catalog parse(String source) throws JSONException {
        JSONObject root = new JSONObject(source);
        if (root.getInt("schema") != 1) throw new JSONException("Unsupported TV input route schema");
        return new Catalog(
            parseRules(root.getJSONArray("corrections"), true, true),
            parseRules(root.getJSONArray("routes"), true, true),
            parseRules(root.getJSONArray("hidden"), false, false)
        );
    }

    private static List<Rule> parseRules(JSONArray array, boolean hasType, boolean hasTarget) throws JSONException {
        ArrayList<Rule> list = new ArrayList<>(array.length());
        for (int i = 0; i < array.length(); i++) list.add(new Rule(array.getJSONObject(i), hasType, hasTarget));
        return Collections.unmodifiableList(list);
    }

    static void install(Catalog catalog) {
        if (catalog != null) loaded = catalog;
    }

    static Catalog current() {
        return loaded;
    }

    static synchronized void ensureLoaded(Context context) {
        if (context == null || !loaded.corrections.isEmpty() || !loaded.routes.isEmpty() || !loaded.hidden.isEmpty()) {
            return;
        }
        try (InputStream in = context.getAssets().open("tv-input-routes.json");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            loaded = parse(out.toString("UTF-8"));
        } catch (IOException | JSONException failure) {
            DiagnosticLog.error("input.routes.unavailable", failure);
        }
    }
}
