package com.google.android.exoplayer2.audio;
import java.nio.ByteBuffer; import com.google.android.exoplayer2.PlaybackParameters; 
public interface AudioSink {
interface Listener {}
class ConfigurationException extends Exception {}
class WriteException extends Exception {}
class InitializationException extends Exception {}
void configure(int a0,int a1,int a2,int a3,int[] a4,int a5,int a6);
void disableTunneling();
void enableTunnelingV21(int a0);
void flush();
long getCurrentPositionUs(boolean a0);
PlaybackParameters getPlaybackParameters();
boolean handleBuffer(ByteBuffer a0,long a1);
void handleDiscontinuity();
boolean hasPendingData();
boolean isEnded();
void pause();
void play();
void playToEndOfStream();
void reset();
void setAudioAttributes(AudioAttributes a0);
void setAudioSessionId(int a0);
void setAuxEffectInfo(AuxEffectInfo a0);
void setListener(AudioSink.Listener a0);
void setPlaybackParameters(PlaybackParameters a0);
void setVolume(float a0);
boolean supportsOutput(int a0,int a1);
}