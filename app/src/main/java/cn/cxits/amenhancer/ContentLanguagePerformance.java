package cn.cxits.amenhancer;

import android.os.Bundle;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded cumulative observations from the executing host DEX.
 * source_requests preserves the legacy HostSource counter (not a complete HTTP
 * count); shared_transport_peak is the process high-water mark of retained
 * host continuation permits shared by visible and automatic maintenance reads.
 * The historical foreground_transport_* fields remain compatibility aliases.
 * These permits are not a wire/socket HTTP concurrency measurement.
 * http_* uses scoped dispatcher-run/synchronous-execute lifetime. Async run
 * includes the observed callback parse; sync execute ends on return and does
 * not claim the lifetime of subsequently consumed response bodies or sockets.
 * Individual counters are exact atomic reads within the recorded sampling
 * interval. The entire set is deliberately not described as an atomic snapshot.
 */
final class ContentLanguagePerformance {
    static final String EVENT = "CONTENT_PERFORMANCE_SNAPSHOT";
    static final int MAX_CHARS = 2800;
    private static final long INTERVAL_MS = 2000;
    private static final AtomicLong nextAt = new AtomicLong(), sequence = new AtomicLong();
    private static final String[] NUMBERS = ("revision policy_epoch display_epoch revision_end policy_epoch_end display_epoch_end "
        + "projection_hits loaded_records visible_running visible_lanes visible_queued visible_fetches visible_activations visible_failures visible_host_waits auto_library_active auto_library_scanned auto_library_pages auto_library_fetches auto_library_cache_hits auto_library_aliases auto_library_activations auto_library_failures auto_library_host_waits source_archive_association_hits source_archive_representative_hits source_archive_misses source_archive_revision_rejects source_archive_row_rejects source_archive_writes source_archive_read_failures source_archive_write_failures native_revision_probes "
        + "visible_lyrics_queued visible_lyrics_fetches visible_lyrics_failures cache_bytes cache_quota cache_snapshot_hits cache_snapshot_fallbacks cache_snapshot_builds cache_restore_ms "
        + "source_requests name_cache_hits foreground_transport_leases foreground_transport_peak foreground_transport_limit shared_transport_leases shared_transport_peak shared_transport_limit visible_resource_limit "
        + "source_captures source_pages capability_responses inventory_validation_pages native_inventory_validations baseline_probes baseline_incomplete inventory_reclaimed_directories "
        + "http_created http_enqueued http_queued http_created_pending http_started http_completed http_active http_peak http_async_started http_sync_started http_tracking_dropped http_hook_errors "
        + "http_pool_size http_client_pools http_route_count http_route_failures").split(" ");
    private static final String[] FLAGS = ("audited storage_available storage_warning runtime_error library_reset_pending reset_persistence_failed "
        + "api_captured account_observer_ready scope_unchanged http_ready http_pool_ready auto_library_running auto_library_complete auto_library_waiting_host auto_library_waiting_foreground").split(" ");

    private ContentLanguagePerformance() {}

    /** Called by the existing host handshake; never performs logging I/O here. */
    static void report() {
        try {
            long start = SystemClock.elapsedRealtime(), due = nextAt.get();
            if (start < due || !nextAt.compareAndSet(due, start + INTERVAL_MS)) return;
            Bundle counters = ContentLanguageRuntime.performanceCounters();
            String detail = format(counters, ContentLanguageTrace.processInstance(), BuildStamp.ID, BuildStamp.COMMIT,
                sequence.incrementAndGet(), start, SystemClock.elapsedRealtime());
            // Only replaces one bounded slot. The existing diagnostic writer
            // performs Log.println/Provider event enqueue off the control thread.
            ContentLanguageTrace.offerPerformance(detail);
        } catch (Throwable ignored) {
            // Diagnostics cannot prevent the normal runtime identity handshake.
        }
    }

    static String format(Bundle counters, String instance, String build, String commit, long seq, long start, long end) {
        if (counters == null || instance == null || !instance.matches("[a-f0-9]{16,64}")
                || build == null || !build.matches("[a-f0-9]{64}")
                || commit == null || !commit.matches("[a-f0-9]{40}") || seq <= 0 || start < 0 || end < start)
            throw new IllegalArgumentException("Invalid performance snapshot identity");
        StringBuilder out = new StringBuilder("session=").append(instance).append(" build=").append(build)
            .append(" commit=").append(commit).append(" counters=process_total")
            .append(" snapshot_seq=").append(seq).append(" sample_start_ms=").append(start).append(" sample_end_ms=").append(end);
        for (String name : NUMBERS) {
            Object value = counters.get(name);
            if (value instanceof Long || value instanceof Integer)
                out.append(' ').append(name).append('=').append(((Number)value).longValue());
        }
        for (String name : FLAGS) {
            Object value = counters.get(name);
            if (value instanceof Boolean) out.append(' ').append(name).append('=').append(value);
        }
        if (out.length() > MAX_CHARS) throw new IllegalArgumentException("Performance snapshot exceeds bound");
        return out.toString();
    }
}
