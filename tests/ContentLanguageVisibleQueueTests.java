package cn.cxits.amenhancer;
import java.util.*;
import static cn.cxits.amenhancer.ContentLanguageVisibleQueue.*;
public final class ContentLanguageVisibleQueueTests {
 static int count;static void check(boolean v,String m){count++;if(!v)throw new AssertionError(m);}
 static ContentLanguageCache.Item item(int id,String source,String title){return new ContentLanguageCache.Item(source,String.valueOf(id),"",false,false,title,"artist","album");}
 public static void main(String[]args){
  ContentLanguageVisibleQueue q=new ContentLanguageVisibleQueue();ContentLanguageCache.Item first=item(1,"catalog:songs:1","original");
  check(q.offer(1,first,0)==Admission.ADDED,"first visible item admitted");
  for(int i=0;i<1000;i++)check(q.offer(1,first,0)==Admission.COALESCED,"repeated getter never multiplies HTTP");
  Task task=q.poll(1);check(task!=null&&q.size()==0,"single worker owns item");
  check(q.offer(1,first,0)==Admission.COALESCED,"in-flight request deduped");
  q.finish(task,0,true);check(q.offer(1,first,RETRY_MS-1)==Admission.BACKOFF,"failed resource bounded retry");
  check(q.offer(1,first,RETRY_MS)==Admission.ADDED,"retry after cooldown");
  task=q.poll(1);q.finish(task,RETRY_MS,false);check(q.offer(1,first,RETRY_MS+1)==Admission.BACKOFF,"official absence not repeatedly fetched");
  check(q.offer(1,item(1,"library:2","original"),1)==Admission.ADDED,"source identities never conflated");
  check(q.offer(1,item(1,"library:2","edited"),1)==Admission.ADDED,"changed baseline cannot reuse old observation");
  check(q.offer(2,first,1)==Admission.ADDED&&q.size()==1,"policy switch drops queued old-language work");
  q.finish(task,1,false);check(q.size()==1,"stale completion cannot change new queue");
  check(q.offer(1,first,1)==Admission.STALE,"late old-language getter rejected");
  check(q.poll(1)==null,"old worker cannot take new task");
  for(int i=2;i<=LIMIT;i++)check(q.offer(2,item(i,"catalog:songs:"+i,"original"),1)==Admission.ADDED,"bounded queue admission");
  check(q.offer(2,item(99,"catalog:songs:99","original"),1)==Admission.FULL,"queue saturation never grows memory unbounded");
  for(int i=0;i<1000;i++){Task next=q.poll(2);if(next!=null)q.finish(next,10,false);q.offer(2,item(1000+i,"catalog:songs:"+(1000+i),"original"),11);}
  check(q.recentSize()<=RECENT_LIMIT,"negative cache is bounded");
  check(q.poll(3)==null&&q.size()==0,"policy invalidation cannot leave a busy reschedule loop");
  ContentLanguageVisibleQueue batch=new ContentLanguageVisibleQueue();
  batch.offer(5,item(1,"catalog:songs:1","original"),100);
  batch.offer(5,item(2,"catalog:songs:2","original"),110);
  batch.offer(5,item(3,"catalog:songs:3","original"),120);
  Task running=batch.poll(5);List<ContentLanguageCache.Item> snapshot=batch.snapshot(5,2);
  check(snapshot.size()==2&&snapshot.get(0).catalogId.equals("2")&&snapshot.get(1).catalogId.equals("3"),"batch snapshot preserves pending order and excludes running row");
  check(batch.size()==2,"prefetch snapshot does not steal per-resource admission or completion");
  check(batch.snapshot(4,2).isEmpty()&&batch.snapshot(6,2).isEmpty(),"snapshot never crosses the account/language policy generation");
  check(batch.snapshot(5,1).size()==1&&batch.snapshot(5,0).isEmpty(),"snapshot respects caller bound");
  try{snapshot.clear();throw new AssertionError("snapshot mutated");}catch(UnsupportedOperationException expected){count++;}
  check(batch.offer(5,item(2,"catalog:songs:2","original"),400)==Admission.COALESCED,"late getter retains original admission");
  Task delayed=batch.poll(5);check(delayed.queuedFor(500)==390,"queue wait includes all time since initial observation");
  check(delayed.queuedFor(50)==0,"queue timing never becomes negative after a clock discontinuity");
  batch.offer(6,item(4,"catalog:songs:4","original"),600);batch.finish(running,700,false);
  check(batch.size()==1&&snapshot.size()==2,"later policy and stale completions cannot mutate captured batch or new queue");
  System.out.println("Visible resource queue: "+count+" admission/deduplication/epoch/bounds checks; no network or host acceptance implied");
 }
}
