package studio.luma.prism;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Matrix;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.DisplayMetrics;

/** Retain the unmodified tracked plane. Resizing moves the optical panel, never the card. */
final class Projection {
    private static final String STORE="prism.layout.4";
    private final SharedPreferences prefs;
    private final Matrix project=new Matrix(),unproject=new Matrix();
    private static final float[] PLANE={-24,-74,220,-74,220,74,-24,74};
    private static final float[] TAG_CARD={-51,-69,17,-69,17,69,-51,69};
    private static final float ANCHOR=-17.6f;
    private final float[] box=new float[8],corners=new float[8];
    final float[] handles=new float[8];
    private final Paint edge=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private String key="";
    float width=1,height=1,dx=0,dy=0,gloss=.72f;
    int foil=1,look=0;
    boolean adjusting;
    Projection(Context ctx){
        prefs=ctx.getSharedPreferences(STORE,Context.MODE_PRIVATE);
        dp=ctx.getResources().getDisplayMetrics().density;
    }
    void bind(String id){
        if(id==null||id.equals(key))return;
        key=id;load();
    }
    static float clamp(float v,float min,float max){return Math.min(max,Math.max(min,v));}
    void reset(){width=height=1;dx=dy=0;foil=1;gloss=.72f;look=0;}
    void load(){
        width=prefs.getFloat(key+".w",1);height=prefs.getFloat(key+".h",1);
        dx=prefs.getFloat(key+".x",0);dy=prefs.getFloat(key+".y",0);
        foil=prefs.getInt(key+".foil",1);look=prefs.getInt(key+".look",0);
        gloss=prefs.getFloat(key+".gloss",.72f);
    }
    void save(){
        prefs.edit().putFloat(key+".w",width).putFloat(key+".h",height)
             .putFloat(key+".x",dx).putFloat(key+".y",dy)
             .putInt(key+".foil",foil).putInt(key+".look",look)
             .putFloat(key+".gloss",gloss).apply();
    }
    static void remove(Context ctx,String id){
        SharedPreferences.Editor e=ctx.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit();
        for(String k:new String[]{".w",".h",".x",".y",".foil",".look",".gloss"})e.remove(id+k);
        e.apply();
    }
    void accept(Engine.Frame f){
        f.hasCard=false;
        if(f.lock()==0)return;
        System.arraycopy(f.v,0,f.raw,0,9);
        if(!project.setPolyToPoly(PLANE,0,f.raw,0,4))return;
        if(f.face()==0)project.mapPoints(f.card,TAG_CARD);
        else System.arraycopy(f.v,9,f.card,0,8);
        f.hasCard=f.lock()==2&&sane(f.card);
        apply(f);
    }
    private static boolean sane(float[] xy){
        float winding=0;
        for(int i=0;i<8;i+=2){
            int j=(i+2)&7,k=(i+4)&7;
            if(!Float.isFinite(xy[i])||!Float.isFinite(xy[i+1])||Math.abs(xy[i])>65536||Math.abs(xy[i+1])>65536)return false;
            float cross=(xy[j]-xy[i])*(xy[k+1]-xy[i+1])-(xy[k]-xy[i])*(xy[j+1]-xy[i+1]);
            if(Math.abs(cross)<2||cross*winding<0)return false;
            winding=cross;
        }
        return true;
    }
    void apply(Engine.Frame f){
        if(f==null||f.lock()==0)return;
        width=clamp(width,.4f,1.8f);height=clamp(height,.4f,1.8f);
        dx=clamp(dx,-245,139);dy=clamp(dy,-118,118);
        if(width==1 && height==1 && dx==0 && dy==0){
            System.arraycopy(f.raw,0,f.v,0,8);return;
        }
        for(int i=0;i<8;i+=2){
            corners[i]=ANCHOR+(PLANE[i]-ANCHOR)*width+dx;
            corners[i+1]=PLANE[i+1]*height+dy;
        }
        project.mapPoints(corners);
        System.arraycopy(sane(corners)?corners:f.raw,0,f.v,0,8);
    }
    boolean local(Matrix sensorToView,float[] point){
        if(!sensorToView.invert(unproject))return false;
        unproject.mapPoints(point);
        if(!project.invert(unproject))return false;
        unproject.mapPoints(point);return Float.isFinite(point[0])&&Float.isFinite(point[1]);
    }
    int handleAt(float x,float y){
        int near=-1;float min=dp*26;
        for(int i=0;i<8;i+=2){
            float d=(float)Math.hypot(x-handles[i],y-handles[i+1]);
            if(d<min){min=d;near=i/2;}
        }
        return near;
    }
    void decorate(Canvas c,Engine.Frame f,Matrix sensorToView){
        if(!adjusting||f==null||f.lock()==0)return;
        if(!unproject.setPolyToPoly(PLANE,0,f.v,0,4))return;
        for(int i=0;i<8;i+=2){
            box[i]=(i==0||i==6)?ANCHOR:202;
            box[i+1]=i<4?-68.5f:68.5f;
        }
        unproject.mapPoints(handles,box);
        sensorToView.mapPoints(handles);
        edge.setStyle(Paint.Style.STROKE);
        for(int i=0;i<8;i+=2){
            int j=(i+2)&7;
            edge.setColor(0x90ffcf77);edge.setStrokeWidth(dp*.72f);
            c.drawLine(handles[i],handles[i+1],handles[j],handles[j+1],edge);
        }
        edge.setStyle(Paint.Style.FILL);
        for(int i=0;i<8;i+=2){
            float x=handles[i],y=handles[i+1];edge.setColor(0x51051017);c.drawCircle(x,y,dp*10,edge);
            edge.setColor(0xffffcf7a);c.drawCircle(x,y,dp*6.5f,edge);
            edge.setColor(0xff252c37);c.drawCircle(x,y,dp*3.4f,edge);
        }
    }
}
