package cn.cxits.amenhancer;

import android.os.Bundle;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Observes scoped HTTP calls at the independently audited Apple 6.5.3
 * dispatcher worker / synchronous execute boundary. Call creation, enqueue,
 * and actual execution are separate observations. This is not a socket or
 * HTTP/2 stream counter. No dispatcher, client, callback or request is changed.
 * Weak identity keys retain neither host calls nor their authentication state.
 */
final class ContentLanguageHttpConcurrency {
    private static final int MAX_TRACKED = 512;
    private static final String RUN_TOKEN = "am.content.http.run";
    private static final String ENQUEUE_TOKEN = "am.content.http.enqueue";
    private static final Object gate = new Object();
    private static final ReferenceQueue<Object> collected = new ReferenceQueue<>();
    private static final Map<CallKey, Token> calls = new HashMap<>();
    private static final AtomicBoolean attempted = new AtomicBoolean();
    private static final AtomicLong created = new AtomicLong(), enqueued = new AtomicLong();
    private static final AtomicLong started = new AtomicLong(), completed = new AtomicLong();
    private static final AtomicLong asyncStarted = new AtomicLong(), syncStarted = new AtomicLong();
    private static final AtomicLong preRunFailed = new AtomicLong(), gcUnstarted = new AtomicLong();
    private static final AtomicLong trackingDropped = new AtomicLong(), hookErrors = new AtomicLong();
    private static final AtomicInteger active = new AtomicInteger(), peak = new AtomicInteger();
    private static volatile Class<?> callType;
    private static volatile boolean ready;

    private ContentLanguageHttpConcurrency() {}

    private static final class CallKey extends WeakReference<Object> {
        final int hash;
        CallKey(Object value, ReferenceQueue<Object> queue) {
            super(value, queue); hash = System.identityHashCode(value);
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof CallKey)) return false;
            Object value = get();
            return value != null && value == ((CallKey) other).get();
        }
    }

    private static final class Token {
        final CallKey key;
        // 0 = created/queued, 1 = actually executing, 2 = terminal.
        final AtomicInteger phase = new AtomicInteger();
        final AtomicBoolean enqueued = new AtomicBoolean();
        Token(CallKey key) { this.key = key; }
    }

    /** Called only after the known w8.k / Gi / Ki.e profile passed its checks. */
    static void install(ClassLoader loader) {
        if (!attempted.compareAndSet(false, true)) return;
        try {
            Class<?> call = Class.forName("Ki.e", false, loader);
            Class<?> async = Class.forName("Ki.e$a", false, loader);
            Class<?> callback = Class.forName("Gi.f", false, loader);
            Field owner = async.getDeclaredField("c");
            Method run = async.getDeclaredMethod("run");
            Method execute = call.getDeclaredMethod("f");
            Method enqueue = call.getDeclaredMethod("W", callback);
            if (owner.getType() != call || Modifier.isStatic(owner.getModifiers())
                    || run.getReturnType() != void.class || Modifier.isStatic(run.getModifiers())
                    || !execute.getReturnType().getName().equals("Gi.D") || Modifier.isStatic(execute.getModifiers())
                    || enqueue.getReturnType() != void.class || Modifier.isStatic(enqueue.getModifiers()))
                throw new IllegalStateException("HTTP execution ABI mismatch");
            owner.setAccessible(true);
            XposedBridge.hookMethod(run, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        Token token = enter(owner.get(p.thisObject), false);
                        if (token != null) p.setObjectExtra(RUN_TOKEN, token);
                    } catch (Throwable ignored) { hookErrors.incrementAndGet(); }
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    finishExtra(p, RUN_TOKEN);
                }
            });
            XposedBridge.hookMethod(execute, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        Token token = enter(p.thisObject, true);
                        if (token != null) p.setObjectExtra(RUN_TOKEN, token);
                    } catch (Throwable ignored) { hookErrors.incrementAndGet(); }
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    finishExtra(p, RUN_TOKEN);
                }
            });
            XposedBridge.hookMethod(enqueue, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        Token token = lookup(p.thisObject);
                        if (token == null || token.phase.get() != 0) return;
                        p.setObjectExtra(ENQUEUE_TOKEN, token);
                    } catch (Throwable ignored) { hookErrors.incrementAndGet(); }
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object value = p.getObjectExtra(ENQUEUE_TOKEN);
                        if (!(value instanceof Token)) return;
                        Token token = (Token) value;
                        if (!p.hasThrowable()) {
                            if (token.enqueued.compareAndSet(false, true)) enqueued.incrementAndGet();
                            return;
                        }
                        if (token.phase.compareAndSet(0, 2)) {
                            preRunFailed.incrementAndGet(); remove(token);
                        }
                    } catch (Throwable ignored) { hookErrors.incrementAndGet(); }
                }
            });
            callType = call;
            ready = true;
        } catch (Throwable ignored) {
            // Optional observation must not disable the existing language hooks.
            ready = false; hookErrors.incrementAndGet();
        }
    }

    /** Only RequestHooks may mark a successfully returned, validated scoped call. */
    static void mark(Object call) {
        try {
            if (!ready || call == null || !callType.isInstance(call)) return;
            synchronized (gate) {
                reap();
                CallKey probe = new CallKey(call, null);
                if (calls.containsKey(probe)) return;
                if (calls.size() >= MAX_TRACKED) { trackingDropped.incrementAndGet(); return; }
                CallKey key = new CallKey(call, collected);
                calls.put(key, new Token(key)); created.incrementAndGet();
            }
        } catch (Throwable ignored) { hookErrors.incrementAndGet(); }
    }

    private static Token lookup(Object call) {
        if (!ready || call == null || !callType.isInstance(call)) return null;
        synchronized (gate) { reap(); return calls.get(new CallKey(call, null)); }
    }

    private static Token enter(Object call, boolean synchronous) {
        Token token = lookup(call);
        if (token == null || !token.phase.compareAndSet(0, 1)) return null;
        started.incrementAndGet();
        (synchronous ? syncStarted : asyncStarted).incrementAndGet();
        int count = active.incrementAndGet(), previous;
        do { previous = peak.get(); if (count <= previous) break; }
        while (!peak.compareAndSet(previous, count));
        return token;
    }

    private static void finishExtra(XC_MethodHook.MethodHookParam p, String key) {
        try {
            Object value = p.getObjectExtra(key);
            if (!(value instanceof Token)) return;
            Token token = (Token) value;
            if (token.phase.compareAndSet(1, 2)) {
                active.decrementAndGet(); completed.incrementAndGet(); remove(token);
            }
        } catch (Throwable ignored) { hookErrors.incrementAndGet(); }
    }

    private static void remove(Token token) {
        synchronized (gate) { if (calls.get(token.key) == token) calls.remove(token.key); }
    }

    /** Caller holds gate. An abandoned factory result never becomes a running call. */
    private static void reap() {
        CallKey key;
        while ((key = (CallKey) collected.poll()) != null) {
            Token token = calls.remove(key);
            if (token != null && token.phase.compareAndSet(0, 2)) gcUnstarted.incrementAndGet();
        }
    }

    static Bundle diagnostics() {
        Bundle result = new Bundle();
        result.putBoolean("ready", ready);
        result.putString("basis", "scoped_dispatcher_run_sync_execute");
        result.putString("profile", "apple653");
        result.putLong("created", created.get()); result.putLong("enqueued", enqueued.get());
        result.putLong("started", started.get()); result.putLong("completed", completed.get());
        result.putLong("asyncStarted", asyncStarted.get()); result.putLong("syncStarted", syncStarted.get());
        result.putInt("active", active.get()); result.putInt("peak", peak.get());
        result.putLong("preRunFailed", preRunFailed.get()); result.putLong("gcUnstarted", gcUnstarted.get());
        result.putLong("trackingDropped", trackingDropped.get()); result.putLong("hookErrors", hookErrors.get());
        synchronized (gate) {
            reap(); int queued = 0, pending = 0;
            for (Token token : calls.values()) if (token.phase.get() == 0) {
                if (token.enqueued.get()) queued++; else pending++;
            }
            result.putInt("queued", queued); result.putInt("createdPending", pending);
            result.putInt("tracked", calls.size());
        }
        return result;
    }
}
