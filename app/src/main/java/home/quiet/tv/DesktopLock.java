package home.quiet.tv;

import android.content.*;
import android.os.Build;
import android.provider.Settings;
import java.io.IOException;
import java.util.HashSet;
import java.util.regex.*;
import org.json.*;

/** Explicit consent for repairing a cleared HOME preference. Never replace another selected HOME. */
final class DesktopLock {
    private final SharedPreferences prefs;
    private final Context context;
    DesktopLock(Context context){
        this.context=context;
        prefs=new HomeGuardState(context,false).preferences;
    }
    String stock(){return prefs.getString("lockStock","");}
    boolean enabled(){return !stock().isEmpty();}
    static final String REPEATED_LOSS="一分钟内默认桌面再次被清除，已暂停自动恢复。可手动检查或改用桌面守护。";
    static String activeHold(String reason,String repairedBoot,String currentBoot){
        // Only expire the repeat limit. Unconfirmed writes and explicit HOME changes stay on hold.
        if(REPEATED_LOSS.equals(reason) && !currentBoot.isEmpty() && !repairedBoot.isEmpty()
                && !repairedBoot.equals(currentBoot))return "";
        return reason;
    }
    String hold(){
        String reason=prefs.getString("lockHold","");
        return REPEATED_LOSS.equals(reason)
                ?activeHold(reason,prefs.getString("lockRepairBoot",""),BootAppStore.bootId(context)):reason;
    }
    boolean sameDevice(){return Build.FINGERPRINT.equals(prefs.getString("lockFirmware",""));}
    private int boot(){
        if(Build.VERSION.SDK_INT<24)return -1;
        try{return BootCount.read(context);}
        catch(SecurityException unavailable){return -1;}
    }
    @android.annotation.TargetApi(24)
    private static final class BootCount {
        static int read(Context c){return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);}
    }
    @android.annotation.SuppressLint("ApplySharedPref")
    private static void save(SharedPreferences.Editor edit)throws IOException{
        if(!edit.commit())throw new IOException("无法保存桌面锁定设置。");
    }
    void enable(String stock)throws IOException{
        save(prefs.edit().putString("lockStock",stock).putString("lockFirmware",Build.FINGERPRINT)
                .putInt("lockBoot",boot()).remove("lockHold").remove("lockVerifiedBoot").remove("lockRepairBoot").remove("lockRepairAt"));
    }
    void disable()throws IOException{
        save(prefs.edit().remove("lockStock").remove("lockFirmware").remove("lockBoot").remove("lockHold").remove("lockVerifiedBoot").remove("lockRepairBoot").remove("lockRepairAt"));
    }
    void hold(String reason)throws IOException{
        SharedPreferences.Editor edit=prefs.edit().putString("lockHold",reason);
        if(!reason.isEmpty())edit.remove("lockVerifiedBoot");
        save(edit);
    }

    void verified()throws IOException{save(prefs.edit().putInt("lockVerifiedBoot",boot()).remove("lockRepairAt"));}
    static boolean repeatedLoss(String boot,String previous,long now,long then){
        return !boot.isEmpty() && boot.equals(previous) && then>=0 && now>=then && now-then<60000;
    }
    boolean lostAgain(){
        return repeatedLoss(BootAppStore.bootId(context),prefs.getString("lockRepairBoot",""),
                android.os.SystemClock.elapsedRealtime(),prefs.getLong("lockRepairAt",-1));
    }
    void repaired()throws IOException{
        save(prefs.edit().remove("lockHold").putString("lockRepairBoot",BootAppStore.bootId(context))
                .putLong("lockRepairAt",android.os.SystemClock.elapsedRealtime()));
    }

    // Keep every history boundary and the first intent, including non-HOME intents. Otherwise
    // a link picker could be paired with a later task's HOME intent. Do not log this output.
    static final String CHOOSER_RECORDS="dumpsys activity activities | grep -Eo '^[[:space:]]*("
            +"(mResumedActivity:|topResumedActivity=|Resumed:|([*][[:space:]]*)?Hist[[:space:]]+#).*"
            +"|Intent [{]( act=android[.]intent[.]action[.]MAIN cat=[[][A-Za-z_., ]+[]])?)'";
    // Android 9 prints focus under windows, newer releases under displays.
    static final String FOCUS="dumpsys window | grep mCurrentFocus";
    private static final Pattern RESUMED=Pattern.compile("^(mResumedActivity:|topResumedActivity=|Resumed:)\\s*(ActivityRecord\\{[^}]+\\})$");
    private static final Pattern HISTORY=Pattern.compile("^(?:\\*\\s*)?Hist\\s+#\\d+:\\s*(.*)$");
    private static final Pattern RECORD_COMPONENT=Pattern.compile("^ActivityRecord\\{\\S+\\s+u(\\d+)\\s+(\\S+)\\s+");
    private static final Pattern HOME_INTENT=Pattern.compile(
            "^Intent \\{ act=android\\.intent\\.action\\.MAIN cat=\\[(?:android\\.intent\\.category\\.HOME"
            +"(?:,\\s*android\\.intent\\.category\\.COMMON_HOME)?|android\\.intent\\.category\\.COMMON_HOME,\\s*android\\.intent\\.category\\.HOME)\\](?: |$)");
    static String foregroundHomeCategory(String dump,int user){
        String record=null;
        HashSet<String> labels=new HashSet<>();
        String[] lines=dump.split("\\n");
        for(String line:lines){
            Matcher resumed=RESUMED.matcher(line.trim());
            if(!resumed.matches())continue;
            String candidate=resumed.group(2);
            // Modern systems can print the same record under both task and display headings.
            if(!labels.add(resumed.group(1))||record!=null&&!record.equals(candidate))return "";
            record=candidate;
        }
        if(record==null)return "";
        Matcher component=RECORD_COMPONENT.matcher(record);
        if(!component.find()||Integer.parseInt(component.group(1))!=user||!DesktopFirstSetup.isChooser(component.group(2)))return "";
        boolean current=false;
        for(String line:lines){
            String row=line.trim();
            Matcher history=HISTORY.matcher(row);
            if(history.matches())current=record.equals(history.group(1));
            else if(current&&row.startsWith("Intent {"))
                return !HOME_INTENT.matcher(row).find()?"":row.contains(HomeController.COMMON_HOME)?HomeController.COMMON_HOME:Intent.CATEGORY_HOME;
        }
        return "";
    }
    static boolean action(String id){return "lock-on".equals(id)||"lock-off".equals(id)||"lock-check".equals(id)
            ||"lock-verify".equals(id)||"lock-reapply".equals(id)||"lock-default".equals(id);}
    static boolean allowed(boolean declaresHome,boolean guardConfigured,boolean guardPaused,
                           boolean proxyPausePending,boolean proxySelected,boolean legacyGuard){
        return allowed(declaresHome,guardConfigured,guardPaused,proxyPausePending,proxySelected,legacyGuard,false);
    }
    static boolean allowed(boolean declaresHome,boolean guardConfigured,boolean guardPaused,
                           boolean proxyPausePending,boolean proxySelected,boolean legacyGuard,
                           boolean observerRelayWithoutLock){
        return declaresHome&&!proxyPausePending&&!proxySelected&&!legacyGuard
                &&!(guardConfigured&&guardPaused)&&!observerRelayWithoutLock;
    }
    static boolean canRepair(String resolved,String saved,String available,boolean writable,boolean held){
        return DesktopFirstSetup.isChooser(resolved)&&!saved.isEmpty()&&saved.equals(available)&&writable&&!held;
    }
    static String status(boolean own,boolean available,boolean writable,boolean held,int start,int now){
        if(held||!available||!own)return "锁定失效";
        return writable&&start>=0&&now>start?"已锁定":"等待验证";
    }
    static String target(JSONObject options)throws JSONException{
        if(options==null)return "";
        String original=options.getString("original");
        JSONArray choices=options.getJSONArray("choices");
        if(original.isEmpty()&&choices.length()==1)return choices.getJSONObject(0).getString("component");
        return original;
    }
    JSONObject view(HomeController.State home,JSONObject options,boolean writable,boolean unsupported)throws Exception{
        return presentation(home,options,home.isOwn(context),writable,unsupported,stock(),hold(),sameDevice(),
                prefs.getInt("lockBoot",-1),boot(),prefs.getInt("lockVerifiedBoot",-2));
    }
    static JSONObject presentation(HomeController.State home,JSONObject options,boolean own,boolean writable,boolean unsupported,
                                   String saved,String held,boolean sameDevice,int start,int now,int verifiedBoot)throws Exception{
        String target=target(options),reason=held;
        boolean on=!saved.isEmpty(),available=on&&sameDevice&&saved.equals(target);
        boolean manual=start<0||now<0;
        boolean verify=available&&own&&writable&&reason.isEmpty()&&(manual||now>start);
        boolean verified=verify&&verifiedBoot==now;
        boolean reapply=available&&home.known&&!own&&saved.equals(home.actual)&&!unsupported;
        String value=verified?"已手动验证":on?status(own,available,writable,!reason.isEmpty(),start,now):"关闭";
        if(on&&reason.isEmpty()){
            if(!available)reason="桌面配置已变化，请解除锁定后重新确认。";
            else if(!own&&!DesktopFirstSetup.chooser(home))reason="已选择其他桌面，不会覆盖。请解除锁定后重新设置。";
            else if(!writable)reason="请连接本机 ADB 后重新检查。";
            else if(!own)reason="默认桌面已清除，请重新检查。";
            else if("等待验证".equals(value))reason=manual?"请重启并按 HOME 键，返回后在「管理桌面锁定」中确认结果。":"请重启后按 HOME 键核对锁定状态。";
        }
        if(reapply)reason="当前默认是电视原桌面，已暂停自动恢复。如果每次重启都会切回原桌面，可改用桌面守护。";
        if(unsupported&&(on||options!=null)){
            reason="此系统不支持自动锁定，可通过系统选择默认桌面或设置桌面守护。";
        }else if(!on&&target.isEmpty()&&options!=null&&options.optBoolean("stockDisabled")&&reason.isEmpty()){
            reason="检测到电视原桌面已被禁用，暂不支持自动锁定；如需锁定，请先恢复原桌面。";
        }
        JSONObject identity=new JSONObject().put("saved",saved).put("hold",held).put("home",home.resolved)
                .put("boot",now).put("verified",verified).put("target",target).put("choices",options==null?null:options.getJSONArray("choices"));
        String revision=PhoneSettingsState.revision(identity);
        JSONObject result=new JSONObject().put("active",on).put("needsCheck",on&&!writable).put("value",value).put("reason",reason).put("revision",revision);
        if(options!=null&&!options.optString("recorded").isEmpty())result.put("originalLabel",options.optString("label"));
        if(verify&&!verified)result.put("verify",DesktopManagementState.action("lock-verify","确认重启和 HOME 键验证通过","",
                "请先重启电视，再从其他应用按 HOME 键。仅当两次都进入 Quiet TV 且没有停在选择器时确认。此操作记录你的实测结果。","lock").put("revision",revision));
        if(reapply)result.put("reapply",DesktopManagementState.action("lock-reapply","重新锁定 Quiet TV","",
                "将默认桌面从电视原桌面切回 Quiet TV 并重新开启自动恢复。若希望保留原桌面，请取消。","lock").put("revision",revision));
        if(on||!target.isEmpty()&&!unsupported){
            String note=on?"停止自动恢复。保留当前系统默认桌面和独立的桌面守护设置。":
                    (own?"":"将系统默认桌面设为 Quiet TV。")
                    +"电视清除默认选择时尝试恢复 Quiet TV。首次连接可能需要在电视上允许调试。";
            result.put("toggle",DesktopManagementState.action(on?"lock-off":"lock-on",on?"解除桌面锁定":own?"开启桌面锁定":"设为默认并锁定","",note,"lock").put("revision",revision));
            if(!on&&!own)result.put("default",DesktopManagementState.action("lock-default","通过 ADB 设置默认桌面","",
                    "通过本机 ADB 设置 Quiet TV，并核对系统默认桌面。首次连接可能需要在电视上允许调试。","lock").put("revision",revision));
        }
        result.put("check",DesktopManagementState.action("lock-check","重新检查桌面状态","",
                on?"重新读取系统默认桌面。默认选择已清除时，通过本机 ADB 恢复 Quiet TV。需要授权时请在电视上确认。":"读取系统默认桌面和守护状态。","lock").put("revision",revision));
        return result;
    }
}
