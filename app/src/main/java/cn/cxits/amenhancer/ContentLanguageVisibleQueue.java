package cn.cxits.amenhancer;
import java.util.*;
/** Memory-only admission from display getters; the runtime owns all worker/network activity. */
final class ContentLanguageVisibleQueue {
    static final int LIMIT=128, RECENT_LIMIT=512;
    static final long RETRY_MS=30_000L, NEGATIVE_MS=600_000L;
    static final long RETRY_MAX_MS=300_000L;
    static final long VISIBLE_RETRY_MS=1_000L,VISIBLE_RETRY_MAX_MS=5_000L;
    static final long CAPACITY_RETRY_MS=30_000L;
    static long retryDelay(int attempt){
        if(attempt<1)throw new IllegalArgumentException("Invalid retry attempt");
        return Math.min(RETRY_MAX_MS,RETRY_MS<<Math.min(4,attempt-1));
    }
    static long visibleRetryDelay(int attempt){
        if(attempt<1)throw new IllegalArgumentException("Invalid retry attempt");
        return attempt<4?VISIBLE_RETRY_MS*attempt:VISIBLE_RETRY_MAX_MS;
    }
    // Only the metadata queue for current display owners opts into this cadence.
    // Existing lyrics/background callers and host-readiness fallback retain 30s.
    private final boolean fastVisibleRetry;
    ContentLanguageVisibleQueue(){this(false);}
    ContentLanguageVisibleQueue(boolean fastVisibleRetry){this.fastVisibleRetry=fastVisibleRetry;}
    private long delayForAttempt(int attempt){return fastVisibleRetry?visibleRetryDelay(attempt):retryDelay(attempt);}
    static final long HOST_RETRY_MS=100L, HOST_RETRY_MAX_MS=750L;
    static final int HOST_RETRY_LIMIT=8;
    /** Early host startup gets a quick retry; repeated failures stay bounded.
     * Real host-ready events can still release the exact current observations. */
    static long hostRetryDelay(int attempt){
        if(attempt<1)throw new IllegalArgumentException("Invalid readiness attempt");
        return attempt>HOST_RETRY_LIMIT?RETRY_MS:
            Math.min(HOST_RETRY_MAX_MS,HOST_RETRY_MS<<(attempt-1));
    }
    enum Admission { ADDED, PROMOTED, REPLACED, COALESCED, BACKOFF, FULL, STALE }
    static final class Task {
        final long epoch,enqueuedAtMs,priority,representativeId; final String key; final ContentLanguageCache.Item item; final boolean rendered;
        volatile boolean retired,capacityDeferred;
        Task(long epoch,String key,ContentLanguageCache.Item item,long now,boolean rendered,long priority,long representativeId){this.epoch=epoch;this.key=key;this.item=item;this.enqueuedAtMs=now;this.rendered=rendered;this.priority=priority;this.representativeId=representativeId;}
        long queuedFor(long now){return Math.max(0,now-enqueuedAtMs);}
    }
    private long epoch=-1;
    private long sequence;
    private final LinkedHashMap<String,Task> pending=new LinkedHashMap<>();
    private final Set<String> running=new HashSet<>();
    private static final class Recent {
        long until;final long taskSequence;final boolean retryable;
        final Readiness readiness;final Task capacityDeferred;
        final int attempt;boolean notified;
        Recent(long until,boolean retryable,long taskSequence){this(until,retryable,taskSequence,null);}
        Recent(long until,boolean retryable,long taskSequence,Readiness readiness){this(until,retryable,taskSequence,readiness,null);}
        Recent(long until,boolean retryable,long taskSequence,Readiness readiness,Task capacityDeferred){this(until,retryable,taskSequence,readiness,capacityDeferred,retryable&&readiness==null?1:0);}
        Recent(long until,boolean retryable,long taskSequence,Readiness readiness,Task capacityDeferred,int attempt){this.until=until;this.retryable=retryable;this.taskSequence=taskSequence;this.readiness=readiness;this.capacityDeferred=capacityDeferred;this.attempt=attempt;}
    }
    /** Identity of one completed not-ready attempt, never permission to replay
     * its Item. Retaining the notified record preserves its bounded retry budget. */
    static final class Readiness {
        final Task task;final long until,preparation;final int attempt;
        private boolean notified;
        Readiness(Task task,long until,long preparation,int attempt){this.task=task;this.until=until;this.preparation=preparation;this.attempt=attempt;}
    }
    private final LinkedHashMap<String,Recent> recent=new LinkedHashMap<>(16,0.75f,true);
    synchronized void advance(long generation){
        if(generation>epoch){epoch=generation;pending.clear();running.clear();recent.clear();}
    }
    /** Supplement ordering uses actual display observations, not HTTP completion order. */
    synchronized long observationPriority(long generation){return generation==epoch?++sequence:-1;}
    synchronized Admission offer(long generation,ContentLanguageCache.Item item,long now){
        return offer(generation,item,now,false);
    }
    /** Audited render scopes outrank speculative/main-thread model reads. */
    synchronized Admission offer(long generation,ContentLanguageCache.Item item,long now,boolean rendered){
        return offer(generation,item,now,rendered,0);
    }
    /** A native collection's representative member is part of its observed
     * display identity, never a field on its persistent catalog cache item. */
    synchronized Admission offer(long generation,ContentLanguageCache.Item item,long now,boolean rendered,long representativeId){
        return offer(generation,item,now,rendered,representativeId,false);
    }
    synchronized Admission offer(long generation,ContentLanguageCache.Item item,long now,boolean rendered,long representativeId,boolean capacityAvailable){
        if(generation<epoch)return Admission.STALE;
        advance(generation);
        String key=item.resourceType+":"+item.catalogId+"\n"+item.sourceId+"\n"
            +Arrays.hashCode(new String[]{item.originalTitle,item.originalArtist,item.originalAlbum})+"\n"+representativeId;
        if(running.contains(key))return Admission.COALESCED;
        Task previous=pending.get(key);
        if(previous!=null){
            if(rendered){
                // An actual new binding observation is scheduling evidence. It
                // may make a previously seen row current again without creating
                // another request or changing its exact source/baseline.
                pending.put(key,new Task(epoch,key,previous.item,previous.enqueuedAtMs,true,++sequence,previous.representativeId));
                return previous.rendered?Admission.COALESCED:Admission.PROMOTED;
            }
            return Admission.COALESCED;
        }
        Recent prior=recent.get(key);
        if(prior!=null&&now<prior.until&&!(rendered&&capacityAvailable&&sameCapacityObservation(prior.capacityDeferred,item,representativeId)))return Admission.BACKOFF;
        boolean replaced=false;
        if(pending.size()+running.size()>=LIMIT){
            if(!rendered)return Admission.FULL;
            Iterator<Task> candidates=pending.values().iterator();
            while(candidates.hasNext())if(!candidates.next().rendered){candidates.remove();replaced=true;break;}
            if(!replaced){
                Task oldest=null;
                for(Task candidate:pending.values())if(oldest==null||candidate.priority<oldest.priority)oldest=candidate;
                // Rendering a new page supersedes old queued page demand. An
                // in-flight read retains its own lifetime and is never cancelled.
                if(oldest==null)return Admission.FULL;
                pending.remove(oldest.key);replaced=true;
            }
        }
        pending.put(key,new Task(epoch,key,item,now,rendered,++sequence,representativeId));return replaced?Admission.REPLACED:Admission.ADDED;
    }
    synchronized Task poll(long generation){
        advance(generation);
        if(generation!=epoch||pending.isEmpty())return null;
        Task task=null;
        for(Task candidate:pending.values())if(candidate.rendered&&(task==null||candidate.priority>task.priority))task=candidate;
        if(task==null)task=pending.values().iterator().next();
        pending.remove(task.key);running.add(task.key);return task;
    }
    synchronized void finish(Task task,long now,boolean retryable){
        if(task.epoch!=epoch)return;running.remove(task.key);
        if(task.retired)return;
        Recent previous=recent.get(task.key);
        int attempt=retryable?previous!=null&&previous.retryable&&previous.readiness==null?Math.min(5,previous.attempt+1):1:0;
        long delay=retryable?(task.capacityDeferred?CAPACITY_RETRY_MS:delayForAttempt(attempt)):NEGATIVE_MS;
        recent.put(task.key,new Recent(now+delay,retryable,task.priority,null,retryable&&task.capacityDeferred?task:null,attempt));
        trimRecent();
    }
    /** The supplement belongs to one finished primary observation. It may move
     * that attempt's deadline, never complete a newer running/pending attempt. */
    synchronized void settleSupplement(Task task,long now,boolean retryable){
        if(task.epoch!=epoch||task.retired||running.contains(task.key)||pending.containsKey(task.key))return;
        Recent previous=recent.get(task.key);
        if(previous==null||previous.taskSequence!=task.priority||previous.readiness!=null)return;
        int attempt=retryable?Math.max(1,previous.attempt):0;
        recent.put(task.key,new Recent(now+(retryable?delayForAttempt(attempt):NEGATIVE_MS),retryable,task.priority,null,null,attempt));
    }
    /** Capacity pressure has its own 30s getter cooldown, including when an old
     * queued supplement is evicted after its primary retry deadline elapsed.
     * Only a fresh exact render with available capacity may bypass that delay. */
    synchronized void deferForCapacity(Task task,long now){
        if(task.epoch!=epoch||task.retired)return;
        task.capacityDeferred=true;
        Recent completed=recent.get(task.key);
        if(completed!=null&&completed.taskSequence==task.priority&&completed.retryable&&completed.readiness==null)
            recent.put(task.key,new Recent(Math.max(completed.until,now+CAPACITY_RETRY_MS),true,
                completed.taskSequence,null,task,completed.attempt));
    }
    private static boolean sameCapacityObservation(Task task,ContentLanguageCache.Item item,long representativeId){
        if(task==null||task.retired||task.representativeId!=representativeId)return false;
        ContentLanguageCache.Item prior=task.item;
        return prior.resourceType.equals(item.resourceType)&&prior.catalogId.equals(item.catalogId)&&prior.sourceId.equals(item.sourceId)
            &&prior.originalTitle.equals(item.originalTitle)&&prior.originalArtist.equals(item.originalArtist)&&prior.originalAlbum.equals(item.originalAlbum);
    }
    /** Only the exact HostNotReady exception uses this independent cadence.
     * A new completed attempt inherits budget only within its preparation. */
    synchronized Readiness finishHostNotReady(Task task,long now,long preparation){
        if(task.epoch!=epoch)return null;running.remove(task.key);
        if(task.retired)return null;
        Recent prior=recent.get(task.key);
        int attempt=prior!=null&&prior.readiness!=null&&prior.readiness.preparation==preparation
            ?Math.min(HOST_RETRY_LIMIT+1,prior.readiness.attempt+1):1;
        Readiness value=new Readiness(task,now+hostRetryDelay(attempt),preparation,attempt);
        recent.put(task.key,new Recent(value.until,true,task.priority,value));trimRecent();return value;
    }
    /** A withdrawn task completes without adding an obsolete cooldown. */
    synchronized void abandon(Task task){if(task.epoch==epoch)running.remove(task.key);}
    synchronized boolean readinessCurrent(Readiness value){
        Recent completed=recent.get(value.task.key);
        return value.task.epoch==epoch&&!value.task.retired&&!value.notified&&completed!=null&&completed.readiness==value
            &&!pending.containsKey(value.task.key)&&!running.contains(value.task.key);
    }
    synchronized boolean releaseReadiness(Readiness value,long now){
        if(now<value.until||!readinessCurrent(value))return false;
        value.notified=true;return true;
    }
    synchronized void discardReadiness(Readiness value){
        Recent completed=recent.get(value.task.key);
        if(value.task.epoch==epoch&&completed!=null&&completed.readiness==value)recent.remove(value.task.key);
    }
    synchronized void clearReadiness(){
        Iterator<Recent> values=recent.values().iterator();
        while(values.hasNext())if(values.next().readiness!=null)values.remove();
    }
    private void trimRecent(){
        while(recent.size()>RECENT_LIMIT)recent.remove(recent.keySet().iterator().next());
    }
    /** Retire only a previously published temporary positive proof. Genuine
     * negative results for other tasks keep their normal retry boundaries. */
    synchronized void retire(Task task){
        task.retired=true;
        Recent completed=recent.get(task.key);
        if(task.epoch==epoch&&completed!=null&&completed.taskSequence==task.priority)recent.remove(task.key);
    }
    /** A reconnect permits fresh observations; it never replays hidden rows or negative proofs. */
    synchronized int retryAfterNetwork(long generation){
        if(generation!=epoch)return 0;
        int released=0;Iterator<Map.Entry<String,Recent>> values=recent.entrySet().iterator();
        while(values.hasNext()){
            Map.Entry<String,Recent> entry=values.next();Recent value=entry.getValue();
            if(value.retryable&&value.readiness==null&&!value.notified&&!pending.containsKey(entry.getKey())&&!running.contains(entry.getKey())){
                value.until=0;value.notified=true;released++;
            }
        }
        return released;
    }
    /** Release only elapsed transient failures. Current visible owners must
     * observe again; no captured task or negative source proof is replayed. */
    synchronized int retryReady(long generation,long now){
        if(generation!=epoch)return 0;
        int released=0;Iterator<Map.Entry<String,Recent>> values=recent.entrySet().iterator();
        while(values.hasNext()){
            Map.Entry<String,Recent> entry=values.next();Recent value=entry.getValue();
            if(value.retryable&&value.readiness==null&&!value.notified&&now>=value.until
                    &&!pending.containsKey(entry.getKey())&&!running.contains(entry.getKey())){value.notified=true;released++;}
        }
        return released;
    }
    /** Only unfinished retry deadlines own the single Runtime timer. Released
     * records retain attempt history without polling owners that are now hidden. */
    synchronized long nextRetryAt(long generation){
        if(generation!=epoch)return -1;
        long next=Long.MAX_VALUE;
        for(Map.Entry<String,Recent> entry:recent.entrySet()){
            Recent value=entry.getValue();
            if(value.retryable&&value.readiness==null&&!value.notified&&!pending.containsKey(entry.getKey())&&!running.contains(entry.getKey()))next=Math.min(next,value.until);
        }
        return next==Long.MAX_VALUE?-1:next;
    }
    synchronized int size(){return pending.size();}
    /** Read-only snapshot; each queued row keeps its original admission and guard. */
    synchronized List<ContentLanguageCache.Item> snapshot(long generation,int limit){
        if(generation!=epoch||limit<1)return Collections.emptyList();
        List<ContentLanguageCache.Item> result=new ArrayList<>();
        List<Task> tasks=new ArrayList<>(pending.values());
        tasks.sort((a,b)->a.rendered!=b.rendered?(a.rendered?-1:1):a.rendered?Long.compare(b.priority,a.priority):Long.compare(a.priority,b.priority));
        for(Task task:tasks)if(result.size()<Math.min(limit,LIMIT))result.add(task.item);
        return Collections.unmodifiableList(result);
    }
    synchronized int recentSize(){return recent.size();}
}
