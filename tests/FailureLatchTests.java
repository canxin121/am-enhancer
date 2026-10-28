package cn.cxits.amenhancer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
public final class FailureLatchTests {
 static int n;static void ok(boolean b,String s){n++;if(!b)throw new AssertionError(s);}
 public static void main(String[] args)throws Exception{
  FailureLatch f=new FailureLatch();ok(!f.blocked(),"default not blocked");ok(f.trip("dac_open","first fault","cause"),"first cause wins");
  for(int i=0;i<1000;i++){ok(!f.trip("new_song","later","replacement"),"retry must not replace first failure");ok(f.blocked(),"state remains blocked");}
  ok(f.first().stage.equals("dac_open")&&f.first().summary.equals("first fault"),"original diagnostic retained");
  FailureLatch parallel=new FailureLatch();ExecutorService pool=Executors.newFixedThreadPool(8);AtomicInteger wins=new AtomicInteger();CountDownLatch gate=new CountDownLatch(1);
  for(int i=0;i<200;i++){final int id=i;pool.submit(()->{try{gate.await();if(parallel.trip("stage"+id,"fault","detail"))wins.incrementAndGet();}catch(InterruptedException e){Thread.currentThread().interrupt();}});}gate.countDown();pool.shutdown();ok(pool.awaitTermination(5,TimeUnit.SECONDS),"concurrency completes");ok(wins.get()==1,"one error/pause/persistence owner");
  ok(FailureLatch.clip(null,5).equals(""),"null detail safe");ok(FailureLatch.clip("123456",5).equals("12345"),"bounded detail");
  System.out.println("First-fault latch: "+n+" assertions passed");
 }
}
