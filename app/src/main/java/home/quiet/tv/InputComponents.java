package home.quiet.tv;

import android.content.*;
import android.content.pm.*;
import android.os.SystemClock;
import java.util.concurrent.ConcurrentHashMap;

/** Component checks shared by native inputs and the API21 framework. */
final class InputComponents {
    private static final long LOG_THROTTLE_MS = 60_000L;
    private static final int MAX_LOG_KEYS = 64;
    private static final ConcurrentHashMap<String, Long> LAST_LOGGED = new ConcurrentHashMap<>();

    private static boolean shouldLog(ComponentName target, String reason) {
        try {
            long now = SystemClock.elapsedRealtime();
            String key = target.flattenToShortString() + "|" + reason;
            Long previous = LAST_LOGGED.get(key);
            if (previous != null && now - previous < LOG_THROTTLE_MS) return false;
            if (LAST_LOGGED.size() >= MAX_LOG_KEYS) LAST_LOGGED.clear();
            LAST_LOGGED.put(key, now);
            return true;
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    static boolean enabledSystem(Context context,ComponentInfo info){
        if((info.applicationInfo.flags&ApplicationInfo.FLAG_SYSTEM)==0)return false;
        return enabled(context,info);
    }
    static boolean enabled(Context context,ComponentInfo info){
        PackageManager pm=context.getPackageManager();
        int app=pm.getApplicationEnabledSetting(info.packageName),component=pm.getComponentEnabledSetting(new ComponentName(info.packageName,info.name));
        return (app==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT?info.applicationInfo.enabled:app==PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            && (component==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT?info.enabled:component==PackageManager.COMPONENT_ENABLED_STATE_ENABLED);
    }
    static boolean canOpen(Context context,ComponentName target){
        if(target==null)return false;
        try{
            android.content.pm.ActivityInfo info=context.getPackageManager().getActivityInfo(target,0);
            String reason=!enabledSystem(context,info)?"not_enabled_system":!info.exported?"not_exported":info.permission!=null && context.getPackageManager().checkPermission(info.permission,context.getPackageName())!=PackageManager.PERMISSION_GRANTED?"permission_denied permission="+info.permission:"";
            if(!reason.isEmpty() && shouldLog(target,reason))DiagnosticLog.info("input.component","component="+target.flattenToShortString()+" result="+reason);
            return reason.isEmpty();
        }catch(PackageManager.NameNotFoundException unavailable){if(shouldLog(target,"not_installed"))DiagnosticLog.info("input.component","component="+target.flattenToShortString()+" result=not_installed");return false;}
        catch(RuntimeException unavailable){DiagnosticLog.error("input.component.failed","component="+target.flattenToShortString(),unavailable);return false;}
    }
}
