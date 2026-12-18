package indi.etern.musichud.client.audio;

import lombok.Getter;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

public enum SoundEngineState {
    LOADING, RUNNING, SHUTDOWN;

    private static final ReentrantLock STATE_LOCK = new ReentrantLock();
    private static final Condition STATE_CHANGED = STATE_LOCK.newCondition();

    @Getter
    private static volatile SoundEngineState current = SHUTDOWN;

    /** Reloading invalidates all existing OpenAL sources and buffers. */
    private static final AtomicLong reloadGeneration = new AtomicLong();

    public static void setCurrent(SoundEngineState state) {
        STATE_LOCK.lock();
        try {
            current = state;
            STATE_CHANGED.signalAll();
        } finally {
            STATE_LOCK.unlock();
        }
    }

    /** Block until the engine is no longer reloading (interruptible). */
    public static void awaitNotLoading() throws InterruptedException {
        STATE_LOCK.lock();
        try {
            while (current == LOADING) {
                STATE_CHANGED.await();
            }
        } finally {
            STATE_LOCK.unlock();
        }
    }

    public static long getReloadGeneration() {
        return reloadGeneration.get();
    }

    public static void onReload() {
        reloadGeneration.incrementAndGet();
    }
}
