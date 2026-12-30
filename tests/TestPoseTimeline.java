package studio.luma.prism;
public class TestPoseTimeline {
    static final long MS=1000000L;
    static final int FACE=24,SECOND=40;
    static final PoseTimeline timeline=new PoseTimeline();
    static final float[] in={0,0,160,0,160,100,0,100,1, 0,0,63,0,63,100,0,100,0,0,0,0,0,0,0,0};
    static final float[] out=new float[25];
    static final long[] stats=new long[2];
    static void publish(int ms,int state,int x){
        float[] p=in.clone();
        for(int i=0;i<8;i+=2){p[i]+=x;p[9+i]+=x;}
        timeline.publish(ms*MS,state,p,6*MS);
        p[0]=999; // Test ownership when a producer reuses its buffer.
    }
    static void verify(int ms,int state,float expected){
        int result=timeline.read(ms*MS,out,stats);
        if(result!=state||Math.abs(out[0]-expected)>.02f)
            throw new AssertionError(ms+" got "+result+" "+out[0]+" expected "+state+" "+expected);
        if(state==FACE && (out[8]!=1||Math.abs(out[9]-expected)>.02f))
            throw new AssertionError("Misaligned face or alpha");
    }
    public static void main(String[] args){
        verify(80,0,0);
        publish(100,FACE,0);publish(120,FACE,10);
        verify(110,FACE,0);verify(129,FACE,10);
        publish(140,FACE,20);
        verify(140,FACE,20);verify(150,FACE,25);verify(200,FACE,31.2f);
        if(stats[0]!=140*MS||stats[1]!=6*MS)throw new AssertionError("Clocks");
        verify(225,20,20);
        if(out[8]>=1||out[8]<=0)throw new AssertionError("Fade");
        verify(280,0,0);
        publish(160,FACE,10);verify(170,FACE,10);
        publish(180,FACE,10);verify(190,FACE,10);
        publish(200,SECOND,80);publish(199,FACE,90);verify(210,SECOND,80);
        publish(220,0,0);verify(225,0,0);
        publish(250,FACE,90);verify(261,FACE,90);
        publish(500,FACE,110);verify(512,FACE,110);
        publish(530,11,12);verify(541,11,12);
        PoseTimeline rotating=new PoseTimeline();
        for(int i=0;i<3;i++){
            float[] corners=in.clone();
            corners[2]+=i*20;corners[4]+=i*20;
            rotating.publish((600+i*20)*MS,FACE,corners,MS);
        }
        rotating.read(660*MS,out,stats);
        if(out[0]!=0||out[2]!=200||out[9]!=0||out[11]!=63)
            throw new AssertionError("Screen pivot must not drag the card");
        PoseTimeline moving=new PoseTimeline();
        for(int i=0;i<3;i++){
            float[] corners=in.clone();
            for(int x=0;x<8;x+=2){corners[x]+=i*6;corners[9+x]+=i*6;}
            corners[2]+=i*15;corners[4]+=i*15;
            moving.publish((700+i*20)*MS,FACE,corners,MS);
        }
        moving.read(760*MS,out,stats);
        if(out[0]!=18||out[9]!=18||out[2]!=208||out[11]!=81)
            throw new AssertionError("Screen drift changed the predicted card position");
        PoseTimeline hybrid=new PoseTimeline();
        long[] metrics=new long[3];
        for(int i=0;i<3;i++){
            float[] corners=in.clone();
            for(int x=0;x<8;x+=2){corners[x]+=i*6;corners[9+x]+=i*6;}
            hybrid.publish((800+i*20)*MS,FACE,corners,MS,i==2?3:1);
        }
        hybrid.read(830*MS,out,metrics);
        if(metrics[2]!=1||out[0]!=6)throw new AssertionError("Future source leaked into displayed frame");
        hybrid.read(850*MS,out,metrics);
        if(metrics[2]!=3||out[0]!=12)throw new AssertionError("Predicted across engine switch");
        hybrid.read(980*MS,out,metrics);
        if(metrics[2]!=0)throw new AssertionError("Stale tracking source");
        System.out.println("PASS source timing, handoff, timing, reversal, motion cap, switch, fade, pivot and common translation");
    }
}
