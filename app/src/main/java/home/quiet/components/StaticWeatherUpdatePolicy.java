package home.quiet.components;

import java.util.concurrent.TimeUnit;

final class StaticWeatherUpdatePolicy {
    static final long HOUR=TimeUnit.HOURS.toMillis(1),DAY=24*HOUR;
    private static final long RESERVE=32L*1024*1024;

    private StaticWeatherUpdatePolicy(){}

    static long delay(boolean ready,long now,long lastCheck,long retryAt){
        if(!ready)return Long.MAX_VALUE;
        if(retryAt>0)return Math.max(0,Math.min(DAY,retryAt-now));
        if(lastCheck<=0||lastCheck>now)return 0;
        return Math.max(0,lastCheck+DAY-now);
    }

    static long backoff(int failures){return failures<=1?HOUR:failures==2?6*HOUR:DAY;}

    static boolean hasSpace(long available,long bytes,long expanded){
        return available>=bytes+expanded+RESERVE;
    }
}
