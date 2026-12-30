package studio.luma.prism;

import java.util.Arrays;
import static studio.luma.prism.HybridTracker.*;

public class TestHybridTracker {
    static final long FRAME=33_000_000L;
    static final int FIRST=24, SECOND=40, FADE=20;
    static void check(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
    }

    // Synthetic calibrated camera and the same physical plane as card_tracker.cpp.
    static final class Target {
        final float[] card=new float[8],panel=new float[8];
        Target(double aspect,double yaw,double pitch,double roll,double cx,double cy){
            double a=Math.toRadians(yaw),b=Math.toRadians(pitch),r=Math.toRadians(roll);
            int[] px={-24,220,220,-24},py={-74,-74,74,74};
            for(int i=0;i<8;i++){
                int k=i%4;
                float[] dst=i<4?card:panel;
                double x=i<4?(k==0||k==3?-.5:.5)*aspect:aspect*.5-.012+(px[k]+17)*.9/138;
                double y=i<4?(k<2?-.5:.5):py[k]*.9/138;
                double u=x*Math.cos(a),v=y*Math.cos(b)+x*Math.sin(a)*Math.sin(b);
                double scale=700/(4+y*Math.sin(b)-x*Math.sin(a)*Math.cos(b));
                dst[2*k]=(float)(cx+scale*(u*Math.cos(r)-v*Math.sin(r)));
                dst[2*k+1]=(float)(cy+scale*(u*Math.sin(r)+v*Math.cos(r)));
            }
        }
        Target(double cx){this(.63,0,0,0,cx,360);}
        float[] nativeFrame(){
            float[] out=new float[25];
            System.arraycopy(card,0,out,9,8);
            System.arraycopy(panel,0,out,0,8);
            out[8]=1;
            return out;
        }
        int tick(HybridTracker tracker,int n,int state,float[] v,int id,float confidence){
            return tracker.combine(n*FRAME,state,v,id,card,panel,confidence);
        }
    }

    static int rotations(){
        int samples=0;
        HybridTracker h=new HybridTracker();
        for(double aspect:new double[]{.63,1.57}){
            for(int roll:new int[]{0,90,180,270}){
                for(int yaw:new int[]{-62,0,62}){
                    for(int pitch:new int[]{-36,0,36}){
                        // Both engines confirm even a fast reversal, so the previous
                        // position must not leak into the current frame.
                        int x=(samples%2==0?280:810);
                        Target cv=new Target(aspect,yaw,pitch,roll,x,360);
                        Target ar=new Target(aspect,yaw,pitch,roll,x+4,358);
                        float[] v=cv.nativeFrame(),raw=v.clone();
                        check(ar.tick(h,++samples,FIRST,v,1,.9f)==FIRST && h.source()==FUSED,"rotation "+samples);
                        float dx=v[9]-raw[9],dy=v[10]-raw[10];
                        check(dx>0 && dx<4 && dy<0 && dy>-2,"fusion between observations");
                        for(int i=0;i<8;i+=2){
                            for(int start:new int[]{0,9}){
                                check(Math.abs(v[start+i]-raw[start+i]-dx)<.001f &&
                                      Math.abs(v[start+i+1]-raw[start+i+1]-dy)<.001f,"independent panel drift");
                            }
                        }
                        check(v[8]==1,"alpha");
                    }
                }
            }
        }
        return samples;
    }

    static void preserveNative(){
        HybridTracker h=new HybridTracker();
        Target target=new Target(400);
        float[] raw=target.nativeFrame();
        Arrays.fill(raw,17,25,123);
        float[] v=raw.clone();
        int n=0;
        for(int state:new int[]{0,1,2,3,4,5,6,7,8,9,10,11,FADE,FIRST,SECOND}){
            check(h.combine(++n*FRAME,state,v,0,null,null,0)==state,"native state");
            check(Arrays.equals(raw,v) && h.source()==(state==0?NONE:VISION),"native ownership");
            if(state>0 && state<16){
                check(target.tick(h,++n,state,v,1,.95f)==state && h.source()==VISION,"tag mask");
                check(Arrays.equals(raw,v),"tag slots overwritten");
            }
        }
        check(target.tick(h,++n,SECOND,v,1,.99f)==SECOND && h.source()==VISION,"wrong face");
        check(target.tick(h,++n,FADE,v,2,.99f)==FADE && h.source()==VISION,"wrong fading face");
        check(Arrays.equals(raw,v),"conflict altered output");
    }

    static void handoff(){
        HybridTracker h=new HybridTracker();
        Target a=new Target(400),b=new Target(460),c=new Target(490);
        float[] v=a.nativeFrame();
        check(a.tick(h,1,FIRST,v,1,.85f)==FIRST && h.source()==FUSED,"seed");
        Arrays.fill(v,17,25,98);
        v[8]=.3f;
        check(b.tick(h,2,FADE,v,1,.85f)==FIRST && h.source()==SPATIAL,"live handoff");
        check(Arrays.equals(v,b.nativeFrame()),"fade blended with live measurement");
        check(h.combine(3*FRAME,0,v,0,null,null,0)==0 && h.source()==NONE,"no pose after removal");
        check(c.tick(h,4,0,v,1,.85f)==0 && h.source()==NONE,"premature re-lock");
        check(c.tick(h,4,0,v,1,.85f)==0 && c.tick(h,3,0,v,1,.85f)==0,"repeated frames");
        check(c.tick(h,5,0,v,1,.85f)==FIRST && Arrays.equals(v,c.nativeFrame()),"second fresh frame");
        check(c.tick(h,6,0,v,2,.85f)==0,"new face requires verification");
        check(c.tick(h,7,0,v,2,.85f)==SECOND,"confirmed second face");
        check(c.tick(h,20,0,v,2,.85f)==0,"expired history");
        check(c.tick(h,21,0,v,2,.6f)==0 && c.tick(h,22,0,v,2,.9f)==0,"weak frame cannot confirm");
        // Producers recycle their input buffers immediately.
        Arrays.fill(c.card,0);Arrays.fill(c.panel,0);
        check(b.tick(h,23,0,v,2,.9f)==SECOND && Arrays.equals(v,b.nativeFrame()),"aliased history");
        check(b.tick(h,24,1,v,2,.9f)==1 && b.tick(h,25,0,v,2,.9f)==0,"partial pair priority");
    }

    static void jumps(){
        Target normal=new Target(420),far=new Target(810);
        HybridTracker h=new HybridTracker();
        float[] v=normal.nativeFrame();
        normal.tick(h,1,FIRST,v,1,.95f);
        check(far.tick(h,2,FIRST,v,1,.95f)==FIRST && h.source()==VISION &&
              Arrays.equals(v,normal.nativeFrame()),"spatial outlier");
        normal.tick(h,3,FIRST,v,1,.95f);
        v=far.nativeFrame();
        check(normal.tick(h,4,FIRST,v,1,.95f)==FIRST && h.source()==SPATIAL &&
              Arrays.equals(v,normal.nativeFrame()),"vision outlier");
        v=far.nativeFrame();
        check(normal.tick(h,5,FIRST,v,1,.95f)==FIRST && h.source()==VISION &&
              Arrays.equals(v,far.nativeFrame()),"stale AR overrode repeated optical motion");
        v=normal.nativeFrame();
        normal.tick(h,6,FIRST,v,1,.95f);
        v[2]+=170;v[4]+=170;
        check(normal.tick(h,7,FIRST,v,1,.95f)==FIRST && h.source()==SPATIAL &&
              Arrays.equals(v,normal.nativeFrame()),"far edge stretched");
        check(far.tick(h,8,0,v,1,.95f)==0,"single spatial jump");
        check(far.tick(h,9,0,v,1,.95f)==FIRST && Arrays.equals(v,far.nativeFrame()),"confirmed reacquisition");
        check(normal.tick(h,10,0,v,1,.95f)==0,"reversal requires evidence");
    }

    static void invalid(){
        HybridTracker h=new HybridTracker();
        Target a=new Target(400);
        float[] v=a.nativeFrame();
        int n=0;
        for(float quality:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY,1.1f}){
            check(a.tick(h,++n,FIRST,v,1,quality)==FIRST && h.source()==VISION,"invalid confidence");
        }
        for(float[] bad:new float[][]{null,new float[7],new float[8],
                   {0,0,80,0,0,80,80,80},{0,0,0,80,80,80,80,0},new Target(810).card,
                   {Float.NaN,0,80,0,80,80,0,80},{0,0,Float.POSITIVE_INFINITY,0,80,80,0,80}}){
            for(int i=0;i<2;i++){
                check(h.combine(++n*FRAME,0,v,1,bad,a.panel,.95f)==0,"invalid card");
                check(h.combine(++n*FRAME,0,v,1,a.card,bad,.95f)==0,"invalid panel");
            }
        }
        check(Arrays.equals(v,a.nativeFrame()),"invalid data leaked into native buffer");
    }

    public static void main(String[] args){
        int samples=rotations();
        preserveNative();handoff();jumps();invalid();
        System.out.println("PASS "+samples+" perspective poses, shared anchor, reversal, tags, handoff, stale frames, outliers and invalid inputs");
    }
}
