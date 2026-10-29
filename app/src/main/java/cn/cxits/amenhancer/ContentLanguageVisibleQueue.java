package cn.cxits.amenhancer;
import java.util.*;
/** Memory-only admission from display getters; the runtime owns all worker/network activity. */
final class ContentLanguageVisibleQueue {
    static final int LIMIT=32, RECENT_LIMIT=512;
    static final long RETRY_MS=30_000L, NEGATIVE_MS=600_000L;
    enum Admission { ADDED, PROMOTED, REPLACED, COALESCED, BACKOFF, FULL, STALE }
    static final class Task {
        final long epoch,enqueuedAtMs; final String key; final ContentLanguageCache.Item item; final boolean rendered;
        Task(long epoch,String key,ContentLanguageCache.Item item,long now,boolean rendered){this.epoch=epoch;this.key=key;this.item=item;this.enqueuedAtMs=now;this.rendered=rendered;}
        long queuedFor(long now){return Math.max(0,now-enqueuedAtMs);}
    }
    private long epoch=-1;
    private final LinkedHashMap<String,Task> pending=new LinkedHashMap<>();
    private final Set<String> running=new HashSet<>();
    private final LinkedHashMap<String,Long> recent=new LinkedHashMap<>(16,0.75f,true);
    synchronized Admission offer(long generation,ContentLanguageCache.Item item,long now){
        return offer(generation,item,now,false);
    }
    /** Audited render scopes outrank speculative/main-thread model reads. */
    synchronized Admission offer(long generation,ContentLanguageCache.Item item,long now,boolean rendered){
        if(generation<epoch)return Admission.STALE;
        if(generation!=epoch){epoch=generation;pending.clear();running.clear();recent.clear();}
        String key=item.resourceType+":"+item.catalogId+"\n"+item.sourceId+"\n"
            +Arrays.hashCode(new String[]{item.originalTitle,item.originalArtist,item.originalAlbum});
        if(running.contains(key))return Admission.COALESCED;
        Task previous=pending.get(key);
        if(previous!=null){
            if(rendered&&!previous.rendered){
                // Preserve the exact source/baseline and original queue timestamp.
                pending.put(key,new Task(epoch,key,previous.item,previous.enqueuedAtMs,true));
                return Admission.PROMOTED;
            }
            return Admission.COALESCED;
        }
        Long until=recent.get(key);if(until!=null&&now<until)return Admission.BACKOFF;
        boolean replaced=false;
        if(pending.size()+running.size()>=LIMIT){
            if(!rendered)return Admission.FULL;
            Iterator<Task> candidates=pending.values().iterator();
            while(candidates.hasNext())if(!candidates.next().rendered){candidates.remove();replaced=true;break;}
            // Never cancel an in-flight read or evict another rendered resource.
            if(!replaced)return Admission.FULL;
        }
        pending.put(key,new Task(epoch,key,item,now,rendered));return replaced?Admission.REPLACED:Admission.ADDED;
    }
    synchronized Task poll(long generation){
        if(generation>epoch){epoch=generation;pending.clear();running.clear();recent.clear();}
        if(generation!=epoch||pending.isEmpty())return null;
        Task task=null;
        for(Task candidate:pending.values())if(candidate.rendered){task=candidate;break;}
        if(task==null)task=pending.values().iterator().next();
        pending.remove(task.key);running.add(task.key);return task;
    }
    synchronized void finish(Task task,long now,boolean retryable){
        if(task.epoch!=epoch)return;running.remove(task.key);
        recent.put(task.key,now+(retryable?RETRY_MS:NEGATIVE_MS));
        while(recent.size()>RECENT_LIMIT)recent.remove(recent.keySet().iterator().next());
    }
    synchronized int size(){return pending.size();}
    /** Read-only snapshot; each queued row keeps its original admission and guard. */
    synchronized List<ContentLanguageCache.Item> snapshot(long generation,int limit){
        if(generation!=epoch||limit<1)return Collections.emptyList();
        List<ContentLanguageCache.Item> result=new ArrayList<>();
        for(boolean rendered:new boolean[]{true,false})for(Task task:pending.values()){
            if(task.rendered==rendered&&result.size()<Math.min(limit,LIMIT))result.add(task.item);
        }
        return Collections.unmodifiableList(result);
    }
    synchronized int recentSize(){return recent.size();}
}
