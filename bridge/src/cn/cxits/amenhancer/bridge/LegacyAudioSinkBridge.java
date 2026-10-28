// SPDX-License-Identifier: GPL-3.0-only
package cn.cxits.amenhancer.bridge;
import java.nio.ByteBuffer; import com.google.android.exoplayer2.PlaybackParameters; import com.google.android.exoplayer2.audio.*; import java.lang.reflect.*;
/** Concrete interface bridge: does not wrap checked errors even when the host strips Throws metadata. */
public final class LegacyAudioSinkBridge implements AudioSink {
 private final InvocationHandler handler;
 private static final Method[] METHODS=new Method[21];
 static {try{
METHODS[0]=AudioSink.class.getMethod("configure" ,int.class,int.class,int.class,int.class,int[].class,int.class,int.class);
METHODS[1]=AudioSink.class.getMethod("disableTunneling");
METHODS[2]=AudioSink.class.getMethod("enableTunnelingV21" ,int.class);
METHODS[3]=AudioSink.class.getMethod("flush");
METHODS[4]=AudioSink.class.getMethod("getCurrentPositionUs" ,boolean.class);
METHODS[5]=AudioSink.class.getMethod("getPlaybackParameters");
METHODS[6]=AudioSink.class.getMethod("handleBuffer" ,ByteBuffer.class,long.class);
METHODS[7]=AudioSink.class.getMethod("handleDiscontinuity");
METHODS[8]=AudioSink.class.getMethod("hasPendingData");
METHODS[9]=AudioSink.class.getMethod("isEnded");
METHODS[10]=AudioSink.class.getMethod("pause");
METHODS[11]=AudioSink.class.getMethod("play");
METHODS[12]=AudioSink.class.getMethod("playToEndOfStream");
METHODS[13]=AudioSink.class.getMethod("reset");
METHODS[14]=AudioSink.class.getMethod("setAudioAttributes" ,AudioAttributes.class);
METHODS[15]=AudioSink.class.getMethod("setAudioSessionId" ,int.class);
METHODS[16]=AudioSink.class.getMethod("setAuxEffectInfo" ,AuxEffectInfo.class);
METHODS[17]=AudioSink.class.getMethod("setListener" ,AudioSink.Listener.class);
METHODS[18]=AudioSink.class.getMethod("setPlaybackParameters" ,PlaybackParameters.class);
METHODS[19]=AudioSink.class.getMethod("setVolume" ,float.class);
METHODS[20]=AudioSink.class.getMethod("supportsOutput" ,int.class,int.class);
}catch(Exception e){throw new ExceptionInInitializerError(e);}}
 public LegacyAudioSinkBridge(InvocationHandler h){if(h==null)throw new NullPointerException("handler");handler=h;}
 @SuppressWarnings("unchecked") private static <E extends Throwable,R> R raise(Throwable t)throws E{throw (E)t;}
 private Object dispatch(int id,Object[] args){try{return handler.invoke(this,METHODS[id],args);}catch(Throwable t){return LegacyAudioSinkBridge.<RuntimeException,Object>raise(t);}}

public void configure(int a0,int a1,int a2,int a3,int[] a4,int a5,int a6){dispatch(0,new Object[]{a0,a1,a2,a3,a4,a5,a6});}
public void disableTunneling(){dispatch(1,new Object[]{});}
public void enableTunnelingV21(int a0){dispatch(2,new Object[]{a0});}
public void flush(){dispatch(3,new Object[]{});}
public long getCurrentPositionUs(boolean a0){return ((Long)dispatch(4,new Object[]{a0})).longValue();}
public PlaybackParameters getPlaybackParameters(){return (PlaybackParameters)dispatch(5,new Object[]{});}
public boolean handleBuffer(ByteBuffer a0,long a1){return ((Boolean)dispatch(6,new Object[]{a0,a1})).booleanValue();}
public void handleDiscontinuity(){dispatch(7,new Object[]{});}
public boolean hasPendingData(){return ((Boolean)dispatch(8,new Object[]{})).booleanValue();}
public boolean isEnded(){return ((Boolean)dispatch(9,new Object[]{})).booleanValue();}
public void pause(){dispatch(10,new Object[]{});}
public void play(){dispatch(11,new Object[]{});}
public void playToEndOfStream(){dispatch(12,new Object[]{});}
public void reset(){dispatch(13,new Object[]{});}
public void setAudioAttributes(AudioAttributes a0){dispatch(14,new Object[]{a0});}
public void setAudioSessionId(int a0){dispatch(15,new Object[]{a0});}
public void setAuxEffectInfo(AuxEffectInfo a0){dispatch(16,new Object[]{a0});}
public void setListener(AudioSink.Listener a0){dispatch(17,new Object[]{a0});}
public void setPlaybackParameters(PlaybackParameters a0){dispatch(18,new Object[]{a0});}
public void setVolume(float a0){dispatch(19,new Object[]{a0});}
public boolean supportsOutput(int a0,int a1){return ((Boolean)dispatch(20,new Object[]{a0,a1})).booleanValue();}
public String toString(){return "AMEnhancer verified-shape AudioSink bridge";}
}