package home.quiet.tv;

/** Output ceilings, independent of the cloud renderer's finer sampling budget. */
final class WeatherPerformance {
    static final int STATIC=-2, ECONOMY=-1, LOW=0, STANDARD=1, HD=2, ULTRA=3;
    static final String[] MODES={"auto","smooth","standard","hd","ultra"};
    static final String[] LABELS={"自动","流畅","标准","高清","超清"};
    static boolean valid(String mode){
        for(String value:MODES)if(value.equals(mode))return true;
        return false;
    }
    static int limit(String mode,int width,boolean nativeSurface){
        int available=width>=3840&&nativeSurface?ULTRA:width>=1920?HD:STANDARD;
        for(int i=1;i<MODES.length;i++)if(MODES[i].equals(mode))return Math.min(i-1,available);
        return available;
    }
    static int width(int tier){return tier==ULTRA?3840:tier==HD?1920:tier==STANDARD?1280:960;}

    private int slow,severe,stable;
    private long retryAt;
    void reset(){slow=severe=stable=0;}
    // One sample per second of visible animation. Ignore deliberate input pauses
    // for GPU throughput, but count missed UI deadlines even while navigating.
    int sample(int tier,int limit,double fps,double uiMiss,boolean interacting,long now){
        if(tier>limit){reset();return limit;}
        // Even at 540p, expensive glass composition can starve remote input.
        // Halve both clocks before giving up live weather.
        boolean economy=tier==ECONOMY;
        // Give up UHD if the extra pixels cost the smooth motion that qualified it.
        int minimum=tier==ULTRA?48:economy?12:24;
        boolean strained=uiMiss>.18||!interacting&&fps<minimum;
        slow=strained?slow+1:0;
        severe=economy&&(uiMiss>.32||!interacting&&fps<9)?severe+1:0;
        if(severe>=10)return STATIC;
        if(!economy&&slow>=2){
            reset();retryAt=now+60000;
            return tier-1;
        }
        // Only try native UHD once HD has sustained near-60 fps.
        boolean spare=!interacting&&uiMiss<.06&&fps>=(tier==HD?54:economy?13:28);
        // An isolated missed deadline costs a few good windows. Never promote
        // during input, sustained pressure, or the cooldown after a downgrade.
        if(strained||interacting)stable=0;
        else stable=spare?Math.min(25,stable+1):Math.max(0,stable-2);
        if(tier<limit&&spare&&stable>=25&&now>=retryAt){reset();return tier+1;}
        return tier;
    }
}
