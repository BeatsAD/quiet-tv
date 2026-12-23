package home.quiet.tv;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A transport error or cancellation never proves that the firmware refused HOME. */
final class DesktopRoutePolicy {
    // Fingerprints contain colons. Old records omit the proxy package before its version.
    private static final Pattern REVISION=Pattern.compile("(.+):([0-9]+):(true|false):([^:]*):(-?[0-9]+):(-?[0-9]+):(?:([^:]+):)?(-?[0-9]+)");
    private static final String[] FIELDS={"firmware","build","declaresHome","homeComponent","homeVersion","vendorVersion","proxyPackage","proxyVersion"};

    static final class RevisionCheck {
        final List<String> changes=new ArrayList<>();
        final boolean versionsOnly;

        RevisionCheck(String saved,String current){
            if(saved.equals(current)){versionsOnly=false;return;}
            Matcher before=REVISION.matcher(saved),now=REVISION.matcher(current);
            if(!before.matches()||!now.matches()){
                changes.add(saved.isEmpty()?"missing":"unreadable");
                versionsOnly=false;
                return;
            }
            boolean compatible=true;
            for(int i=1;i<=FIELDS.length;i++){
                String field=FIELDS[i-1],old=before.group(i),value=now.group(i);
                boolean same=old==null?value==null:old.equals(value);
                if(!same)changes.add(field);
                if("build".equals(field)||"homeVersion".equals(field)){
                    try{
                        long previous=Long.parseLong(old),next=Long.parseLong(value);
                        compatible&=previous>0 && (same||next>previous);
                    }catch(NumberFormatException invalid){compatible=false;}
                }else if(!same)compatible=false;
            }
            versionsOnly=compatible&&!changes.isEmpty();
        }
    }

    static RevisionCheck checkRevision(String saved,String current,String legacyCurrent){
        RevisionCheck direct=new RevisionCheck(saved,current);
        if(direct.versionsOnly || saved.equals(current) || legacyCurrent==null || legacyCurrent.isEmpty())return direct;
        RevisionCheck legacy=new RevisionCheck(saved,legacyCurrent);
        return legacy.versionsOnly?legacy:direct;
    }

    /** Only our increasing build number may change; firmware, HOME and helper identities must match. */
    static boolean upgradeCompatible(String previous,String current,String fingerprint,long build){
        String prefix=fingerprint+":";
        if(fingerprint.isEmpty() || !previous.startsWith(prefix))return false;
        int end=previous.indexOf(':',prefix.length());if(end<0)return false;
        try{
            long old=Long.parseLong(previous.substring(prefix.length(),end));
            return old>0 && old<build && current.equals(prefix+build+previous.substring(end));
        }catch(NumberFormatException invalid){return false;}
    }
    static boolean upgradeCompatible(String previous,String current,String legacyCurrent,String fingerprint,long build){
        return upgradeCompatible(previous,current,fingerprint,build)
                || !legacyCurrent.isEmpty() && upgradeCompatible(previous,legacyCurrent,fingerprint,build);
    }
    enum Result { DIRECT, RETAINED, UNSUPPORTED, UNKNOWN, CANCELLED }
    static boolean fallback(Result result,boolean active,boolean connected,boolean paused){
        return active && connected && !paused && (result==Result.RETAINED || result==Result.UNSUPPORTED);
    }
    static boolean preserve(boolean explicit,boolean disableVerified,boolean selected,boolean observing){
        return explicit || selected && (observing || !disableVerified);
    }
    static boolean bridgeCandidate(String manufacturer,String brand,int sdk,boolean legacy){
        return HomeGuardPolicy.supported(manufacturer,brand,sdk,legacy) && HomeGuardPolicy.coocaa(manufacturer,brand);
    }
    static boolean bridgeAllowed(boolean enabled,boolean matched,boolean canShow,boolean otherHelper,
                                 long uptime,boolean consumed){
        return enabled && matched && canShow && !otherHelper && uptime>=0
                && uptime<HomeGuardPolicy.BOOT_WINDOW_MS && !consumed;
    }
    private DesktopRoutePolicy(){}
}
