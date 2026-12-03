package home.quiet.tv;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Read-only help discovery. A command is usable only with an explicit user option. */
final class ShellCapabilities {
    static final ShellCapabilities NONE=new ShellCapabilities("","");
    final boolean enable,disable,uninstall,defaultState;
    final String resolve,home,roleHome,homeSingleUser,restore,enableCommand,disableCommand,uninstallCommand,defaultStateCommand;
    private final String disableExactCommand,untilUsedCommand;
    ShellCapabilities(String pm,String cmd){this(pm,cmd,"");}
    ShellCapabilities(String pm,String cmd,String role){
        disableExactCommand=command(pm,cmd,"disable");untilUsedCommand=command(pm,cmd,"disable-until-used");
        enableCommand=command(pm,cmd,"enable");disableCommand=command(pm,cmd,"disable-user");
        uninstallCommand=command(pm,cmd,"uninstall");defaultStateCommand=command(pm,cmd,"default-state");
        enable=!enableCommand.isEmpty();disable=!disableCommand.isEmpty();
        uninstall=!uninstallCommand.isEmpty();defaultState=!defaultStateCommand.isEmpty();
        resolve=command(pm,cmd,"resolve-activity");home=command(pm,cmd,"set-home-activity");
        roleHome=scopedRole(role,"add-role-holder")?"cmd role add-role-holder":"";
        homeSingleUser=home.isEmpty()?unscopedCommand(pm,cmd,"set-home-activity"):"";
        restore=command(pm,cmd,"install-existing");
    }
    boolean canSetHome(){return !home.isEmpty() || !roleHome.isEmpty() || !homeSingleUser.isEmpty();}
    String enabledCommand(int state){switch(state){case 0:return defaultStateCommand;case 1:return enableCommand;case 2:return disableExactCommand;case 3:return disableCommand;case 4:return untilUsedCommand;default:return "";}}
    boolean supports(AppOperations.Action action){
        switch(action){case ENABLE:return enable;case DISABLE:return disable && enable;case UNINSTALL:return uninstall;case RESTORE:return !restore.isEmpty();default:return false;}
    }
    private static String command(String pm,String cmd,String name){
        return scoped(cmd,name)?"cmd package "+name:scoped(pm,name)?"pm "+name:"";
    }
    private static String unscopedCommand(String pm,String cmd,String name){
        return !signature(cmd,name).isEmpty()?"cmd package "+name:!signature(pm,name).isEmpty()?"pm "+name:"";
    }
    private static boolean scopedRole(String role,String name){
        if(role==null || role.isEmpty())return false;
        Matcher match=Pattern.compile("(?m)^([ \\t]*)(?:(?i:usage):[ \\t]*)?(?:cmd[ \\t]+role[ \\t]+)?"+Pattern.quote(name)+"(?=[ \\t]|$)([^\\r\\n]*)").matcher(role);
        if(!match.find())return false;
        StringBuilder signature=new StringBuilder(match.group(2));int indent=match.group(1).length();
        for(String line:role.substring(match.end()).split("\\r?\\n")){
            if(line.trim().isEmpty())continue;
            int width=0;while(width<line.length() && Character.isWhitespace(line.charAt(width)))width++;
            if(width<=indent)break;
            signature.append(' ').append(line.trim());
        }
        return signature.toString().contains("--user");
    }
    interface Query {String run(String command) throws Exception;}
    /** Only help probes accept nonzero exits with a usable signature; writes remain strict. */
    static String permissionHelp(String tool,Query query) throws Exception {
        String operation;
        if("pm".equals(tool))operation="grant";
        else if("appops".equals(tool))operation="set";
        else throw new IllegalArgumentException("Unsupported permission tool");
        String output="";
        for(String probe:new String[]{tool+" help",tool}){
            AdbController.CommandFailure failure=null;
            try{output=query.run(probe);}catch(AdbController.CommandFailure refused){failure=refused;output=refused.output;}
            boolean usable=!signature(output,operation).isEmpty();
            DiagnosticLog.info("home_guard.help","tool="+tool+" probe="+(probe.equals(tool)?"usage":"help")
                    +" exit="+(failure==null?0:failure.exit)+" usable="+usable);
            if(usable)return output;
            // Old appops recognizes no help subcommand. Retry only this read-only syntax case.
            if(probe.endsWith(" help") && Pattern.compile("(?is).*\\bunknown command\\b[^\\r\\n]*\\bhelp\\b.*").matcher(output).matches())continue;
            if(failure!=null)throw failure;
            break;
        }
        throw new java.io.IOException("系统帮助未确认 "+tool+" "+operation+" 命令");
    }
    static String userOption(String help,String name,int sdk,int user) throws java.io.IOException {
        String signature=signature(help,name);
        if(signature.contains("--user"))return " --user "+user;
        if(!signature.isEmpty() && sdk<=23 && user==0)return "";
        throw new java.io.IOException("此授权命令无法核对目标用户");
    }
    private static boolean scoped(String help,String name){return signature(help,name).contains("--user");}
    private static String signature(String help,String name){
        Matcher match=Pattern.compile("(?m)^([ \\t]*)(?:(?i:usage):[ \\t]*)?(?:(?:pm|appops)[ \\t]+)?"+Pattern.quote(name)+"(?=[ \\t]|$)([^\\r\\n]*)").matcher(help);
        if(!match.find())return "";
        StringBuilder signature=new StringBuilder(match.group(2));int indent=match.group(1).length();
        for(String line:help.substring(match.end()).split("\\r?\\n")){
            if(line.trim().isEmpty())continue;
            int width=0;while(width<line.length() && Character.isWhitespace(line.charAt(width)))width++;
            if(width<=indent || line.trim().matches("(?:(?i:usage):\\s*)?(?:(?:pm|appops)\\s+)?[a-z][a-z0-9-]*(?:\\s.*)?"))break;
            signature.append(' ').append(line.trim());
        }
        return name+" "+signature;
    }
}
