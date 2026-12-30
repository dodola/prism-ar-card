package studio.luma.prism;

import java.util.Arrays;

/** Reconcile the latest sensor images and asynchronously measured poses in sensor time.
 * Never extrapolate past the timestamp of the displayed image. */
final class PoseTimeline {
    private static final long MS=1000000L;
    private static final class Sample {
        final float[] points=new float[25];
        int state,source;long stamp,cost;
    }
    private Sample latest=new Sample(),older=new Sample();
    private final float[] velocity=new float[16];
    private final float[] lastStep=new float[16];
    private boolean hadStep,valid;
    private long interval;
    void publish(long time,int state,float[] points,long cost) {
        publish(time,state,points,cost,0);
    }
    synchronized void publish(long time,int state,float[] points,long cost,int source) {
        if(time<=latest.stamp || state<0)return;
        Sample tmp=older;older=latest;latest=tmp;
        latest.stamp=time;latest.state=state;latest.cost=cost;latest.source=source;
        System.arraycopy(points,0,latest.points,0,25);
        interval=time-older.stamp;
        valid=false;
        if(state!=older.state || source!=older.source || (state&12)!=8 || interval<6*MS || interval>93*MS){
            hadStep=false;return;
        }
        final boolean artwork=state>=16;
        final int n=artwork?16:8;
        // Estimate motion at the physical card, not the far end of its
        // projected screen. Rotation around a stationary card is not a pan.
        final int anchor=artwork?8:0;
        float dx=0,dy=0,prevX=0,prevY=0;
        for(int i=0;i<n;i++){
            int k=i<8?i:i+1;
            float delta=latest.points[k]-older.points[k];
            if(i>=anchor){if((i&1)==0){dx+=delta;prevX+=lastStep[i];}else{dy+=delta;prevY+=lastStep[i];}}
            velocity[i]=delta;lastStep[i]=delta;
        }
        // A direction reversal, first observation, or a large jump is a new motion.
        double speed=Math.hypot(dx,dy)*.25;
        int a=artwork?9:0;
        double height=Math.max(Math.hypot(points[a]-points[a+6],points[a+1]-points[a+7]),
                               Math.hypot(points[a]-points[a+2],points[a+1]-points[a+3]));
        valid=hadStep && speed>.85 && speed<height*.35 &&
              dx*prevX+dy*prevY>.25*Math.hypot(dx,dy)*Math.hypot(prevX,prevY);
        hadStep=true;
        if(!valid)return;
        float cap=(float)Math.max(2.5,speed*.55);
        // Trust translation more than a noisy perspective change at the far edge.
        for(int i=0;i<n;i++){
            float mean=(i%2==0?dx:dy)*.25f;
            // The extrapolated overlay and foil must stay attached to the
            // same reference. Only measured frames can change their shape.
            velocity[i]=artwork?mean:mean+.55f*Math.max(-cap,Math.min(cap,velocity[i]-mean));
        }
    }
    /** Package the pose timestamp and processing cost with the returned coordinates. */
    synchronized int read(long time,float[] dst,long[] stats){
        Sample s=latest.stamp<=time?latest:older;
        long gap=time-s.stamp;
        stats[0]=s.stamp;stats[1]=s.cost;
        if(stats.length>=3)stats[2]=0;
        if(s.stamp==0||gap<0||gap>135*MS){
            Arrays.fill(dst,0);return 0;
        }
        if(stats.length>=3)stats[2]=s.source;
        System.arraycopy(s.points,0,dst,0,25);
        int state=s.state;
        if((state&12)==0)return state;
        if(gap>70*MS) {
            dst[8]*=(135*MS-gap)/(65f*MS);
            return (state&~12)|4;
        }
        if(gap>0&&s==latest&&valid){
            float fraction=Math.min(1.12f,Math.min(43*MS,gap)/(float)interval);
            for(int i=0;i<(state>=16?16:8);i++)dst[i<8?i:i+1]+=velocity[i]*fraction;
        }
        return state;
    }
}
