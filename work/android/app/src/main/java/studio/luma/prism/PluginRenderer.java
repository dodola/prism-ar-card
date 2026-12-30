package studio.luma.prism;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/** Interactive AR panel. JSON controls use the same coordinate system as the six built-ins. */
final class PluginRenderer {
    private static final int WHITE=0xfffafbfa, ICE=0xffb9dcef, DIM=0xffa1bed3, INK=0xff0b1a28;
    private static final float LEFT=19,RIGHT=191,CENTER=105;
    private final Context context;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final Typeface digits,mono,ui=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private final RectF[] buttons=new RectF[4];
    private final String[] formatted=new String[3];
    private final int[] lastValues=new int[3];
    private final Calendar local=Calendar.getInstance(),utc=Calendar.getInstance(TimeZone.getTimeZone("UTC"));
    private int generation=-1;
    private String id="",face="",version="";
    private PluginPack pack;
    private PluginPack.Machine machine;
    private SharedPreferences prefs;
    private String[] keys;
    private int[] saved;
    private int pressed=-1;
    private long pressedAt,second=-1;
    int hover=-1;

    PluginRenderer(Context ctx){
        context=ctx.getApplicationContext();
        digits=Typeface.createFromAsset(ctx.getAssets(),"Rajdhani-Bold.ttf");
        mono=Typeface.createFromAsset(ctx.getAssets(),"ShareTechMono-Regular.ttf");
        for(int i=0;i<buttons.length;i++)buttons[i]=new RectF();
    }
    void bind(String pluginId,String faceId){
        String next=pluginId==null?"":pluginId;
        String key=faceId==null?"preview":faceId;
        int rev=PluginStore.generation;
        if(generation==rev&&id.equals(next)&&face.equals(key))return;
        PluginPack incoming=PluginStore.get(context,next);
        generation=rev;
        if(pack==incoming&&id.equals(next)&&face.equals(key))return;
        id=next;face=key;pack=incoming;machine=null;hover=pressed=-1;
        if(pack==null)return;
        machine=new PluginPack.Machine(pack);
        prefs=context.getSharedPreferences("prism.plugin."+id,Context.MODE_PRIVATE);
        keys=new String[pack.vars.length];saved=new int[keys.length];
        for(int i=0;i<keys.length;i++){
            PluginPack.Var v=pack.vars[i];
            keys[i]=face+"/"+v.name;
            saved[i]=prefs.getInt(keys[i],v.initial);
            machine.values[i]=v.clamp(saved[i]);
        }
        save();
        version="V"+pack.version;
        for(int i=0;i<3;i++)lastValues[i]=Integer.MIN_VALUE;
        int n=pack.buttons.length;
        float gap=3.6f,width=(RIGHT-LEFT-gap*(n-1))/n;
        for(int i=0;i<n;i++){
            float x=LEFT+i*(width+gap);
            buttons[i].set(x,29,x+width,58.5f);
        }
    }
    private void refresh(){
        if(generation!=PluginStore.generation)bind(id,face);
    }
    private void save(){
        SharedPreferences.Editor editor=null;
        for(int i=0;i<saved.length;i++){
            int value=machine.values[i];
            if(saved[i]==value)continue;
            if(editor==null)editor=prefs.edit();
            editor.putInt(keys[i],value);saved[i]=value;
        }
        if(editor!=null)editor.apply();
    }
    int hit(float x,float y){
        refresh();
        if(pack!=null)for(int i=0;i<pack.buttons.length;i++)if(buttons[i].contains(x,y))return i;
        return -1;
    }
    void activate(int button){
        refresh();
        if(pack==null||button<0||button>=pack.buttons.length)return;
        pressed=button;pressedAt=SystemClock.elapsedRealtime();
        machine.press(button,pressedAt);save();
    }
    private void box(Canvas c,float x,float y,float r,float b,float radius,int color){
        p.setColor(color);p.setStyle(Paint.Style.FILL);c.drawRoundRect(x,y,r,b,radius,radius,p);
    }
    private void line(Canvas c,float x1,float y1,float x2,float y2,float w,int color){
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(w);p.setColor(color);
        c.drawLine(x1,y1,x2,y2,p);
    }
    private void dot(Canvas c,float x,float y,float radius,int color){
        p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawCircle(x,y,radius,p);
    }
    // Measure at a consistent optical resolution for small Chinese text.
    private void text(Canvas c,String s,float x,float y,float maxW,float size,int color,Typeface font,Paint.Align align){
        p.setStyle(Paint.Style.FILL);p.setTypeface(font);p.setColor(color);p.setTextAlign(align);
        p.setTextSize(80f);
        float scale=Math.min(size/80f,maxW/Math.max(1,p.measureText(s)));
        c.save();c.translate(x,y);c.scale(scale,scale);
        c.drawText(s,0,-(p.ascent()+p.descent())*.5f,p);c.restore();
    }
    private void center(Canvas c,String s,float x,float y,float maxW,float size,int color,Typeface font){
        text(c,s,x,y,maxW,size,color,font,Paint.Align.CENTER);
    }
    private static String formatNumber(PluginPack.Field f,int v){
        if(f.choices!=null)return f.choices[v];
        if(f.var<0)return String.format(Locale.US,"%02d:%02d",v/60,v%60);
        if(f.time){
            if(v>=3600)return String.format(Locale.US,"%d:%02d:%02d",v/3600,v/60%60,v%60);
            return String.format(Locale.US,"%02d:%02d",v/60,v%60);
        }
        String s=Integer.toString(Math.abs(v));
        if(s.length()<f.digits)s="000000".substring(0,f.digits-s.length())+s;
        return v<0?"−"+s:s;
    }
    private int valueOf(PluginPack.Field f){
        if(f.var>=0)return machine.values[f.var];
        long wall=System.currentTimeMillis();
        if(wall/1000!=second){
            second=wall/1000;local.setTimeInMillis(wall);utc.setTimeInMillis(wall);
        }
        Calendar current=f.var==PluginPack.LOCAL?local:utc;
        return current.get(Calendar.HOUR_OF_DAY)*60+current.get(Calendar.MINUTE);
    }
    private void field(Canvas c,int index){
        PluginPack.Field f=pack.fields[index];
        int v=valueOf(f),n=pack.fields.length;
        if(lastValues[index]!=v){
            formatted[index]=formatNumber(f,v);
            lastValues[index]=v;
        }
        float width=(RIGHT-LEFT)/n,x=LEFT+(index+.5f)*width;
        if(index>0){
            float divider=LEFT+index*width;
            line(c,divider,-44,divider,-21,.43f,0x69b4d6ef);
            line(c,divider,2,divider,20,.43f,0x69b4d6ef);
            if(n==2&&!f.time&&f.goal==pack.fields[0].goal){
                dot(c,divider,-14,1.75f,ICE);dot(c,divider,-5,1.75f,ICE);
            }else dot(c,divider,-9.5f,1f,ICE);
        }
        center(c,f.title,x,-38.8f,width-7,8.9f,f.color,ui);
        boolean choice=f.choices!=null;
        center(c,formatted[index],x,-10,width-(n==1?6:13),choice?21:n==3?30:52,WHITE,choice?ui:digits);
        if(!f.unit.isEmpty())center(c,f.unit,x,11.7f,width-8,7.5f,ICE,ui);
        if(f.var>=0&&machine.starts[f.var]>=0)dot(c,x+width*.37f,-38.7f,1.45f,f.color);
        if(choice&&f.choices.length<=18){
            int size=f.choices.length;
            float span=Math.min(7,(width-10)/size);
            for(int j=0;j<size;j++){
                float a=x+(j-(size-1)*.5f)*span;
                if(v==j)box(c,a-span*.42f,17.7f,a+span*.42f,19.9f,1,f.color);
                else dot(c,a,18.8f,.92f,0x85b4cce3);
            }
        }else if(f.goal!=0){
            float l=x-width*.5f+4,r=x+width*.5f-4;
            int min=pack.vars[f.var].min;
            float fraction=Math.min(1,(float)(v-min)/(f.goal-min));
            box(c,l,18,r,20.5f,1.2f,0x66738fac);
            if(fraction>0)box(c,l,18,l+(r-l)*fraction,20.5f,1.2f,f.color);
        }else{
            line(c,x-width*.23f,19,x+width*.23f,19,.33f,0x65c0deff);
            line(c,x-3,19,x+3,19,1.2f,f.color);
        }
    }
    void draw(Canvas c,long now){
        refresh();
        if(pack==null){
            center(c,"插件未安装",CENTER,-9,164,15,WHITE,ui);
            center(c,"请在插件管理中重新导入",CENTER,13,164,8.5f,ICE,ui);return;
        }
        if(machine.tick(now))save();
        c.save();
        c.clipRect(18,-63,192.5f,60);
        text(c,pack.name,LEFT,-56.6f,94,8.5f,WHITE,ui,Paint.Align.LEFT);
        text(c,pack.tag,158,-56.5f,42,6.2f,ICE,mono,Paint.Align.RIGHT);
        dot(c,163,-56.6f,1.05f,pack.accent);
        text(c,version,RIGHT,-56.5f,24,6.4f,pack.accent,mono,Paint.Align.RIGHT);
        for(int x=19;x<190;x+=4)line(c,x,-50,x+2,-50,.4f,0x8a96bfd8);
        line(c,19,-50,43,-50,1.05f,pack.accent);
        for(int i=0;i<pack.fields.length;i++)field(c,i);
        for(int i=0;i<pack.buttons.length;i++){
            PluginPack.Button b=pack.buttons[i];
            RectF r=buttons[i];
            boolean lit=hover==i || (pressed==i&&now-pressedAt<240);
            int color=b.color!=0?b.color:pack.accent;
            if(lit){
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.45f);p.setColor(WHITE);
                c.drawRoundRect(r,3.1f,3.1f,p);
            }
            p.setStyle(Paint.Style.FILL);p.setColor(b.color==0&&!lit?0xc8162a3c:color);
            c.drawRoundRect(r,3,3,p);
            p.setStyle(Paint.Style.STROKE);p.setColor(lit?WHITE:0x8bbddaf4);p.setStrokeWidth(.45f);
            c.drawRoundRect(r,3,3,p);
            center(c,b.title,r.centerX(),r.centerY(),r.width()-6,10.4f,b.color==0&&!lit?WHITE:INK,ui);
        }
        c.restore();
    }
}
