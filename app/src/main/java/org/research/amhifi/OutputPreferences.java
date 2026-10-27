package org.research.amhifi;
import android.os.Bundle;
import android.content.SharedPreferences;
/** Desired formats, not invented DAC capabilities. Native open/readback is the final authority. */
final class OutputPreferences {
 static final int[] RATES={0,44100,48000,88200,96000,176400,192000};
 static final int[] BITS={0,16,24,32};static final int[] BUFFERS={100,200,500,1000};
 final int rate,bits,bufferMs;
 OutputPreferences(int rate,int bits,int buffer){if(!contains(RATES,rate)||!contains(BITS,bits)||!contains(BUFFERS,buffer))throw new IllegalArgumentException("不支持的输出参数");this.rate=rate;this.bits=bits;bufferMs=buffer;}
 static boolean contains(int[] list,int value){for(int item:list)if(item==value)return true;return false;}
 static OutputPreferences read(SharedPreferences p){try{return new OutputPreferences(p.getInt("outputRatePreference",0),p.getInt("outputBitsPreference",0),p.getInt("outputBufferMs",200));}catch(IllegalArgumentException e){return new OutputPreferences(0,0,200);}}
 static OutputPreferences from(Bundle b){return new OutputPreferences(b.getInt("rate",0),b.getInt("bits",0),b.getInt("bufferMs",200));}
 Bundle bundle(){Bundle b=new Bundle();b.putInt("rate",rate);b.putInt("bits",bits);b.putInt("bufferMs",bufferMs);return b;}
 void save(SharedPreferences.Editor e){e.putInt("outputRatePreference",rate).putInt("outputBitsPreference",bits).putInt("outputBufferMs",bufferMs);}
 int[] ratesFor(int sourceRate){return rate==0||rate==sourceRate?new int[]{sourceRate}:new int[]{rate,sourceRate};}
 int[][] candidates(int sourceBits){int[][] modes=PcmOutputPolicy.candidates(sourceBits);if(bits==0||bits<sourceBits)return modes;java.util.ArrayList<int[]> ordered=new java.util.ArrayList<>();for(int[] x:modes)if(x[0]==bits)ordered.add(x);for(int[] x:modes)if(x[0]!=bits)ordered.add(x);return ordered.toArray(new int[0][]);}
 static long sourceFrames(long outputFrames,int sourceRate,int outputRate){if(outputFrames<=0||sourceRate<=0||outputRate<=0)return 0;long q=outputFrames/outputRate,r=outputFrames%outputRate;if(q>Long.MAX_VALUE/sourceRate)return Long.MAX_VALUE;return q*sourceRate+r*sourceRate/outputRate;}
 String summary(){return (rate==0?"原采样率":AudioInfoModel.format(24,rate).replace("24 位 · ","")+" · 重采样")+(bits==0?"":" · 优先 "+bits+" 位");}
}
