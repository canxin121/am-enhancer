package cn.cxits.amenhancer;
import java.util.*;
/** Memory-only admission from display getters; the runtime owns all worker/network activity. */
final class ContentLanguageVisibleQueue {
    static final int LIMIT=32, RECENT_LIMIT=512;
    static final long RETRY_MS=30_000L, NEGATIVE_MS=600_000L;
    enum Admission { ADDED, COALESCED, BACKOFF, FULL, STALE }
    static final class Task {
        final long epoch,enqueuedAtMs; final String key; final ContentLanguageCache.Item item;
        Task(long epoch,String key,ContentLanguageCache.Item item,long now){this.epoch=epoch;this.key=key;this.item=item;this.enqueuedAtMs=now;}
        long queuedFor(long now){return Math.max(0,now-enqueuedAtMs);}
    }
    private long epoch=-1;
    private final LinkedHashMap<String,Task> pending=new LinkedHashMap<>();
    private final Set<String> running=new HashSet<>();
    private final LinkedHashMap<String,Long> recent=new LinkedHashMap<>(16,0.75f,true);
    synchronized Admission offer(long generation,ContentLanguageCache.Item item,long now){
        if(generation<epoch)return Admission.STALE;
        if(generation!=epoch){epoch=generation;pending.clear();running.clear();recent.clear();}
        String key=item.resourceType+":"+item.catalogId+"\n"+item.sourceId+"\n"
            +Arrays.hashCode(new String[]{item.originalTitle,item.originalArtist,item.originalAlbum});
        if(pending.containsKey(key)||running.contains(key))return Admission.COALESCED;
        Long until=recent.get(key);if(until!=null&&now<until)return Admission.BACKOFF;
        if(pending.size()+running.size()>=LIMIT)return Admission.FULL;
        pending.put(key,new Task(epoch,key,item,now));return Admission.ADDED;
    }
    synchronized Task poll(long generation){
        if(generation>epoch){epoch=generation;pending.clear();running.clear();recent.clear();}
        if(generation!=epoch||pending.isEmpty())return null;
        Iterator<Task> iterator=pending.values().iterator();Task task=iterator.next();iterator.remove();running.add(task.key);return task;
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
        for(Task task:pending.values()){result.add(task.item);if(result.size()>=Math.min(limit,LIMIT))break;}
        return Collections.unmodifiableList(result);
    }
    synchronized int recentSize(){return recent.size();}
}
