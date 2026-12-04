package home.quiet.tv;

/** Measure each layer on its own vsync clock so a slow sky needn't stall the Dock. */
final class WeatherCadence {
    static final long FAST=16_666_667L, NORMAL=33_333_333L;
    private final boolean capable;
    private long previous,retryAfter;
    private int samples,late,retrySeconds=5;

    WeatherCadence(float refreshHz){capable=refreshHz>=59;}

    long interval(long stamp,boolean moving){
        if(!capable||!moving){
            previous=0;samples=late=0;
            return NORMAL;
        }
        long gap=stamp-previous;
        previous=stamp;
        if(stamp<retryAfter)return NORMAL;
        if(gap<=0||gap>500_000_000L){samples=late=0;return FAST;}
        // Count late frames, not elapsed slots. One shader compilation must not demote the scene.
        if(gap>FAST*3/2)late++;
        if(++samples>=90){
            if(late>=12){
                retryAfter=stamp+retrySeconds*1_000_000_000L;
                retrySeconds=Math.min(40,retrySeconds*2);
            }else retrySeconds=5;
            samples=late=0;
        }
        return stamp<retryAfter?NORMAL:FAST;
    }
}
