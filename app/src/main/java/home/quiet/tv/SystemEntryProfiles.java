package home.quiet.tv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import org.json.*;
import java.io.*;
import java.util.*;

/** Declarative OEM settings & network entry profiles loaded from system-entry-profiles.json. */
final class SystemEntryProfiles {
    static final class Entry {
        final String entry, type, action, packageName, component, data, labelZh, labelEn;
        final Set<String> brands;
        final Map<String, Object> extras;

        Entry(JSONObject item) throws JSONException {
            entry = item.getString("entry");
            type = item.optString("type", "activity");
            if (!"network".equals(entry) && !"settings".equals(entry)) {
                throw new JSONException("Unsupported entry type: " + entry);
            }
            if (!"activity".equals(type) && !"service".equals(type) && !"broadcast".equals(type)) {
                throw new JSONException("Unsupported launch type: " + type);
            }
            action = item.optString("action");
            packageName = item.optString("package");
            component = item.optString("component");
            data = item.optString("data");
            labelZh = item.optString("labelZh");
            labelEn = item.optString("labelEn");
            if (component.isEmpty() && packageName.isEmpty() && action.isEmpty()) {
                throw new JSONException("Entry requires component, package or action");
            }
            brands = stringSet(item.optJSONArray("brands"));
            JSONObject params = item.optJSONObject("extras");
            if (params == null) {
                extras = Collections.emptyMap();
            } else {
                LinkedHashMap<String, Object> map = new LinkedHashMap<>();
                for (Iterator<String> keys = params.keys(); keys.hasNext(); ) {
                    String key = keys.next();
                    Object val = params.get(key);
                    if (val instanceof String || val instanceof Boolean || val instanceof Integer) {
                        map.put(key, val);
                    } else {
                        throw new JSONException("Unsupported extra value type");
                    }
                }
                extras = Collections.unmodifiableMap(map);
            }
        }

        boolean matchesBrand(String manufacturer, String brand) {
            if (brands.isEmpty()) return true;
            String m = manufacturer == null ? "" : manufacturer.toLowerCase(Locale.ROOT);
            String b = brand == null ? "" : brand.toLowerCase(Locale.ROOT);
            for (String expected : brands) {
                if (m.contains(expected) || b.contains(expected)) return true;
            }
            return false;
        }

        Intent intent() {
            Intent intent = new Intent();
            if (!action.isEmpty()) intent.setAction(action);
            else if (!component.isEmpty()) intent.setAction(Intent.ACTION_MAIN);
            if (!data.isEmpty()) intent.setData(Uri.parse(data));
            if (!component.isEmpty()) {
                intent.setComponent(ComponentName.unflattenFromString(component));
            } else if (!packageName.isEmpty()) {
                intent.setPackage(packageName);
            }
            for (Map.Entry<String, Object> item : extras.entrySet()) {
                Object value = item.getValue();
                if (value instanceof String) intent.putExtra(item.getKey(), (String) value);
                else if (value instanceof Boolean) intent.putExtra(item.getKey(), (Boolean) value);
                else if (value instanceof Integer) intent.putExtra(item.getKey(), (Integer) value);
            }
            return intent;
        }
    }

    static final class Catalog {
        final List<String> vendorPackages;
        final Set<String> vendorPackageSet;
        final List<Entry> entries;

        Catalog(List<String> vendorPackages, List<Entry> entries) {
            this.vendorPackages = Collections.unmodifiableList(vendorPackages);
            this.vendorPackageSet = Collections.unmodifiableSet(new HashSet<>(vendorPackages));
            this.entries = Collections.unmodifiableList(entries);
        }

        boolean isVendorPackage(String pkg) {
            return pkg != null && vendorPackageSet.contains(pkg);
        }

        List<Entry> matchingEntries(String entryName, String manufacturer, String brand) {
            ArrayList<Entry> result = new ArrayList<>();
            for (Entry item : entries) {
                if (entryName.equals(item.entry) && item.matchesBrand(manufacturer, brand)) {
                    result.add(item);
                }
            }
            return result;
        }

        List<Intent> intents(String entryName, String manufacturer, String brand) {
            List<Entry> matched = matchingEntries(entryName, manufacturer, brand);
            ArrayList<Intent> intents = new ArrayList<>(matched.size());
            for (Entry item : matched) intents.add(item.intent());
            return intents;
        }
    }

    private static volatile Catalog loaded = new Catalog(
        Collections.<String>emptyList(),
        Collections.<Entry>emptyList()
    );

    private static Set<String> stringSet(JSONArray array) throws JSONException {
        if (array == null || array.length() == 0) return Collections.emptySet();
        HashSet<String> set = new HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            set.add(array.getString(i).toLowerCase(Locale.ROOT));
        }
        return Collections.unmodifiableSet(set);
    }

    static boolean isGenericAosp(String pkg) {
        return "com.android.tv.settings".equals(pkg) || "com.android.settings".equals(pkg);
    }

    static int packagePriority(Catalog catalog, String pkg) {
        if (catalog != null && catalog.isVendorPackage(pkg)) return 0;
        if (isGenericAosp(pkg)) return 2;
        return 1;
    }

    static Catalog parse(String source) throws JSONException {
        JSONObject root = new JSONObject(source);
        if (root.getInt("schema") != 1) throw new JSONException("Unsupported system entry profile schema");
        JSONArray pkgArray = root.getJSONArray("vendorPackages");
        ArrayList<String> pkgs = new ArrayList<>(pkgArray.length());
        for (int i = 0; i < pkgArray.length(); i++) pkgs.add(pkgArray.getString(i));
        JSONArray entryArray = root.getJSONArray("entries");
        ArrayList<Entry> entries = new ArrayList<>(entryArray.length());
        for (int i = 0; i < entryArray.length(); i++) entries.add(new Entry(entryArray.getJSONObject(i)));
        return new Catalog(pkgs, entries);
    }

    static void install(Catalog catalog) {
        if (catalog != null) loaded = catalog;
    }

    static Catalog current() {
        return loaded;
    }

    static synchronized void ensureLoaded(Context context) {
        if (context == null || !loaded.vendorPackages.isEmpty() || !loaded.entries.isEmpty()) {
            return;
        }
        try (InputStream in = context.getAssets().open("system-entry-profiles.json");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            loaded = parse(out.toString("UTF-8"));
        } catch (IOException | JSONException failure) {
            DiagnosticLog.error("settings.profiles.unavailable", failure);
        }
    }
}
