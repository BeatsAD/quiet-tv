package home.quiet.tv;

/** Google TV shows both search results and the ordinary launcher in HomeActivity. */
final class GoogleHomeGuard {
    static final long CHECK_MS=1200;
    static final String ASSISTANT="com.google.android.katniss";
    private long openedAt=-1,until=-1;
    static boolean selected(String home){return home!=null && home.startsWith(HomeTakeoverPlan.GOOGLE+"/");}
    static boolean gateway(String pkg,String cls){
        return ASSISTANT.equals(pkg) || HomeTakeoverPlan.GOOGLE.equals(pkg)
                && (cls.endsWith(".LauncherDeepLink") || cls.endsWith(".LauncherDeepLinkActivity") || cls.startsWith("com.google.apps.tiktok.nav.gateway."));
    }
    boolean observe(String pkg,String cls,boolean home,long at){
        if(gateway(pkg,cls)){
            openedAt=at;until=at+5000;
            return true;
        }
        if(!home){clear();return false;}
        if(!protectedAt(at))return false;
        // Repeated HomeActivity windows during the same result must not extend the exception.
        until=Math.min(until,at+1500);
        return true;
    }
    boolean protectedAt(long at){return openedAt>=0 && at>=openedAt && at<until;}
    void clear(){openedAt=-1;until=-1;}

    static boolean covered(long visible,long at,long now,boolean stock){
        return stock && visible>0 && at>visible && now>=at && now-visible<=HomeGuardPolicy.MAX_AGE_MS;
    }
}
