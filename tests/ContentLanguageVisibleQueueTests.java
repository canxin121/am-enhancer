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
  System.out.println("Visible resource queue: "+count+" admission/deduplication/epoch/bounds checks; no network or host acceptance implied");
 }
}
