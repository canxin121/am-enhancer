package cn.cxits.amenhancer;
import java.nio.*;
import java.io.*;
import java.util.*;
public final class CoreTests {
    static int assertions;
    static void check(boolean x,String s){assertions++;if(!x)throw new AssertionError(s);}
    static void reject(Runnable r,String s){try{r.run();throw new AssertionError("not rejected: "+s);}catch(IllegalArgumentException|IllegalStateException e){assertions++;}}
    static PcmFormat format(int e,int rate,int delay,int pad){return new PcmFormat(e,2,rate,null,delay,pad);}
    static byte[] bytes(ByteBuffer b){ByteBuffer c=b.duplicate();byte[] a=new byte[c.remaining()];c.get(a);return a;}
    static final class Fake implements Transport {
        final PcmFormat f;final ByteArrayOutputStream out=new ByteArrayOutputStream();final int maxWrite;
        long accepted,completed;boolean play,closed;float gain=1f;String failure;
        Fake(PcmFormat f,int max){this.f=f;maxWrite=max;}
        public int write(ByteBuffer b){if(closed)throw new IllegalStateException("closed");int n=Math.min(b.remaining(),maxWrite*f.frameBytes);byte[] a=new byte[n];b.duplicate().get(a);out.write(a,0,n);accepted+=n/f.frameBytes;return n;}
        public void play(){play=true;}public void pause(){play=false;}
        public void flush(){accepted=completed=0;}public void drain(){}
        public void setVolume(float v){gain=v;}public boolean pending(){return completed<accepted;}
        public long completed(){return completed;}public long accepted(){return accepted;}
        public String failure(){return failure;}public void close(){closed=true;}
    }
    static void formats(){
        for(int e:new int[]{2,21,22,0x20000000,0x30000000})for(int rate:new int[]{44100,48000,88200,96000,176400,192000})check(format(e,rate,0,0).bits>0,"valid PCM");
        reject(()->format(4,48000,0,0),"float");reject(()->new PcmFormat(2,6,48000,null,0,0),"Atmos/downmix");
        reject(()->format(2,48000,-1,0),"negative trim");reject(()->format(2,48000,0,1000000),"unbounded padding");
        reject(()->new PcmFormat(2,2,44100,new int[]{1,0},0,0),"channel swap");
    }
    static void trimmer(){
        Random random=new Random(0x414d4849);
        for(int enc:new int[]{2,21,22})for(int iter=0;iter<120;iter++){
            int frame=format(enc,44100,0,0).frameBytes,n=100+random.nextInt(1200),start=random.nextInt(60),end=random.nextInt(60);
            byte[] input=new byte[n*frame];random.nextBytes(input);PcmGate g=new PcmGate(format(enc,44100,start,end),true);
            ByteArrayOutputStream output=new ByteArrayOutputStream();int offset=0;
            while(offset<input.length){int count=Math.min(input.length-offset,(1+random.nextInt(41))*frame);
                ByteBuffer src=(iter%2==0?ByteBuffer.allocateDirect(count+frame):ByteBuffer.allocate(count+frame));src.position(frame);src.put(input,offset,count).flip();src.position(frame);
                ByteBuffer view=(iter%3==0?src.asReadOnlyBuffer():src);int originalLimit=view.limit();
                while(view.hasRemaining()){g.accept(view);while(g.hasOutput()){int take=Math.min(g.pending().remaining(),(1+random.nextInt(17))*frame);ByteBuffer c=g.pending().duplicate();byte[] b=new byte[take];c.get(b);output.write(b,0,b.length);g.consumeOutput(take);}}
                check(view.limit()==originalLimit,"caller limit preserved");offset+=count;
            }
            g.finish();while(g.hasOutput()){byte[] b=bytes(g.pending());output.write(b,0,b.length);g.consumeOutput(b.length);}
            int from=Math.min(n,start)*frame,to=Math.max(Math.min(n,start),n-end)*frame;
            check(Arrays.equals(output.toByteArray(),Arrays.copyOfRange(input,from,to)),"trimming retained exact samples");
            check(g.ended(),"EOS");
        }
        PcmGate g=new PcmGate(format(21,96000,0,0),true);reject(()->g.accept(ByteBuffer.wrap(new byte[7])),"partial 24bit frame");
    }
    static void stateMachine(){
        ArrayList<Fake> opened=new ArrayList<>();SinkEngine e=new SinkEngine(f->{Fake t=new Fake(f,3);opened.add(t);return t;});
        PcmFormat f=format(2,44100,2,3);e.configure(f);e.play();byte[] data=new byte[4*20];for(int i=0;i<data.length;i++)data[i]=(byte)i;
        ByteBuffer b=ByteBuffer.wrap(data).asReadOnlyBuffer();int guard=0;while(!e.handle(b,1000000)&&guard++<1000){}
        check(!b.hasRemaining(),"input consumed");while(true){e.end();Fake t=opened.get(0);t.completed=t.accepted;if(e.ended())break;if(++guard>1000)throw new AssertionError("EOS stalled");}
        Fake first=opened.get(0);check(Arrays.equals(first.out.toByteArray(),Arrays.copyOfRange(data,8,68)),"end-to-end delay/padding");
        check(e.position()==1000000+15*1000000L/44100,"USB completion clock");
        e.configure(format(2,44100,0,0));ByteBuffer next=ByteBuffer.wrap(new byte[4*8]);while(!e.handle(next,2000000)){}
        check(opened.size()==1,"same-format reuse (no DAC reopen)");check(!first.closed,"old transport retained");
        e.configure(format(21,96000,0,0));ByteBuffer high=ByteBuffer.wrap(new byte[6*10]);check(!e.handle(high,3000000),"different rate waits for drain");check(high.position()==0,"new source not consumed during drain");
        first.completed=first.accepted;while(!e.handle(high,3000000)){}check(opened.size()==2&&first.closed,"different-rate reopen");
        e.pause();check(!opened.get(1).play,"pause reaches transport");e.play();check(opened.get(1).play,"resume reaches transport");
        e.volume(.2f);check(opened.get(1).gain==.2f,"host attenuation is preserved, not converted into pause");e.volume(1);check(opened.get(1).gain==1f,"unity restore");
        e.flush();check(opened.get(1).accepted==0,"seek resets counters");check(e.position()==Long.MIN_VALUE,"seek invalidates clock until next PCM");
        ByteBuffer seek=ByteBuffer.wrap(new byte[6*4]);while(!e.handle(seek,5000000)){}check(e.position()==5000000,"seek anchors media time");
        opened.get(1).failure="detached";reject(()->e.handle(ByteBuffer.wrap(new byte[6]),6000000),"detach not silently consumed");e.reset();check(opened.get(1).closed,"reset releases DAC");
    }
    static void pendingInputGuard(){
        SinkEngine e=new SinkEngine(f->new Fake(f,0));e.configure(format(2,44100,0,0));e.play();
        ByteBuffer large=ByteBuffer.allocate(200000);check(!e.handle(large,0),"backpressure retains input");
        reject(()->e.configure(format(21,96000,0,0)),"cannot reconfigure an unconsumed input");e.reset();
    }
    static void repeatedFlushRegression(){
        for(int count:new int[]{0,1,2,3,8}){
            ArrayList<Fake> opened=new ArrayList<>();
            SinkEngine e=new SinkEngine(f->{Fake t=new Fake(f,1000);opened.add(t);return t;});
            e.configure(format(2,44100,2,0));e.play();
            ByteBuffer first=ByteBuffer.wrap(new byte[40]);while(!e.handle(first,0)){}
            check(opened.get(0).accepted==8,"initial encoder delay applied once");
            opened.get(0).completed=opened.get(0).accepted;
            for(int n=0;n<count;n++)e.flush();
            ByteBuffer seek=ByteBuffer.wrap(new byte[32]);long before=opened.get(0).accepted;
            while(!e.handle(seek,1000000)){}
            check(opened.get(0).accepted-before==8,"repeated flush must not trim new valid PCM: "+count);
            e.reset();
        }
        ArrayList<Fake> opened=new ArrayList<>();SinkEngine e=new SinkEngine(f->{Fake t=new Fake(f,1000);opened.add(t);return t;});
        e.configure(format(2,48000,2,0));for(int n=0;n<5;n++)e.flush();e.play();
        ByteBuffer b=ByteBuffer.wrap(new byte[32]);while(!e.handle(b,0)){}
        check(opened.get(0).accepted==6,"first-track flush preserves initial trim");
        opened.get(0).completed=opened.get(0).accepted;e.configure(format(2,48000,3,0));e.flush();e.flush();
        b=ByteBuffer.wrap(new byte[32]);while(!e.handle(b,1000000)){}
        check(opened.get(0).accepted==5,"new configuration has its own trim");e.reset();
    }
    static void timeline(){FrameTimeline t=new FrameTimeline();check(t.position(0,0)==Long.MIN_VALUE,"unknown before anchor");t.anchor(0,1000000,1000);t.anchor(100,5000000,1000);check(t.position(50,200)==1050000,"old segment");check(t.position(101,200)==5001000,"new segment");check(t.position(10000,200)==5100000,"cannot advance past accepted frames");t.reset();check(t.position(0,0)==Long.MIN_VALUE,"reset");}
    public static void main(String[] x){formats();trimmer();stateMachine();pendingInputGuard();repeatedFlushRegression();timeline();System.out.println("AM Enhancer core: "+assertions+" assertions passed");}
}
