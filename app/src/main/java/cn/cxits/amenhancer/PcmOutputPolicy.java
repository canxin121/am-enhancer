package cn.cxits.amenhancer;
/** Keep source rate/channels. Prefer a wider real integer output when available for volume math. */
final class PcmOutputPolicy {
    private PcmOutputPolicy(){}
    static int[][] candidates(int sourceBits){
        if(sourceBits==16)return new int[][]{{32,4},{24,4},{24,3},{16,2}};
        if(sourceBits==24)return new int[][]{{32,4},{24,4},{24,3}};
        if(sourceBits==32)return new int[][]{{32,4}};
        throw new IllegalArgumentException("Unsupported integer source precision");
    }
}
