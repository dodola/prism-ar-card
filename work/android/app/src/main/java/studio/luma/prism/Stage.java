package studio.luma.prism;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;

final class Stage extends View {
    final Hud hud;
    int page;
    long reveal;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private Shader shade;
    Engine.Frame frame;
    boolean comparing,demo=true,controls=true;
    boolean running,started;
    long epoch,offset;
    Stage(Context c){super(c);setFocusable(true);hud=new Hud(c);}
    void change(int i){
        page=i;reveal=now();
        if(page==1 && !started && frame!=null && frame.lock()==2){started=running=true;epoch=now();}
        invalidate();
    }
    static long now(){return SystemClock.elapsedRealtime();}
    long time(){return offset+(running?now()-epoch:0);}
    void clear(boolean d){
        demo=d;frame=null;started=running=false;offset=0;comparing=false;invalidate();
    }
    void set(Engine.Frame f){
        if((frame==null || frame.lock()==0) && f.lock()==2)reveal=now();
        frame=f;
        if(page==1 && !started && f.lock()==2){started=running=true;epoch=now();}
        invalidate();
    }
    void toggle(){
        if(!started)return;
        offset=time();epoch=now();running=!running;invalidate();
    }
    void zero(){epoch=now();offset=0;invalidate();}
    protected void onSizeChanged(int w,int h,int ow,int oh){
        if(h<1)return;
        shade=new LinearGradient(0,0,0,h,new int[]{0x99030c16,0x00030c16,0x00030c16,0xbc060f1b},
                new float[]{0,.23f,.78f,1},Shader.TileMode.CLAMP);
    }
    protected void onDraw(Canvas c){
        int w=getWidth(),h=getHeight();
        c.drawColor(0xff0b1420);
        Engine.Frame f=frame;
        if(f!=null){
            int rot=demo?0:(f.orientation-getDisplay().getRotation()*90+360)%360;
            Bitmap b=f.image;
            float iw=b.getWidth(),ih=b.getHeight();
            float dw=(rot%180==0)?iw:ih,dh=(rot%180==0)?ih:iw;
            float scale=Math.max(w/dw,h/dh);
            // Keep the complete sample in view even on square or extra wide displays.
            if(demo)scale=Math.min(scale,Math.min(w/1700f,h/1020f));
            c.save();
            c.translate(w*.5f,h*.5f);c.scale(scale,scale);c.rotate(rot);
            c.translate(-iw/2,-ih/2-(demo?Math.min(45f,Math.max(0,(ih-h/scale)/2)):0));
            c.drawBitmap(b,0,0,p);
            if(!comparing && f.lock()!=0 && f.v[8]>0){
                hud.render(c,f,time(),running,page,reveal);
                if(demo)postInvalidateDelayed(32);
            }else if(!demo && controls && !comparing){
                for(int i=0;i<2;i++)if((f.tags()&(1<<i))!=0){
                    int start=9+8*i;p.setColor(0xffa5edff);p.setStrokeWidth(2.4f/scale);
                    for(int k=0;k<4;k++){
                        int j=start+2*k,n=start+2*((k+1)%4);
                        c.drawLine(f.v[j],f.v[j+1],f.v[n],f.v[n+1],p);
                    }
                }
                p.setColor(Color.WHITE);
            }
            c.restore();
        }
        if(controls && !comparing && shade!=null){
            p.setShader(shade);c.drawRect(0,0,w,h,p);p.setShader(null);
        }
    }
}
