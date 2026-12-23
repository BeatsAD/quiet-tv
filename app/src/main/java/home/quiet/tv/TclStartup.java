package home.quiet.tv;

import android.content.Context;
import android.os.Build;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Named TCL startup gates, independent of HOME ownership and accessibility binding. */
final class TclStartup {
    private static final String[] OPS={"APP_AUTO_START","AUTO_START","APP_ASSOC_START","ASSOC_START"};
    private static final String MODES="allow|ignore|deny|default|foreground";
    static boolean vendor(String brand,String manufacturer){
        return Pattern.compile("(?i)\\b(?:tcl|ffalcon|iffalcon)\\b").matcher(brand+" "+manufacturer).find();
    }
    static String mode(String text,String op)throws IOException{
        if(text.trim().matches("(?i)No operations\\.?"))return "default";
        if(text.matches("(?is).*(?:unknown (?:operation|op)|invalid operation).*"))return "";
        Matcher m=Pattern.compile("(?m)^\\s*"+Pattern.quote(op)+":\\s*("+MODES+")(?:[;\\s]|$)").matcher(text);
        if(m.find()){
            String mode=m.group(1);
            if(!m.find() && !text.matches("(?is).*\\buid mode:.*"))return mode;
        }
        throw new IOException("无法核对启动权限 "+op);
    }
    private static String read(AdbController adb,String get,String op)throws Exception{
        try{return mode(adb.shell(get+op),op);}
        catch(AdbController.CommandFailure refused){
            if(refused.output.matches("(?is).*(?:unknown (?:operation|op)|invalid operation).*"))return "";
            throw refused;
        }
    }
    static void configure(Context context,AdbController adb,SetupStore store,boolean restore)throws Exception{
        if(!vendor(Build.BRAND,Build.MANUFACTURER))return;
        JSONObject saved=store.get().optJSONObject("tclStartup");
        if(saved==null)saved=new JSONObject();
        if(restore && saved.length()==0)return;
        String status="待核对";
        try{
            String help=ShellCapabilities.permissionHelp("appops",adb::shell);
            String pkg=" "+context.getPackageName()+" ";
            String get="appops get"+ShellCapabilities.userOption(help,"get",Build.VERSION.SDK_INT,adb.user)+pkg;
            String set="appops set"+ShellCapabilities.userOption(help,"set",Build.VERSION.SDK_INT,adb.user)+pkg;
            boolean changed=false,auto=false,assoc=false;
            for(String op:OPS){
                if(restore && !saved.has(op))continue;
                adb.validateUser();
                String before=read(adb,get,op);
                if(before.isEmpty() && !saved.has(op))continue;
                String target=restore?saved.getString(op):"allow";
                if(!target.matches(MODES))throw new IOException("原启动权限记录无效");
                if(!target.equals(before)){
                    if(restore?!"allow".equals(before):!before.equals(saved.optString(op,before)))
                        throw new IOException("启动权限已变化，保留当前值");
                    if(!restore)store.put("tclStartup",saved.put(op,before));
                    adb.shell(set+op+" "+target);
                    if(!target.equals(read(adb,get,op)))throw new IOException("启动权限未读回 "+op);
                    changed=true;
                }
                if(op.contains("ASSOC"))assoc=true;else auto=true;
            }
            if(changed && !ShellCapabilities.signature(help,"write-settings").isEmpty())adb.shell("appops write-settings");
            if(restore){store.put("tclStartup",null);status="已恢复";}
            else status=auto&&assoc?"已读回":auto||assoc?"部分已读回":"系统未提供";
        }catch(Exception failure){
            // An optional permission failure must not mask a successful HOME write or prevent restoration.
            DiagnosticLog.error("desktop.tcl.startup",failure);
        }
        new HomeGuardState(context,false).preferences.edit().putString("tclPolicyStatus",status).apply();
    }
    private TclStartup(){}
}
