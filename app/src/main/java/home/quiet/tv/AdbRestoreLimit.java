package home.quiet.tv;

/** Called under the restore lock. Timings use elapsed realtime, independent of log recording. */
final class AdbRestoreLimit {
    static final long STABLE_MS=10000, RETRY_MS=60000;
    private final long[] writes=new long[3];
    private int count;
    private long enabledSince=-1;
    volatile boolean limited;

    void reset(){count=0;enabledSince=-1;limited=false;}
    long enabled(long now){
        if(!limited)return 0;
        if(enabledSince<0)enabledSince=now;
        long remaining=STABLE_MS-(now-enabledSince);
        if(remaining>0)return remaining;
        reset();return 0;
    }
    long delayBeforeWrite(long now){
        enabledSince=-1;
        if(count==writes.length && now-writes[0]<STABLE_MS)limited=true;
        if(limited)return Math.max(0,RETRY_MS-(now-writes[count-1]));
        return 0;
    }
    void wrote(long now){
        if(count==writes.length){count--;System.arraycopy(writes,1,writes,0,count);}
        writes[count++]=now;
    }
}
