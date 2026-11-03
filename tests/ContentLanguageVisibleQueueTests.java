package cn.cxits.amenhancer;
import java.util.*;
import static cn.cxits.amenhancer.ContentLanguageVisibleQueue.*;
public final class ContentLanguageVisibleQueueTests {
 static int count;static void check(boolean v,String m){count++;if(!v)throw new AssertionError(m);}
 static ContentLanguageCache.Item item(int id,String source,String title){return new ContentLanguageCache.Item(source,String.valueOf(id),"",false,false,title,"artist","album");}
 static Admission rendered(ContentLanguageVisibleQueue q,long epoch,ContentLanguageCache.Item item,long now){
  try{return (Admission)ContentLanguageVisibleQueue.class.getDeclaredMethod("offer",long.class,ContentLanguageCache.Item.class,long.class,boolean.class).invoke(q,epoch,item,now,true);}
  catch(NoSuchMethodException oldProduction){return q.offer(epoch,item,now);}
  catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
 }
 static void priority(){
  ContentLanguageVisibleQueue q=new ContentLanguageVisibleQueue();
  q.offer(10,item(1,"catalog:songs:1","one"),10);q.offer(10,item(2,"catalog:songs:2","two"),20);
  check(rendered(q,10,item(3,"catalog:songs:3","three"),30)==Admission.ADDED,"rendered row admitted beside prior speculative getters");
  check(q.snapshot(10,1).get(0).catalogId.equals("3"),"current render batch outranks old main-thread getter backlog");
  Task current=q.poll(10);check(current.item.catalogId.equals("3"),"current render is serviced before speculative history");
  check(current.queuedFor(90)==60,"priority retains honest elapsed queue time");
  check(rendered(q,10,item(3,"catalog:songs:3","three"),40)==Admission.COALESCED,"current in-flight work is not duplicated or cancelled");
  q.finish(current,50,false);
  check(rendered(q,10,item(3,"catalog:songs:3","three"),51)==Admission.BACKOFF,"render evidence cannot bypass an official negative/backoff boundary");
  check(rendered(q,10,item(2,"catalog:songs:2","two"),60).name().equals("PROMOTED"),"pending exact original observation upgrades in place");
  check(q.size()==2,"promotion does not duplicate resources");
  q.offer(10,item(2,"catalog:songs:2","two"),65);
  Task promoted=q.poll(10);check(promoted.item.catalogId.equals("2"),"later generic getter cannot demote a rendered row");
  check(promoted.queuedFor(100)==80,"promotion never resets original queue timestamp");
  q.finish(promoted,100,false);
  check(q.poll(10).item.catalogId.equals("1"),"untouched lower-priority FIFO continues when current work completes");

  ContentLanguageVisibleQueue full=new ContentLanguageVisibleQueue();
  for(int i=1;i<=LIMIT;i++)full.offer(11,item(i,"catalog:songs:"+i,"original"),i);
  Task running=full.poll(11);
  check(rendered(full,11,item(LIMIT+99,"catalog:songs:"+(LIMIT+99),"visible"),99).name().equals("REPLACED"),"full getter backlog cannot reject newly rendered resource");
  check(full.size()==LIMIT-1,"capacity includes the in-flight owner after replacing only a pending getter");
  List<ContentLanguageCache.Item> pending=full.snapshot(11,LIMIT);
  check(pending.get(0).catalogId.equals(Integer.toString(LIMIT+99)),"replacement is first current candidate for verified batch");
  check(pending.stream().noneMatch(i->i.catalogId.equals("2")),"only oldest unstarted low-priority observation is displaced");
  check(full.offer(11,item(LIMIT+100,"catalog:songs:"+(LIMIT+100),"later"),100)==Admission.FULL,"generic observations cannot displace rendered work");
  check(rendered(full,11,running.item,100)==Admission.COALESCED,"full queue never cancels or replaces the in-flight source verification");
  full.finish(running,100,true);Task visible=full.poll(11);check(visible.item.catalogId.equals(Integer.toString(LIMIT+99)),"current task survives unrelated completion");
  full.finish(visible,101,false);check(full.offer(11,item(2,"catalog:songs:2","original"),102)==Admission.ADDED,"displaced observation is not treated as failed or negatively cached");

  ContentLanguageVisibleQueue protectedQueue=new ContentLanguageVisibleQueue();
  for(int i=1;i<=LIMIT;i++)rendered(protectedQueue,12,item(i,"catalog:songs:"+i,"raw"),i);
  check(rendered(protectedQueue,12,item(LIMIT+99,"catalog:songs:"+(LIMIT+99),"raw"),99)==Admission.REPLACED,"new current render supersedes the oldest pending page observation");
  check(protectedQueue.size()==LIMIT,"replacing an old rendered observation preserves the queue bound");
  check(protectedQueue.snapshot(12,LIMIT).stream().noneMatch(i->i.catalogId.equals("1")),"render replacement removes the least recently observed pending row");
  Task old=protectedQueue.poll(12);
  check(old.item.catalogId.equals(Integer.toString(LIMIT+99)),"most recently rendered demand is serviced before older page observations");
  check(rendered(protectedQueue,13,item(LIMIT+100,"library:"+(LIMIT+100),"raw"),100)==Admission.ADDED,"new policy clears old render priority and keeps original source alias");
  protectedQueue.finish(old,100,false);
  check(protectedQueue.size()==1&&protectedQueue.poll(13).item.sourceId.equals("library:"+(LIMIT+100)),"late old-policy finish cannot revoke new source work");
  check(rendered(protectedQueue,12,item(101,"catalog:songs:101","raw"),101)==Admission.STALE,"stale strong evidence cannot cross policy boundary");
  ContentLanguageVisibleQueue originals=new ContentLanguageVisibleQueue();
  originals.offer(14,item(5,"library:5","raw"),1);
  rendered(originals,14,item(5,"library:6","raw"),2);
  rendered(originals,14,item(5,"library:5","edited"),3);
  check(originals.size()==3,"priority never merges distinct aliases or original groups");
  Task newestOriginal=originals.poll(14);
  check(newestOriginal.item.sourceId.equals("library:5")&&newestOriginal.item.originalTitle.equals("edited"),"latest rendered original group has priority without borrowing an equal catalog identity");
  Task earlierAlias=originals.poll(14);
  check(earlierAlias.item.sourceId.equals("library:6")&&earlierAlias.item.originalTitle.equals("raw"),"earlier rendered alias remains independently queued with its original group");
  Task originalGetter=originals.poll(14);
  check(originalGetter.item.sourceId.equals("library:5")&&originalGetter.item.originalTitle.equals("raw"),"speculative original remains distinct from the newer rendered edit");
 }
 static int retryNetwork(ContentLanguageVisibleQueue q,long generation){
  try{return ((Integer)ContentLanguageVisibleQueue.class.getDeclaredMethod("retryAfterNetwork",long.class).invoke(q,generation)).intValue();}
  catch(NoSuchMethodException oldProduction){return 0;}
  catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
 }
 static void reconnect(){
  ContentLanguageVisibleQueue q=new ContentLanguageVisibleQueue();
  ContentLanguageCache.Item transientItem=item(701,"library:701","raw"),negative=item(702,"library:702","raw"),busy=item(703,"library:703","raw");
  q.offer(21,transientItem,0);Task retry=q.poll(21);q.finish(retry,0,true);
  q.offer(21,negative,1);Task absent=q.poll(21);q.finish(absent,1,false);
  q.offer(21,busy,2);Task running=q.poll(21);
  check(retryNetwork(q,20)==0,"stale network callback cannot alter current cooldowns");
  check(q.offer(21,transientItem,3)==Admission.BACKOFF,"ordinary repeated getters retain transient cooldown");
  check(retryNetwork(q,21)==1,"network recovery releases only retryable observations");
  check(q.size()==0,"network recovery never replays an old hidden row task");
  check(q.offer(21,transientItem,4)==Admission.ADDED,"fresh current row may retry immediately after reconnect");
  check(q.offer(21,negative,4)==Admission.BACKOFF,"official absence and source rejection remain protected");
  check(q.offer(21,busy,4)==Admission.COALESCED,"network wakeup cannot duplicate an in-flight owner");
  check(retryNetwork(q,21)==0,"repeated wakeup has no effect without another failed attempt");
  q.finish(running,5,true);q.poll(22);
  check(retryNetwork(q,21)==0&&retryNetwork(q,22)==0,"policy switch drops stale retry permission");
 }
 static void representativeIdentity(){
  ContentLanguageVisibleQueue q=new ContentLanguageVisibleQueue();
  ContentLanguageCache.Item card=new ContentLanguageCache.Item("library:100","500","",false,false,"same title","same artist","","albums");
  check(q.offer(30,card,0,true,101)==Admission.ADDED,"representative hint is admitted as memory-only display identity");
  Task first=q.poll(30);check(first.representativeId==101,"in-flight task freezes its exact representative member");
  check(q.offer(30,card,1,true,202)==Admission.ADDED,"same raw group with a different member never joins old running work");
  q.finish(first,2,false);
  check(q.offer(30,card,3,true,101)==Admission.BACKOFF,"unchanged member retains its own completed cooldown");
  check(q.offer(30,card,3,true,303)==Admission.ADDED,"new member cannot inherit an old representative's recent result");
  q.retire(first);check(q.offer(30,card,4,true,101)==Admission.ADDED,"retiring a published positive proof permits immediate current reobservation");
  Task later=q.poll(30);q.finish(later,5,false);q.retire(first);
  check(q.offer(30,card,6,true,101)==Admission.BACKOFF,"retiring an old positive task cannot erase a later same-key negative result");
  ContentLanguageVisibleQueue early=new ContentLanguageVisibleQueue();early.offer(31,card,0,true,101);Task racing=early.poll(31);
  early.retire(racing);early.finish(racing,1,false);
  check(early.offer(31,card,2,true,101)==Admission.ADDED,"retirement before task finish cannot recreate a ten-minute positive cooldown");
  check(early.offer(31,card,3,true)==Admission.ADDED,"legacy zero hint stays independent and preserves ordinary observation semantics");
 }
 static void hostReadiness(){
  ContentLanguageVisibleQueue q=new ContentLanguageVisibleQueue();ContentLanguageCache.Item card=item(801,"library:801","raw");
  q.offer(40,card,100,false);Task task=q.poll(40);long now=100;
  long[] delays={100,200,400,750,750,750,750,750,30_000};
  check(delays.length==HOST_RETRY_LIMIT+1,"readiness budget keeps exactly eight bounded startup retries");
  for(int attempt=1;attempt<=HOST_RETRY_LIMIT+1;attempt++){
   Readiness retry=q.finishHostNotReady(task,now,7);long delay=delays[attempt-1];
   check(retry.attempt==attempt&&retry.until==now+delay,"host startup retries quickly, doubles to its cap, then retains ordinary thirty-second backoff");
   check(q.offer(40,card,retry.until-1,true)==Admission.BACKOFF,"becoming rendered cannot bypass even the short readiness delay");
   check(!q.releaseReadiness(retry,retry.until-1),"not-ready completion cannot notify early");
   check(q.retryAfterNetwork(40)==0&&q.retryReady(40,retry.until)==0,"ordinary maintenance cannot clear readiness budget or accelerate its cadence");
   check(q.releaseReadiness(retry,retry.until)&&!q.releaseReadiness(retry,retry.until),"each exact completed attempt wakes current owners at most once");
   check(q.size()==0,"host-readiness expiry never replays the previously observed item");
   now=retry.until;check(q.offer(40,card,now,true)==Admission.ADDED,"a fresh current observation alone starts the next readiness attempt");task=q.poll(40);
  }
  q.finish(task,now,true);
  check(q.offer(40,card,now+RETRY_MS-1,true)==Admission.BACKOFF,"ordinary failure after readiness retains its full thirty-second cooldown");
  now+=RETRY_MS;q.offer(40,card,now,true);task=q.poll(40);
  Readiness restarted=q.finishHostNotReady(task,now,7);check(restarted.attempt==1,"an ordinary completed result ends the old readiness sequence");
  now=restarted.until;q.offer(40,card,now,true);task=q.poll(40);
  check(!q.readinessCurrent(restarted),"a newly running current observation retires the old timer identity");
  Readiness replacement=q.finishHostNotReady(task,now,7);
  check(replacement.attempt==2,"starting work before its timer fires still preserves the existing readiness budget");
  q.discardReadiness(restarted);
  check(!q.releaseReadiness(restarted,now+RETRY_MS)&&q.offer(40,card,now,true)==Admission.BACKOFF,"a stale same-key callback cannot remove or release a later completed attempt");
  ContentLanguageCache.Item negative=item(802,"library:802","raw"),failed=item(803,"library:803","raw");
  q.offer(40,negative,now);q.finish(q.poll(40),now,false);q.offer(40,failed,now);q.finish(q.poll(40),now,true);
  q.clearReadiness();
  check(!q.releaseReadiness(replacement,now+RETRY_MS),"preparation withdrawal revokes the exact old readiness wake");
  check(q.offer(40,negative,now+HOST_RETRY_MS)==Admission.BACKOFF&&q.offer(40,failed,now+HOST_RETRY_MS)==Admission.BACKOFF,"readiness withdrawal never clears ordinary failure or ten-minute negative records");
  q.offer(40,card,now,true);Readiness prepared=q.finishHostNotReady(q.poll(40),now,8);
  check(prepared.attempt==1,"new preparation gets its own bounded readiness sequence");
  q.advance(41);check(!q.releaseReadiness(prepared,now+RETRY_MS)&&q.size()==0,"epoch withdrawal neither wakes nor replays obsolete readiness work");
 }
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
  check(q.offer(2,item(LIMIT+99,"catalog:songs:"+(LIMIT+99),"original"),1)==Admission.FULL,"queue saturation never grows memory unbounded");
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
  priority();reconnect();representativeIdentity();hostReadiness();
  System.out.println("Visible resource queue: "+count+" admission/deduplication/epoch/bounds checks; no network or host acceptance implied");
 }
}
