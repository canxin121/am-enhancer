package cn.cxits.amenhancer;

import android.os.Bundle;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Apple 6.5.3-only metadata HTTP dispatch isolation. Its audited dispatcher
 * hard-codes a five-call per-host limit. Sixteen normal client copies retain the
 * existing connection pool, authentication, interceptors, TLS and timeouts,
 * while each receives a new independent dispatcher. The original client and
 * dispatcher are never changed. Existing foreground transport limits remain
 * authoritative. No request, callback, response or audio object is rewritten.
 */
final class ContentLanguageHttpClientPool {
    private static final int CLIENTS = 16, BASES = 4;
    private static final Pattern UUID_TOKEN = Pattern.compile(
        "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Object gate = new Object();
    private static final ReferenceQueue<Object> collected = new ReferenceQueue<>();
    private static final LinkedHashMap<ClientKey, Build> pools = new LinkedHashMap<>(4, 0.75f, true);
    private static final AtomicBoolean attempted = new AtomicBoolean();
    private static final AtomicLong poolBuilds = new AtomicLong(), routeCount = new AtomicLong(), routeFailures = new AtomicLong();
    private static volatile boolean supported;
    private static Class<?> clientType, callType;
    private static Method copyFactory, newCall;
    private static Constructor<?> clientConstructor, dispatcherConstructor;
    private static Field builderDispatcher;

    private ContentLanguageHttpClientPool() {}

    /** Eligibility stays tied to the exact registered module scope, never a URL guess. */
    static boolean moduleScope(String token, boolean registered, boolean automatic, boolean editorial, boolean closed) {
        return registered && !automatic && !editorial && !closed && token != null && UUID_TOKEN.matcher(token).matches();
    }

    static void install(ClassLoader loader) {
        if (!attempted.compareAndSet(false, true)) return;
        try {
            Class<?> client = Class.forName("Gi.y", false, loader);
            Class<?> builder = Class.forName("Gi.y$a", false, loader);
            Class<?> dispatcher = Class.forName("Gi.n", false, loader);
            Class<?> request = Class.forName("Gi.A", false, loader);
            Class<?> call = Class.forName("Ki.e", false, loader);
            Method copy = client.getDeclaredMethod("c");
            Method factory = client.getDeclaredMethod("a", request);
            Field slot = builder.getDeclaredField("a");
            Constructor<?> construct = client.getDeclaredConstructor(builder);
            Constructor<?> dispatch = dispatcher.getDeclaredConstructor();
            if (copy.getReturnType() != builder || Modifier.isStatic(copy.getModifiers())
                    || factory.getReturnType() != call || Modifier.isStatic(factory.getModifiers())
                    || slot.getType() != dispatcher || Modifier.isStatic(slot.getModifiers()))
                throw new IllegalStateException("Metadata client-copy ABI mismatch");
            copy.setAccessible(true); slot.setAccessible(true);
            construct.setAccessible(true); dispatch.setAccessible(true);
            clientType = client; callType = call; copyFactory = copy; newCall = factory;
            clientConstructor = construct; dispatcherConstructor = dispatch; builderDispatcher = slot;
            supported = true;
        } catch (Throwable ignored) { supported = false; routeFailures.incrementAndGet(); }
    }

    private static final class ClientKey extends WeakReference<Object> {
        final int hash;
        ClientKey(Object value, ReferenceQueue<Object> queue) { super(value, queue); hash = System.identityHashCode(value); }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof ClientKey)) return false;
            Object value = get(); return value != null && value == ((ClientKey) other).get();
        }
    }
    private static final class Pool {
        final Object[] clients;
        final AtomicInteger next = new AtomicInteger();
        Pool(Object[] clients) { this.clients = clients; }
        Object next() { return clients[next.getAndIncrement() & (CLIENTS - 1)]; }
    }
    private static final class Build {
        final FutureTask<Pool> task;
        volatile Pool ready;
        Build(Object original) { task = new FutureTask<>(() -> { ready = build(original); return ready; }); }
    }

    /** Reflection allocates configuration copies only; caller never holds gate. */
    private static Pool build(Object original) throws Exception {
        Object[] clients = new Object[CLIENTS];
        for (int i = 0; i < clients.length; i++) {
            Object builder = copyFactory.invoke(original);
            builderDispatcher.set(builder, dispatcherConstructor.newInstance());
            clients[i] = clientConstructor.newInstance(builder);
            if (!clientType.isInstance(clients[i]) || clients[i] == original)
                throw new IllegalStateException("Metadata copy did not produce an independent client");
        }
        poolBuilds.incrementAndGet(); return new Pool(clients);
    }

    private static Pool pool(Object original) throws Exception {
        Build selected;
        synchronized (gate) {
            reap(); ClientKey probe = new ClientKey(original, null); selected = pools.get(probe);
            if (selected == null) {
                while (pools.size() >= BASES) pools.remove(pools.keySet().iterator().next());
                selected = new Build(original); pools.put(new ClientKey(original, collected), selected);
            }
        }
        // Exactly one caller builds; followers only await finite configuration
        // construction. No monitor is held and no HTTP is performed here.
        selected.task.run();
        return selected.task.get(5, TimeUnit.SECONDS);
    }

    /** Caller has independently verified moduleScope and the exact final GET. */
    static void route(XC_MethodHook.MethodHookParam parameter, Method factory) {
        if (!supported || parameter == null || !newCall.equals(factory)
                || !clientType.isInstance(parameter.thisObject)) return;
        try {
            Pool selected = pool(parameter.thisObject);
            Object result = XposedBridge.invokeOriginalMethod(newCall, selected.next(), parameter.args);
            if (result == null || !callType.isInstance(result)) throw new IllegalStateException("Metadata factory returned an unexpected call");
            parameter.setResult(result); routeCount.incrementAndGet();
        } catch (Throwable failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            routeFailures.incrementAndGet();
            // No HTTP has been enqueued by this factory. Preserve the original
            // invocation and its error semantics if a copy cannot be created.
        }
    }

    private static void reap() {
        ClientKey key; while ((key = (ClientKey) collected.poll()) != null) pools.remove(key);
    }

    static Bundle diagnostics() {
        Bundle result = new Bundle(); result.putBoolean("supported", supported);
        result.putInt("poolSize", CLIENTS); result.putLong("poolBuilds", poolBuilds.get());
        result.putLong("routeCount", routeCount.get()); result.putLong("routeFailures", routeFailures.get());
        synchronized (gate) {
            reap(); int ready = 0, pending = 0;
            for (Map.Entry<ClientKey, Build> entry : pools.entrySet()) {
                if (entry.getValue().ready != null) ready++;
                else if (!entry.getValue().task.isDone()) pending++;
            }
            result.putBoolean("poolReady", supported && ready != 0); result.putInt("clientPools", ready);
            result.putInt("pendingBuilds", pending);
        }
        return result;
    }
}
