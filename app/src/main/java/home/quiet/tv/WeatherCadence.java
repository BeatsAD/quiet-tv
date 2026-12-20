package home.quiet.tv;

/** Measure each layer on its own vsync clock so a slow sky needn't stall the Dock. */
final class WeatherCadence {
    static final long FAST=16_666_667L, NORMAL=33_333_333L;
    private static final long NAVIGATION=50_000_000L;
    private final boolean capable;
    private final long twoVsyncs;
    private volatile long navigationUntil,pageStartUntil;
    private long previous,retryAfter;
    private int samples,late,retrySeconds=5;

    WeatherCadence(float refreshHz){
        capable=refreshHz>=59;
        twoVsyncs=refreshHz>=24?Math.round(2e9/refreshHz):2*NORMAL;
    }

    // HOME reports 200 ms for keys and the animation duration (420 ms) for page turns.
    // Publish deadlines from the UI thread without posting work for each key repeat.
    void interaction(long now,int durationMs){
        if(durationMs>200)pageStartUntil=now+twoVsyncs;
        navigationUntil=Math.max(navigationUntil,now+durationMs*1_000_000L);
    }

    boolean navigating(long stamp){return stamp<navigationUntil;}

    boolean yieldPageStart(long stamp,long submitted){
        // Defer a fresh frame only. A due frame already runs after HOME's
        // submission. Use the same half-millisecond tolerance as the vsync gate.
        return stamp<pageStartUntil&&stamp-submitted<NAVIGATION-500_000L;
    }

    // HOME can still be submitting the first rows at +12 ms on a 60 Hz TV.
    // Leave the end of this vsync to weather without changing its presentation clock.
    long navigationDrawAtMs(long stamp){
        long delay=capable&&twoVsyncs>=30_000_000L?13_000_000L:Math.min(8_000_000L,twoVsyncs/4);
        return (stamp+delay)/1_000_000L;
    }

    long navigationInterval(boolean lightLoad){
        previous=0;samples=late=0;
        return lightLoad?2*NORMAL:NAVIGATION;
    }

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
