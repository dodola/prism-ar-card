package studio.luma.prism;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;

final class Stage extends View {
    // Gfxstream can terminate its entire virtual device when recording a
    // perspective scene on a software GLES backend. Keep this one view on
    // Skia's CPU canvas there. Android phone GPUs keep the direct draw path.
    private static final boolean VIRTUAL_DISPLAY="ranchu".equals(android.os.Build.HARDWARE)||
            "goldfish".equals(android.os.Build.HARDWARE);
    final FrameMeter meter=new FrameMeter();
    final Hud hud;
    final WidgetState widgets;
    final FoilLayer foil;
    final Projection layout;
    final PluginRenderer plugin;
    final Matrix sensorToView=new Matrix();
    private final float[] plane={-24,-74,220,-74,220,74,-24,74};
    private final Matrix reverse=new Matrix();
    boolean registering,covered,sleeping;
    int page;
    long reveal;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private Shader shade;
    Engine.Frame frame;
    boolean comparing,demo=true,controls=true;
    boolean running,started;
    long epoch,offset;
    Stage(Context c){
        super(c);setFocusable(true);
        if(VIRTUAL_DISPLAY)setLayerType(View.LAYER_TYPE_SOFTWARE,null);
        hud=new Hud(c);widgets=new WidgetState(c);
        layout=new Projection(c);foil=new FoilLayer(c);
        plugin=new PluginRenderer(c);hud.plugin=plugin;
    }
    void bind(String id){widgets.bind(id);layout.bind(id);}
    void updateLayout(){
        layout.apply(frame);invalidate();
    }
    int sensorRotation(){
        return demo||frame==null||getDisplay()==null?0:(frame.orientation-getDisplay().getRotation()*90+360)%360;
    }
    Bitmap still(){
        if(frame==null)return null;
        Bitmap raw=frame.image;int r=sensorRotation();
        if(r==0)return raw.copy(Bitmap.Config.ARGB_8888,true);
        Matrix rotation=new Matrix();rotation.postRotate(r);
        return Bitmap.createBitmap(raw,0,0,raw.getWidth(),raw.getHeight(),rotation,true);
    }
    boolean interactive(){
        return !registering&&!comparing&&!layout.adjusting&&frame!=null&&frame.lock()==2&&now()-reveal>(demo?310:165)&&!widgets.dialogOpen();
    }
    boolean toPanel(float[] xy,float[] corners){
        if(!reverse.setPolyToPoly(corners,0,plane,0,4))return false;
        reverse.mapPoints(xy);
        return xy[0]>=-19 && xy[0]<=203 && xy[1]>=-69 && xy[1]<=69;
    }
    int buttonAt(float x,float y){
        if(!interactive()||!sensorToView.invert(reverse))return -1;
        float[] pos={x,y};reverse.mapPoints(pos);
        if(!toPanel(pos,frame.v))return -1;
        return hit(pos[0],pos[1]);
    }
    int hit(float x,float y){return page==6?plugin.hit(x,y):widgets.hit(page,x,y);}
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
        if(demo && (frame==null || frame.lock()==0 || frame.face()!=f.face()) && f.lock()==2)reveal=now();
        frame=f;
        layout.accept(f);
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
        Engine.Frame f=frame;
        if(f==null||demo||registering)c.drawColor(0xff0b1420);
        if(f!=null){
            int rot=sensorRotation();
            Bitmap b=f.image;
            float iw=b.getWidth(),ih=b.getHeight();
            float dw=(rot%180==0)?iw:ih,dh=(rot%180==0)?ih:iw;
            float scale=Math.max(w/dw,h/dh);
            // Keep the complete sample in view even on square or extra wide displays.
            if(demo && f.face()==0)scale=Math.min(scale,Math.min(w/1700f,h/1020f));
            if(demo && f.face()>0)scale=Math.min(scale,Math.min(w/(.78f*iw),h/(.84f*ih)));
            if(registering)scale=Math.min(w/dw,h/dh);
            c.save();
            sensorToView.setTranslate(-iw/2,-ih/2-(demo&&f.face()==0?Math.min(45f,Math.max(0,(ih-h/scale)/2)):0));
            sensorToView.postRotate(rot);sensorToView.postScale(scale,scale);
            sensorToView.postTranslate(w*.5f,h*.5f);
            c.concat(sensorToView);
            c.drawBitmap(b,0,0,p);
            if(!comparing && f.lock()!=0 && f.v[8]>0){
                if(layout.foil>0&&layout.gloss>0&&f.hasCard)foil.draw(c,f.card,layout.foil,now(),layout.gloss);
                hud.look=layout.look;
                plugin.hover=page==6&&widgets.pointing?widgets.hover:-1;
                hud.render(c,f,time(),running,page,reveal,widgets,demo?395:200);
                if(!covered&&!sleeping&&(demo||layout.adjusting)){
                    if(VIRTUAL_DISPLAY)postInvalidateDelayed(24);else postInvalidateOnAnimation();
                }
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
            layout.decorate(c,f,sensorToView);
        }
        if(controls && !comparing && shade!=null){
            p.setShader(shade);
            c.drawRect(0,0,w,h*.23f,p);
            c.drawRect(0,h*.78f,w,h,p);
            p.setShader(null);
        }
        if(!demo && !registering && !covered && !layout.adjusting && f!=null)
            meter.draw(c,f,getResources().getDisplayMetrics().density,controls&&!comparing);
    }
}
