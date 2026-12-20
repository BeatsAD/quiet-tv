package home.quiet.tv;

/** Pure timing rules shared by the scheduler and transfer tests. */
final class UpdatePolicy {
    static final long DAY=24*60*60*1000L,FAILURE_DELAY=30*60*1000L;
    static boolean due(long now,long success,long failure){
        return (success==0||now<success||now-success>=DAY)&&(failure==0||now<failure||now-failure>=FAILURE_DELAY);
    }
    static boolean nearlyDone(long downloaded,long total){return total>0&&downloaded>0&&(downloaded>=total-total/20||(downloaded>=total/2&&total-downloaded<=512*1024));}
    static final class Speed {
        private final long initialAt,initialBytes;
        private long started,bytes;private int slow;
        Speed(long now,long downloaded){initialAt=now;initialBytes=downloaded;started=now;bytes=downloaded;}
        boolean switchSource(long now,long downloaded,long total){
            if(nearlyDone(downloaded,total))return false;
            long elapsed=now-started;
            if(elapsed>=3000){
                slow=(downloaded-bytes)*1000/Math.max(1,elapsed)<250*1024?slow+1:0;
                started=now;bytes=downloaded;
            }
            long totalElapsed=now-initialAt;
            boolean overallSlow=totalElapsed>=8000&&(downloaded-initialBytes)*1000/Math.max(1,totalElapsed)<200*1024;
            return slow>=2||overallSlow;
        }
    }
}
