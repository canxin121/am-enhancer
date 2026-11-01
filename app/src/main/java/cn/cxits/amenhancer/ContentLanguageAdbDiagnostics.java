package cn.cxits.amenhancer;
import java.util.*;
import java.util.regex.*;
/** Shell-only, read-only diagnostic formatting. Never exports arbitrary bundles or response bodies. */
final class ContentLanguageAdbDiagnostics {
    static final String BEGIN="AM_ENHANCER_CONTENT_BEGIN", END="AM_ENHANCER_CONTENT_END";
    static final int MAX_RECORDS=384, MAX_CHARS=192*1024;
    private static final Pattern PAIR=Pattern.compile("(?:^|\\s)([a-z][a-z0-9_]*)=([^\\s]+)");
    private static Set<String> set(String value){return new HashSet<>(Arrays.asList(value.split(" ")));}
    private static final Set<String> TOKENS=set("action cause field method outcome owner profile reason root_cause scope selection source stage state type");
    private static final Set<String> NUMBERS=set("accepted account_generation api attempt baseline_mask bytes changed_mask coalesced conflicts count critical_accepted critical_delivered critical_queue_dropped critical_queued critical_seen critical_sink_failures critical_suppressed delivered display_epoch duration_ms epoch event_types failed gaps http_status l_count limit loaded lyric_failed metadata_failed native_selections offset origin_elapsed_ms page pending phase pid policy_epoch processed pronunciation_count protocol query_count queue_dropped queued quota rejected responses revision scanned scope_revision script_count seen sink_failures status_code suppressed total translation_count verified");
    private static final Set<String> FLAGS=set("audited baseline_match body cache_hit changed closed complete current downloaded eligible final_ready force identity_match marker namespace_ready network network_allowed network_required observed offline permitted preserved pronunciation_available ready script_available server_verified translation_available visual_verified wifi_only");
    private static final Set<String> LANGUAGES=set("actual_language final_language language lyrics_language negotiated_language prior_language requested_language script_language selected_language");
    private static final Set<String> STOREFRONTS=set("source_storefront display_storefront actual_storefront");
    private static final Pattern EDITORIAL_PATH=Pattern.compile("/v1/editorial/\\{storefront\\}/(?:groupings(?:/\\{resource\\})?|editorial-items|(?:rooms|multirooms|multiplex)/\\{resource\\})");
    private static final Set<String> REFS=set("cursor job job_ref model request resource");
    private static final Set<String> IDENTITY=set("CONFIG_REFRESH_FAILED HOOK_LOADED HOST_EVENTS_DROPPED RUNTIME_BOUND RUNTIME_MISMATCH RUNTIME_RELOAD_REQUIRED SESSION_START");
    private static final Set<String> BUILDS=set("build commit installed");
    private static final Set<String> PERFORMANCE_NUMBERS=set("snapshot_seq sample_start_ms sample_end_ms revision_end policy_epoch_end display_epoch_end projection_hits loaded_records visible_running visible_lanes visible_queued visible_fetches visible_activations visible_failures visible_host_waits auto_library_active auto_library_scanned auto_library_pages auto_library_fetches auto_library_cache_hits auto_library_aliases auto_library_activations auto_library_failures auto_library_host_waits source_archive_association_hits source_archive_representative_hits source_archive_misses source_archive_revision_rejects source_archive_row_rejects source_archive_writes source_archive_read_failures source_archive_write_failures native_revision_probes visible_lyrics_queued visible_lyrics_fetches visible_lyrics_failures cache_bytes cache_quota cache_snapshot_hits cache_snapshot_fallbacks cache_snapshot_builds cache_restore_ms source_requests name_cache_hits foreground_transport_leases foreground_transport_peak foreground_transport_limit shared_transport_leases shared_transport_peak shared_transport_limit visible_resource_limit source_captures source_pages capability_responses inventory_validation_pages native_inventory_validations baseline_probes baseline_incomplete inventory_reclaimed_directories http_created http_enqueued http_queued http_created_pending http_started http_completed http_active http_peak http_async_started http_sync_started http_tracking_dropped http_hook_errors http_pool_size http_client_pools http_route_count http_route_failures");
    private static final Set<String> PERFORMANCE_FLAGS=set("storage_available storage_warning runtime_error library_reset_pending reset_persistence_failed api_captured account_observer_ready scope_unchanged http_ready http_pool_ready auto_library_running auto_library_complete auto_library_waiting_host auto_library_waiting_foreground");

    private static boolean className(String value){
        if(value.length()>160||!value.matches("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*){0,15}"))return false;
        String lower=value.toLowerCase(Locale.ROOT);
        for(String part:lower.split("\\.")){
            if(part.startsWith("ghp_")||part.startsWith("gho_")||part.startsWith("ghu_")||part.startsWith("ghs_")
                    ||part.startsWith("ghr_")||part.startsWith("github_pat_")||part.startsWith("eyj")
                    ||part.startsWith("bearer")||part.startsWith("akia")||part.startsWith("asia"))return false;
        }
        return true;
    }
    static boolean allowedCaller(int caller,int owner){return caller==0||caller==2000||caller==owner;}
    static boolean allowedEvent(String event){return event!=null&&(event.matches("CONTENT_[A-Z0-9_]{1,48}")||IDENTITY.contains(event));}
    static String cleanDetail(String raw,String event){
        if(raw==null)return "";
        if(raw.length()>16384)return "reason=OVERSIZED_DETAIL_REJECTED";
        Matcher pairs=PAIR.matcher(raw);Set<String> used=new HashSet<>();StringBuilder out=new StringBuilder();
        while(pairs.find()&&used.size()<("CONTENT_PERFORMANCE_SNAPSHOT".equals(event)?112:64)){
            String key=pairs.group(1),value=pairs.group(2);if(!used.add(key))continue;
            if((PERFORMANCE_NUMBERS.contains(key)||PERFORMANCE_FLAGS.contains(key))&&!"CONTENT_PERFORMANCE_SNAPSHOT".equals(event))continue;
            boolean known=true,valid=false;
            if(REFS.contains(key))valid=value.matches("[a-f0-9]{24}|none|unavailable|redacted");
            else if(BUILDS.contains(key)||(key.equals("loaded")&&IDENTITY.contains(event)))valid=value.matches("[a-f0-9]{12}|[a-f0-9]{40}|[a-f0-9]{64}|unknown|unavailable|none");
            else if(NUMBERS.contains(key)||PERFORMANCE_NUMBERS.contains(key))try{Long.parseLong(value);valid=value.matches("-?[0-9]{1,20}");}catch(NumberFormatException ignored){}
            else if(FLAGS.contains(key)||PERFORMANCE_FLAGS.contains(key))valid=value.equals("true")||value.equals("false");
            else if(STOREFRONTS.contains(key))valid=value.matches("[a-z]{2}|unavailable");
            else if(LANGUAGES.contains(key))valid=value.length()<=400&&value.matches("[A-Za-z]{2,12}(?:-[A-Za-z0-9]{1,8}){0,5}(?:,[A-Za-z]{2,12}(?:-[A-Za-z0-9]{1,8}){0,5}){0,7}");
            else if(key.equals("cause_class")||key.equals("root_cause_class"))valid=className(value);
            else if(TOKENS.contains(key))valid=value.matches("[A-Za-z0-9_.-]{1,96}");
            else if(key.equals("session"))valid=value.matches("[a-f0-9]{16,64}");
            else if(key.equals("at"))valid=value.length()<=600&&value.matches("[A-Za-z0-9_.$:<>-]+");
            else if(key.equals("module"))valid=value.matches("[0-9]{1,4}(?:\\.[0-9]{1,4}){1,3}");
            else if(key.equals("process"))valid=value.matches("[0-9]{1,10}|com\\.apple\\.android\\.music(?::[A-Za-z0-9_.-]{1,64})?");
            else if(key.equals("path"))valid=value.equals("unknown")||value.equals("/v1/me/storefront")||value.matches("/v1/(?:catalog/\\{storefront\\}|me/library|storefronts)(?:/(?:songs|albums|artists|playlists|search|charts|recommendations|tracks|equivalents|syllable-lyrics|lyrics|\\{resource\\}|\\{storefront\\}))*")||EDITORIAL_PATH.matcher(value).matches();
            else if(key.equals("counters"))valid=value.equals("process_total");
            else if(key.equals("suppressed_by_event"))valid=value.length()<=1800&&value.matches("CONTENT_[A-Z0-9_]{1,48}:[0-9]{1,20}(?:,CONTENT_[A-Z0-9_]{1,48}:[0-9]{1,20}){0,95}");
            else known=false;
            if(!known)continue;
            String pair=key+"="+(valid?value:"redacted");if(out.length()+pair.length()+1>4096)break;
            if(out.length()!=0)out.append(' ');out.append(pair);
        }
        return out.toString();
    }
    static final class Window {
        final ArrayDeque<String> rows=new ArrayDeque<>();int chars,omitted;
        void add(String row){
            if(row==null||row.length()>16384){omitted++;return;}
            rows.addLast(row);chars+=row.length()+1;
            while(rows.size()>MAX_RECORDS||chars>MAX_CHARS){chars-=rows.removeFirst().length()+1;omitted++;}
        }
        String render(){StringBuilder b=new StringBuilder(BEGIN).append('\n');for(String row:rows)b.append(row).append('\n');return b.append(END).toString();}
    }
    private ContentLanguageAdbDiagnostics(){}
}
