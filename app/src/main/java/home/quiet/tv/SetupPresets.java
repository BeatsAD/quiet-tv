package home.quiet.tv;

import android.content.Context;
import android.os.Build;
import org.json.*;
import java.io.*;
import home.quiet.tv.Charsets;

/** Rules annotate discovered packages; they never manufacture a device's app inventory. */
final class SetupPresets {
    private static SetupPresets bundled;
    private static String suppliedSource;
    private static SetupPresets suppliedRules;
    private final JSONObject device;
    SetupPresets(String source,String brand,String model,String firmware) throws JSONException {
        JSONObject root=new JSONObject(source);JSONObject match=null;
        if(root.getInt("schema")!=1)throw new JSONException("不支持的设备规则版本");
        JSONArray references=root.optJSONArray("references");
        if(references!=null)for(int i=0;i<references.length();i++)validateReference(references.getJSONObject(i));
        JSONArray devices=root.getJSONArray("devices");
        for(int i=0;i<devices.length();i++){
            JSONObject candidate=devices.getJSONObject(i);
            validateBootAds(candidate);
            validateHome(candidate);
            // A brand match alone never grants permission to alter system packages.
            if(!candidate.optString("fingerprint").equals(firmware) || firmware.isEmpty())continue;
            if(candidate.has("brand") && !candidate.getString("brand").equalsIgnoreCase(brand))continue;
            if(candidate.has("model") && !candidate.getString("model").equals(model))continue;
            if(match!=null)throw new JSONException("设备规则存在冲突");match=candidate;
        }
        device=match;
    }
    static synchronized SetupPresets load(Context context) {
        String supplied=context.getSharedPreferences("device-adaptation",Context.MODE_PRIVATE).getString("rules","");
        if(!supplied.isEmpty())try{
            if(!supplied.equals(suppliedSource)){
                SetupPresets selected=new SetupPresets(supplied,Build.BRAND,Build.MODEL,Build.FINGERPRINT);
                suppliedRules=selected;suppliedSource=supplied;
            }
            if(suppliedRules.matched())return suppliedRules;
        }catch(JSONException invalid){throw new IllegalStateException("本机适配规则无效",invalid);}
        else{suppliedRules=null;suppliedSource=null;}
        return legacy(context);
    }
    // Frozen pre-migration rules keep existing installations and their restoration journals usable.
    static synchronized SetupPresets legacy(Context context) {
        // Bundled assets and Build identity are fixed for this process; live package state is not cached.
        if(bundled!=null)return bundled;
        try(InputStream in=context.getAssets().open("setup-presets.json");ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[4096];int size;while((size=in.read(buffer))!=-1)out.write(buffer,0,size);
            bundled=new SetupPresets(out.toString("UTF-8"),Build.BRAND,Build.MODEL,Build.FINGERPRINT);
            return bundled;
        }catch(Exception e){throw new IllegalStateException("设备规则无法读取",e);}
    }
    JSONObject app(String pkg){
        JSONArray apps=device==null?null:device.optJSONArray("apps");
        if(apps!=null)for(int i=0;i<apps.length();i++){JSONObject value=apps.optJSONObject(i);if(value!=null && pkg.equals(value.optString("package")))return value;}
        return null;
    }
    boolean allows(String pkg,String action){JSONObject value=app(pkg);JSONArray actions=value==null?null:value.optJSONArray("actions");if(actions!=null)for(int i=0;i<actions.length();i++)if(action.equals(actions.optString(i)))return true;return false;}
    boolean recommended(String pkg){JSONObject value=app(pkg);return value!=null && !bootAd(pkg) && value.optBoolean("recommendDisable") && allows(pkg,"DISABLE");}
    boolean bootAd(String pkg){JSONObject value=app(pkg);return value!=null && "bootAd".equals(value.optString("category"));}
    boolean bootAdMatches(String pkg,long version){JSONObject value=app(pkg);return bootAd(pkg) && version>=0 && value.optLong("versionCode",-1)==version;}
    JSONArray bootAds(){JSONArray result=new JSONArray(),apps=device==null?null:device.optJSONArray("apps");if(apps!=null)for(int i=0;i<apps.length();i++){JSONObject value=apps.optJSONObject(i);if(value!=null && bootAd(value.optString("package")))result.put(value);}return result;}
    boolean matched(){return device!=null;}
    static void validateBootAds(JSONObject device) throws JSONException {
        JSONArray apps=device.optJSONArray("apps");if(apps==null)return;
        for(int i=0;i<apps.length();i++){
            JSONObject app=apps.getJSONObject(i);if(!"bootAd".equals(app.optString("category")))continue;
            if(device.optString("brand").isEmpty() || device.optString("model").isEmpty() || device.optString("fingerprint").isEmpty())throw new JSONException("开机广告规则必须精确限定品牌、型号和固件");
            Object version=app.opt("versionCode");
            if(!app.optString("package").matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+") || !(version instanceof Integer || version instanceof Long) || app.optLong("versionCode",-1)<0 || app.optString("purpose").isEmpty() || app.optString("impact").isEmpty() || !app.optString("source").startsWith("https://"))throw new JSONException("开机广告规则缺少包版本、用途、影响或来源");
            JSONArray actions=app.getJSONArray("actions");boolean enable=false,disable=false;
            for(int j=0;j<actions.length();j++){String action=actions.getString(j);if("ENABLE".equals(action))enable=true;else if("DISABLE".equals(action))disable=true;else throw new JSONException("开机广告规则仅允许停用和恢复启用状态");}
            if(!enable || !disable || app.optBoolean("recommendDisable"))throw new JSONException("开机广告必须可恢复且不能作为首次设置的默认推荐");
        }
    }
    String purpose(String pkg){JSONObject value=app(pkg);return value==null?"用途待确认":value.optString("purpose","用途待确认");}
    String home(){JSONObject value=device==null?null:device.optJSONObject("home");return value==null?"":value.optString("component");}
    boolean homeIdentityMatches(long version,int user){JSONObject value=device==null?null:device.optJSONObject("home");return value!=null && (!value.has("versionCode") || value.optLong("versionCode",-1)==version) && (!value.has("user") || value.optInt("user",-1)==user);}
    boolean homeAllows(String capability){JSONObject value=device==null?null:device.optJSONObject("home");return value!=null && value.optBoolean(capability)
            && !(value.optBoolean("preserveOriginal") && ("disableVerified".equals(capability) || "uninstallVerified".equals(capability)));}
    // This restricts new disables only. Historical recovery must still read disableVerified.
    boolean disableRetestRequired(){
        JSONObject home=device==null?null:device.optJSONObject("home");
        if(home==null)return false;
        if(home.has("disableRetestRequired"))return home.optBoolean("disableRetestRequired",true);
        // The frozen APK catalog and earlier saved copies predate this flag.
        String fp=device.optString("fingerprint");
        return "Xiaomi/xmen/xmen:6.0.1/MHC19J/2035:user/release-keys".equals(fp)
                || "Xiaomi/darkknight/darkknight:14/UD2A.240505.001.W1/OS2.0.23.0.UZFAABX:user/release-keys".equals(fp);
    }
    boolean directTakeover(long version,int user){return homeAllows("directTakeover") && homeAllows("disableVerified") && homeIdentityMatches(version,user);}
    boolean protectedHomePackage(String pkg){
        JSONObject home=device==null?null:device.optJSONObject("home");if(home==null)return false;
        if(this.home().startsWith(pkg+"/") && (home.optBoolean("preserveOriginal") || !home.optBoolean("disableVerified")))return true;
        JSONObject boot=home.optJSONObject("vendorBoot");if(boot!=null && pkg.equals(boot.optString("systemPackage")))return true;
        JSONObject observer=home.optJSONObject("observation");
        if(observer!=null)for(String key:new String[]{"targets","bootTargets"}){
            JSONArray targets=observer.optJSONArray(key);if(targets!=null)for(int i=0;i<targets.length();i++)
                if(targets.optJSONObject(i)!=null && targets.optJSONObject(i).optString("component").startsWith(pkg+"/"))return true;
        }
        JSONArray required=home.optJSONArray("requiredPackages");
        if(required!=null)for(int i=0;i<required.length();i++)if(pkg.equals(required.optString(i)))return true;
        return false;
    }
    JSONObject vendorBoot(){JSONObject home=device==null?null:device.optJSONObject("home");return home==null?null:home.optJSONObject("vendorBoot");}
    JSONObject observation(){JSONObject home=device==null?null:device.optJSONObject("home");return home==null?null:home.optJSONObject("observation");}
    static void validateHome(JSONObject device) throws JSONException {
        JSONObject home=device.optJSONObject("home");if(home==null)return;
        if(home.has("versionCode") && (!(home.opt("versionCode") instanceof Integer || home.opt("versionCode") instanceof Long) || home.optLong("versionCode",-1)<0))throw new JSONException("原桌面版本必须为非负整数");
        if(home.has("user") && (!(home.opt("user") instanceof Integer) || home.optInt("user",-1)<0))throw new JSONException("原桌面规则用户无效");
        if(home.optBoolean("directTakeover") && (device.optString("brand").isEmpty() || device.optString("model").isEmpty() || device.optString("fingerprint").isEmpty()
                || home.optString("component").isEmpty() || !home.has("versionCode") || !home.has("user") || !home.optBoolean("disableVerified") || home.optBoolean("preserveOriginal")))throw new JSONException("直接接管必须限定机型、固件、原桌面版本和用户");
        if(home.optBoolean("keepAdb") && (device.optString("brand").isEmpty() || device.optString("model").isEmpty() || !home.has("versionCode") || !home.optBoolean("disableVerified")))throw new JSONException("ADB 常开方案必须限定机型、原桌面版本及直接接管规则");
        if(home.optBoolean("preserveOriginal") && (home.optBoolean("disableVerified") || home.optBoolean("uninstallVerified")))throw new JSONException("必须保留的原桌面不能开放禁用或卸载");
        JSONArray required=home.optJSONArray("requiredPackages");
        if(required!=null)for(int i=0;i<required.length();i++)if(!required.getString(i).matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))throw new JSONException("原桌面依赖包名无效");
        JSONObject observer=home.optJSONObject("observation");
        if(home.has("observation")){
            if(observer==null || !observer.optBoolean("verified") || !observer.optString("source").startsWith("https://")
                    || device.optString("brand").isEmpty() || device.optString("model").isEmpty() || device.optString("fingerprint").isEmpty()
                    || home.optString("component").isEmpty() || !home.has("versionCode") || !home.has("user")
                    || !home.optBoolean("preserveOriginal"))throw new JSONException("原桌面观察规则缺少精确身份、来源或本机验证");
            validateTargets(observer.getJSONArray("targets"));
            if(observer.has("bootTargets"))validateTargets(observer.getJSONArray("bootTargets"));
            if(observer.has("bootStockMs") && (!(observer.opt("bootStockMs") instanceof Integer) || observer.getInt("bootStockMs")<0 || observer.getInt("bootStockMs")>60000))throw new JSONException("原桌面初始化等待须在 0 至 60000 毫秒内");
            if(observer.has("filterHome") && !(observer.opt("filterHome") instanceof Boolean))throw new JSONException("HOME 按键过滤开关无效");
            if(observer.has("silentUsage") && !(observer.opt("silentUsage") instanceof Boolean))throw new JSONException("静默观察开关无效");
        }
        JSONObject boot=home.optJSONObject("vendorBoot");if(boot==null)return;
        Object version=boot.opt("versionCode");
        if(device.optString("brand").isEmpty() || device.optString("model").isEmpty() || device.optString("fingerprint").isEmpty()
                || home.optString("component").isEmpty() || !home.optBoolean("preserveOriginal") || !boot.optBoolean("verified")
                || !"com.skyworth.noriceguide.show".equals(boot.optString("action"))
                || !boot.optString("systemPackage").matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
                || !(version instanceof Integer || version instanceof Long) || boot.optLong("versionCode",-1)<0
                || !boot.optBoolean("afterUnlock") || !boot.optString("source").startsWith("https://"))throw new JSONException("开机跳板缺少精确固件、组件版本或解锁后验证证据");
    }
    private static void validateTargets(JSONArray targets) throws JSONException {
        for(int i=0;i<targets.length();i++){
            JSONObject target=targets.getJSONObject(i);String component=target.getString("component");Object version=target.opt("versionCode");
            if(!component.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+/[A-Za-z0-9_.$]+") || HomeGuardPolicy.invalidObservationPackage(component.split("/",2)[0])
                    || !(version instanceof Integer || version instanceof Long) || target.optLong("versionCode",-1)<0)throw new JSONException("原桌面观察目标或版本无效");
        }
    }
    // References are documentation only. They can never participate in permission matching.
    static void validateReference(JSONObject reference) throws JSONException {
        if(!reference.has("model") || !reference.has("source") || !reference.has("limitations"))throw new JSONException("机型参考缺少来源或限制");
        if(reference.has("fingerprint") || reference.has("apps") || reference.has("home"))throw new JSONException("未验收参考不能携带执行规则");
    }
}
