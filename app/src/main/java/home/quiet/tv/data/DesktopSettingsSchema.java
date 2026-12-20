package home.quiet.tv.data;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Single logical schema for desktop appearance and layout preferences shared by the TV store
 * and the phone settings web contract. Physical storage keeps every existing SharedPreferences
 * file name and key unchanged so in-place upgrades remain lossless.
 */
public final class DesktopSettingsSchema {
    public static final String SECOND_COLUMNS = "second-columns";
    public static final String MOVIE_INFO = "show-movie-info";
    public static final String FORECAST = "show-weather-forecast";
    public static final String FORECAST_DAYS = "forecast-days";
    public static final String WEATHER_SOUND = "weather-sound";
    public static final String APP_FOCUS_STYLE = "app-focus-style";
    public static final String FOCUS_OUTLINE = "outline";
    public static final String TOP_SHELF = "top-shelf";

    /** Switch definitions shared by TV and phone. Derived states keep their dedicated readers. */
    public enum Toggle {
        SHELF("topShelf", TOP_SHELF, "顶部内容预览", false),
        TIME("showTime", "show-time", "时间", true),
        DATE("showDate", "show-date", "日期", true),
        SECONDS("showSeconds", "show-seconds", "显示秒数", false),
        LUNAR("showLunarDate", "show-lunar-date", "显示农历", false),
        APPS("homeApps", "show-home-apps", "首页应用区域", true),
        WATCH("showWatchTv", "show-watch-tv", "在桌面显示「看电视」", false),
        NAMES("secondNames", "show-all-apps-names", "第二屏应用名称", true),
        HIDE_HOME("secondHideHomeApps", "hide-home-apps-on-second-screen", "第二屏隐藏首屏应用", false),
        RECENT("recentApps", "recent-apps", "第二屏按最近使用排序", false),
        USB("autoOpenUsb", "auto-open-usb", "在桌面插入 U 盘时自动打开", false),
        SOUND("weatherSound", WEATHER_SOUND, "雨声和雷声", false),
        BACKGROUND("dockBackground", "show-dock-background", "Dock 背景", true),
        MAGNIFY("dockMagnify", "dock-magnify", "聚焦放大", true),
        WEATHER("weatherEnabled", "weather", "天气", false);

        public final String field, key, title;
        public final boolean fallback;

        Toggle(String field, String key, String title, boolean fallback) {
            this.field = field;
            this.key = key;
            this.title = title;
            this.fallback = fallback;
        }

        public String domain() {
            if (this == WEATHER) return "weather";
            return this == BACKGROUND || this == MAGNIFY ? "dock" : "appearance";
        }
    }

    private static final HashMap<String, Toggle> TOGGLES = new HashMap<>();
    private static final Set<String> PHONE_BOOLEAN_KEYS = new HashSet<>(Arrays.asList(
            FORECAST, "key-sounds", MOVIE_INFO, "show-app-title",
            "greeting-enabled", "greeting-avatar-enabled"));
    static {
        for (Toggle toggle : Toggle.values()) {
            TOGGLES.put(toggle.field, toggle);
            if (toggle != Toggle.WEATHER && toggle != Toggle.MAGNIFY) PHONE_BOOLEAN_KEYS.add(toggle.key);
        }
    }

    public static Toggle toggle(String field) {
        return TOGGLES.get(field);
    }

    public static final String[] GLASS_TITLES = {"半透明", "磨砂玻璃", "液态玻璃"};

    public enum Option {
        BLUR("homeBlurMode", "home-blur-mode", "首页模糊方式", new String[]{"uniform", "progressive"}, "均匀模糊", "渐进模糊"),
        TIME("timeDisplay", "time-display", "时间", new String[]{"off", "hm", "hms"}, "关闭", "时分", "时分秒"),
        DATE("dateDisplay", "date-display", "日期", new String[]{"off", "solar", "lunar"}, "关闭", "公历", "公历和农历"),
        LAYOUT("layout", "home-layout", "桌面布局", new String[]{"classic", "gallery"}, "经典布局", "艺术画廊"),
        SHAPE("iconShape", "icon-shape", "图标外形", new String[]{"rectangle", "square", "circle"}, "长方形", "方形", "圆形"),
        TITLES("appNames", "app-title-position", "首页应用名称", new String[]{"hidden", "below", "top-left"}, "不显示", "下方", "左上角"),
        FOCUS("appFocusStyle", APP_FOCUS_STYLE, "应用焦点样式", new String[]{"default", FOCUS_OUTLINE}, "默认", "高亮描边"),
        DAYS("forecastDays", FORECAST_DAYS, "预报天数", new String[]{"2", "3", "7"}, "今明两天", "3 天", "7 天"),
        CONTROL("quickControlVisibility", "quick-control-visibility", "快捷控制按钮", new String[]{"always", "focus"}, "始终显示", "聚焦时显示");

        public final String field, key, title;
        public final String[] values, titles;

        Option(String field, String key, String title, String[] values, String... titles) {
            this.field = field;
            this.key = key;
            this.title = title;
            this.values = values;
            this.titles = titles;
        }

        public boolean accepts(Object value) {
            return contains(values, value);
        }

        public String fallback() {
            return values[0];
        }

        private void describe(JSONObject fields) throws JSONException {
            choice(fields, field, this == CONTROL ? "buttons" : "appearance", title, values, titles);
        }
    }

    public enum Range {
        BLUR("blur", "模糊度", 0, 100, 5, 0),
        BRIGHTNESS("brightness", "亮度", 20, 100, 5, 100),
        FADE("fade", "淡入时间", 0, 1200, 100, 600),
        DOCK_LIMIT("dock-limit", "首屏应用数量", 5, 10, 1, 5),
        COLUMNS(SECOND_COLUMNS, "每行应用数", DOCK_LIMIT.min, DOCK_LIMIT.max, DOCK_LIMIT.step, DOCK_LIMIT.fallback),
        SCALE("dock-scale", "Dock 栏大小", 70, 130, 5, 100),
        MAGNIFICATION("dock-magnification", "放大幅度", 100, 160, 5, 120);

        public final String key, title;
        public final int min, max, step, fallback;

        Range(String key, String title, int min, int max, int step, int fallback) {
            this.key = key;
            this.title = title;
            this.min = min;
            this.max = max;
            this.step = step;
            this.fallback = fallback;
        }

        private int clamp(int value) {
            return Math.max(min, Math.min(max, value));
        }

        public boolean isWallpaperEffect() {
            return this == BLUR || this == BRIGHTNESS || this == FADE;
        }

        public boolean isAppCount() {
            return this == DOCK_LIMIT || this == COLUMNS;
        }

        private void describe(JSONObject fields, String id, String domain) throws JSONException {
            range(fields, id, domain, title, min, max, step, isAppCount() ? "" : this == FADE ? "秒" : "%", this == FADE ? 1000 : 1);
        }
    }

    private DesktopSettingsSchema() {}

    /** Fold the retired 112/144/168 card widths into the one remaining Dock slider. */
    public static int migratedDockScale(String oldSize, int scale) {
        int width = "small".equals(oldSize) ? 112 : "large".equals(oldSize) ? 168 : 144;
        Range range = Range.SCALE;
        return range.clamp(Math.round(scale * width / (144f * range.step)) * range.step);
    }

    public static boolean validAppCount(int n) {
        return Range.DOCK_LIMIT.clamp(n) == n;
    }

    public static int defaultDockLimit(int savedCount) {
        return Range.DOCK_LIMIT.clamp(savedCount);
    }

    public static boolean validWallpaperEffect(String property, int value) {
        Range effect = "blur".equals(property) ? Range.BLUR : "brightness".equals(property) ? Range.BRIGHTNESS
                : "fade".equals(property) ? Range.FADE : null;
        // Blur and brightness accept fine-grained values even though the remote steps by five.
        return effect != null && effect.clamp(value) == value && (effect != Range.FADE || value % effect.step == 0);
    }

    public static int clampBlur(int value) {
        return Range.BLUR.clamp(value);
    }

    public static int clampBrightness(int value) {
        return Range.BRIGHTNESS.clamp(value);
    }

    public static int clampFade(int value) {
        return Range.FADE.clamp(value) / Range.FADE.step * Range.FADE.step;
    }

    public static boolean isPhoneBooleanKey(String key, String homeQuoteKey, String saverQuoteKey) {
        return PHONE_BOOLEAN_KEYS.contains(key) || homeQuoteKey.equals(key) || saverQuoteKey.equals(key);
    }

    private static final Option[] APPEARANCE_OPTIONS = {
            Option.CONTROL, Option.TITLES, Option.FOCUS, Option.SHAPE, Option.TIME, Option.DATE
    };

    public static Option appearanceOption(String key) {
        for (Option option : APPEARANCE_OPTIONS) if (option.key.equals(key)) return option;
        return null;
    }

    public static boolean isValidAppearanceValue(String key, Object value, boolean validGlassMode) {
        Option option = appearanceOption(key);
        if (option != null) return option.accepts(value);
        if ("dock-magnify".equals(key)) return value instanceof Boolean;
        if ("glass-style".equals(key)) return validGlassMode;
        if (value instanceof Integer) {
            int n = (Integer) value;
            Range limit = Range.SCALE.key.equals(key) ? Range.SCALE : Range.MAGNIFICATION.key.equals(key) ? Range.MAGNIFICATION : null;
            if (limit != null) return limit.clamp(n) == n && n % limit.step == 0;
            if ("dock-limit".equals(key) || SECOND_COLUMNS.equals(key)) return validAppCount(n);
        }
        return false;
    }

    /**
     * Populates the exact desktop appearance, dock and button field descriptors expected by
     * the bundled phone settings web app so TV validation and phone metadata share one source.
     */
    public static void populateDesktopFields(
            JSONObject fields,
            boolean gpuBlurAvailable,
            String[] glassStyleIds,
            String[] glassStyleTitles,
            String[] topShelfSupportedApps,
            boolean avatarDisabled) throws JSONException {
        for (String prefix : new String[]{"home", "second"}) {
            Range.BLUR.describe(fields, prefix + "Blur", "appearance");
            Range.BRIGHTNESS.describe(fields, prefix + "Brightness", "appearance");
            Range.FADE.describe(fields, prefix + "Fade", "appearance");
        }
        for (Option option : Option.values()) option.describe(fields);
        if (!gpuBlurAvailable) {
            fields.getJSONObject(Option.BLUR.field).put("disabledReason", "此设备不支持渐进模糊，保留均匀模糊");
        }
        for (Toggle toggle : Toggle.values()) fields.put(toggle.field, field(toggle.domain(), toggle.title, "toggle"));
        fields.put("showHomeQuote", field("appearance", "显示每日格言", "toggle"))
                .put("showForecast", field("appearance", "显示预报卡片", "toggle"))
                .put("showScreensaverQuote", field("appearance", "显示每日格言", "toggle"));
        fields.getJSONObject("topShelf").put("supportedApps", new JSONArray(Arrays.asList(topShelfSupportedApps)));
        fields.put("showGreeting", field("greeting", "显示问候语", "toggle"))
                .put("showAvatar", field("greeting", "显示头像", "toggle"));
        if (avatarDisabled) fields.getJSONObject("showAvatar").put("disabledReason", "请先上传头像");
        Range.SCALE.describe(fields, "dockScale", "dock");
        Range.MAGNIFICATION.describe(fields, "dockMagnification", "dock");
        Range.DOCK_LIMIT.describe(fields, "dockLimit", "dock");
        Range.COLUMNS.describe(fields, "secondColumns", "appearance");
        fields.put("globalGlass", field("dock", "全局玻璃效果", "toggle"));
        choice(fields, "glassStyle", "dock", "全局玻璃效果", glassStyleIds, glassStyleTitles);
        // Compatibility for phone pages loaded before the global field was added.
        fields.put("dockGlass", field("dock", "全局玻璃效果", "toggle"));
        fields.put("homeButtons", field("buttons", "首页按钮", "order"))
                .put("quickControls", field("quick", "快捷控制", "order"))
                .put("dockApps", field("dock", "Dock 应用", "order"))
                .put("gridOrder", field("dock", "第二屏应用顺序", "order"));
    }

    private static boolean contains(Object[] options, Object value) {
        if (value == null) return false;
        for (Object option : options) {
            if (option.equals(value)) return true;
        }
        return false;
    }

    public static JSONObject field(String domain, String title, String type) throws JSONException {
        return new JSONObject().put("domain", domain).put("title", title).put("type", type);
    }

    public static void range(JSONObject fields, String id, String domain, String title,
                              int min, int max, int step, String unit, int divisor) throws JSONException {
        fields.put(id, field(domain, title, "range")
                .put("min", min).put("max", max).put("step", step)
                .put("unit", unit).put("divisor", divisor));
    }

    public static void choice(JSONObject fields, String id, String domain, String title,
                               Object[] values, String[] titles) throws JSONException {
        JSONArray options = new JSONArray();
        for (int i = 0; i < values.length; i++) {
            options.put(new JSONObject().put("value", values[i]).put("title", titles[i]));
        }
        fields.put(id, field(domain, title, "select").put("options", options));
    }
}
