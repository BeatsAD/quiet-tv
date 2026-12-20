package home.quiet.tv.core;

import android.os.Process;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Shared executor factories for bounded, idle-expiring daemon pools.
 * Keeps thread creation uniform across TV UI, storage and network subsystems.
 */
public final class QuietExecutors {
    private QuietExecutors() {}

    /** Single-thread FIFO daemon pool whose thread exits after {@code idleSeconds}. */
    public static ThreadPoolExecutor serial(String name, int idleSeconds) {
        return pool(name, 1, idleSeconds);
    }

    /** Single-thread background-priority FIFO daemon pool safe to use in JVM unit tests. */
    public static ThreadPoolExecutor backgroundSerial(String name, int idleSeconds) {
        ThreadFactory factory = task -> {
            Thread thread = new Thread(() -> {
                applyBackgroundPriority();
                task.run();
            }, name);
            thread.setDaemon(true);
            return thread;
        };
        return create(factory, idleSeconds);
    }

    /** Fixed-concurrency daemon pool whose threads all expire when idle. */
    public static ThreadPoolExecutor pool(String name, int maxThreads, int idleSeconds) {
        ThreadFactory factory = task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        };
        return create(factory, maxThreads, idleSeconds);
    }

    /** Independent foreground batches, with no threads kept alive between bursts. */
    public static ThreadPoolExecutor foregroundPool(String name) {
        int count = Math.min(4, Runtime.getRuntime().availableProcessors());
        return create(task -> {
            Thread thread = new Thread(() -> {
                try { Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE); }
                catch (RuntimeException ignored) { /* JVM tests have no Android scheduler. */ }
                task.run();
            }, name);
            thread.setDaemon(true);
            return thread;
        }, count, 15);
    }

    /** A null pool selects the same operation in order on the calling thread. */
    public static void forEachIndex(ThreadPoolExecutor pool,int count,java.util.function.IntConsumer load){
        int threads=pool==null?1:pool.getMaximumPoolSize();
        if(threads==1){
            for(int i=0;i<count;i++)load.accept(i);
            return;
        }
        java.util.concurrent.atomic.AtomicInteger next=new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.Callable<Void> worker=()->{
            for(int i;(i=next.getAndIncrement())<count;)load.accept(i);
            return null;
        };
        try{
            // Future.get propagates failures instead of releasing the loader with a partial catalog.
            for(java.util.concurrent.Future<Void> result:pool.invokeAll(java.util.Collections.nCopies(threads,worker)))
                result.get();
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }catch(java.util.concurrent.ExecutionException e){
            throw new IllegalStateException(e.getCause());
        }
    }

    /** Single-thread FIFO pool backed by the caller-supplied {@link ThreadFactory}. */
    public static ThreadPoolExecutor create(ThreadFactory factory, int idleSeconds) {
        return create(factory, 1, idleSeconds);
    }

    private static ThreadPoolExecutor create(ThreadFactory factory, int count, int idleSeconds) {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                count, count, idleSeconds, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), factory);
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    /** Single-thread daemon scheduler for delayed or periodic tasks. */
    public static ScheduledExecutorService scheduled(String name) {
        ThreadFactory factory = task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        };
        return new ScheduledThreadPoolExecutor(1, factory);
    }

    private static void applyBackgroundPriority() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        } catch (RuntimeException ignored) {
            // Pure JVM unit tests load Android stub jars without Process implementation.
        }
    }
}
