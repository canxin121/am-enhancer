package cn.cxits.amenhancer;
import java.util.*;
/** Finite, bounded system attenuation envelopes. Unity does not touch the native samples. */
final class SystemGainEnvelope {
 private final LinkedHashMap<Integer,Shape> shapes=new LinkedHashMap<>();private float volume=1f;
 private static final class Shape {final float[] time,value;final long duration;double position;long at;int direction=1;boolean deferred;Shape(float[] t,float[] v,long d){time=t;value=v;duration=d;}}
 boolean contains(int id){return shapes.containsKey(id);}
 boolean forget(int id){return shapes.remove(id)!=null;}
 void volume(float v){if(!Float.isFinite(v)||v<0)throw new IllegalArgumentException("Invalid system volume");volume=Math.min(1f,v);}
 void apply(int id,int type,float[] times,float[] values,long duration,int options,int flags,int replaceId,float offset,long now){
  if(id<0||id>100000||(flags&~31)!=0)throw new IllegalArgumentException("Unsupported volume-shape operation");
  if((flags&2)!=0){shapes.remove(id);return;}
  Shape s=shapes.get(id);
  if(type==1&&(s==null||((flags&16)==0&&(flags&1)==0))){
   if(times==null||values==null||times.length!=values.length||times.length<2||times.length>64||duration<=0||duration>120000||(options&~3)!=0)throw new IllegalArgumentException("Invalid system attenuation curve");
   float[] t=times.clone(),v=values.clone();if(t[0]!=0||t[t.length-1]!=1)throw new IllegalArgumentException("Invalid curve range");
   for(int i=0;i<t.length;i++){if(!Float.isFinite(t[i])||(i>0&&t[i]<=t[i-1])||!Float.isFinite(v[i]))throw new IllegalArgumentException("Invalid curve points");if((options&1)!=0){if(v[i]>0)throw new IllegalArgumentException("System curve may not amplify");v[i]=(float)Math.pow(10.0,v[i]/20.0);}if(v[i]<0||v[i]>1)throw new IllegalArgumentException("System curve may not amplify");}
   if(shapes.size()>=8&&!shapes.containsKey(id))throw new IllegalArgumentException("Too many system curves");s=new Shape(t,v,duration);s.at=now;shapes.put(id,s);
  }else if(type!=0&&type!=1)throw new IllegalArgumentException("Unknown curve type");
  if(s==null)throw new IllegalArgumentException("Unknown system curve");
  advance(s,now);if(replaceId>=0&&replaceId!=id)shapes.remove(replaceId);
  s.direction=(flags&1)!=0?-1:1;s.deferred=(flags&8)!=0;
  if(Float.isFinite(offset)){if(offset<0||offset>1)throw new IllegalArgumentException("Curve offset out of range");s.position=offset;}
  s.at=now;
 }
 float gain(long now){double gain=volume;for(Shape s:shapes.values()){advance(s,now);int end=1;while(end<s.time.length-1&&s.position>s.time[end])end++;double x=(s.position-s.time[end-1])/(s.time[end]-s.time[end-1]);x=Math.max(0,Math.min(1,x));gain*=s.value[end-1]+x*(s.value[end]-s.value[end-1]);}return (float)Math.max(0,Math.min(1,gain));}
 boolean animating(long now){for(Shape s:shapes.values()){advance(s,now);if(!s.deferred&&((s.direction>0&&s.position<1)||(s.direction<0&&s.position>0)))return true;}return false;}
 private static void advance(Shape s,long now){if(!s.deferred&&now>s.at)s.position=Math.max(0,Math.min(1,s.position+s.direction*(double)(now-s.at)/s.duration));s.at=now;}
}
