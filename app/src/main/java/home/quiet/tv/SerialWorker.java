package home.quiet.tv;

import home.quiet.tv.core.QuietExecutors;
import java.util.concurrent.*;

/** One FIFO per owner. Delegates to {@link QuietExecutors} so idle threads expire cleanly. */
final class SerialWorker {
    private SerialWorker(){}
    static ThreadPoolExecutor create(String name,int seconds){
        return QuietExecutors.serial(name,seconds);
    }
    static ThreadPoolExecutor daemon(String name,int seconds){
        return QuietExecutors.serial(name,seconds);
    }
    /** Fixed-concurrency daemon pool whose threads all expire when idle. */
    static ThreadPoolExecutor pool(String name,int maxThreads,int seconds){
        return QuietExecutors.pool(name,maxThreads,seconds);
    }
    static ThreadPoolExecutor create(ThreadFactory factory,int seconds){
        return QuietExecutors.create(factory,seconds);
    }
}
