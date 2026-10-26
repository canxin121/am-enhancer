package org.research.amhifi;
public final class PcmOutputPolicyTests {
 public static void main(String[] args){int n=0;for(int source:new int[]{16,24,32}){int[][] modes=PcmOutputPolicy.candidates(source);if(modes[0][0]!=32||modes[0][1]!=4)throw new AssertionError("Prefer real high precision output");n++;
 for(int[] mode:modes){if(mode[0]<source||mode[1]*8<mode[0])throw new AssertionError("No truncation or invalid slot");n++;}
 if(modes[modes.length-1][0]!=source)throw new AssertionError("Native source fallback remains");n++;}
 try{PcmOutputPolicy.candidates(8);throw new AssertionError("unsupported accepted");}catch(IllegalArgumentException expected){n++;}
 System.out.println("Native-rate output precision: "+n+" assertions passed");}
}
