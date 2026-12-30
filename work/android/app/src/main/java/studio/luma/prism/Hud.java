package studio.luma.prism;

import android.content.Context;
import android.graphics.*;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.SparseArray;
import static studio.luma.prism.WidgetState.*;
import java.util.Calendar;
import java.util.Locale;
import java.util.Random;

/** Optical plane uses the same reference units for both markers and image cards. */
final class Hud {
    int look;
    PluginRenderer plugin;
    private int ICE,WHITE,SKY,GOLD;
    private VisualLook material;
    private static final int W=1220,H=740;
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint composite=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Bitmap base=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
    private final Canvas foundation=new Canvas(base);
    private Canvas c;
    private final SparseArray<Shader> glows=new SparseArray<>();
    private final Matrix perspective=new Matrix();
    private final float[] source={-24,-74,220,-74,220,74,-24,74};
    private final RectF screen=new RectF(-24,-74,220,74);
    private final Path line=new Path();
    private final Numerals digits=new Numerals();
    private final ScanLayer scan=new ScanLayer();
    private final Typeface condensed,mono;
    private final BatteryManager battery;
    private final Typeface ui=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private final TextPaint memoPaint=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private StaticLayout memoLayout;
    private String memoValue;
    private boolean lastFormat;
    private WidgetState widget;
    private long lastSecond=-1,lastPower=-10000;
    private String week="",date="",day="",zone="",ampm="",pct="";
    private int hours,mins,secs,percent;
    private final float[] specks=new float[190*3];
    private final float[][] dust=new float[8][380];
    private final int[] dustSize=new int[8];
    private final float[] angle=new float[1024];
    private final float[] ticks=new float[120*4],major=new float[12*4];
    private final float[] seconds=new float[60*4],five=new float[12*4];
    private final float[] bars=new float[51*4];
    private final Path[] waveCache=new Path[81];
    private String calendarLine="";
    private int shownHour=-1;
    private String hrs;
    private final String[] sweepText=new String[101],rates=new String[101];
    private String edgeCount;
    private int lastCount=-1;
    volatile Planet planet;
    Hud(Context context){
        Context ctx=context.getApplicationContext();
        memoPaint.setTextSize(54f);memoPaint.setTypeface(Typeface.DEFAULT);memoPaint.setColor(WHITE);
        battery=(BatteryManager)ctx.getSystemService(Context.BATTERY_SERVICE);
        condensed=Typeface.createFromAsset(ctx.getAssets(),"Rajdhani-Bold.ttf");
        mono=Typeface.createFromAsset(ctx.getAssets(),"ShareTechMono-Regular.ttf");
        ink.setStrokeJoin(Paint.Join.ROUND);
        Random rand=new Random(1757);
        for(int i=0;i<specks.length;i+=3){specks[i]=rand.nextFloat();specks[i+1]=rand.nextFloat()*130-65;specks[i+2]=rand.nextFloat();}
        for(int i=0;i<angle.length;i++)angle[i]=(float)Math.sin(i*Math.PI/512);
        for(int i=0;i<101;i++){rates[i]=i+"%";sweepText[i]="SWEEP  "+rates[i];}
        for(int i=0;i<bars.length;i+=4){
            bars[i]=19+i*.8625f;bars[i+1]=bars[i+3]=0;bars[i+2]=bars[i]+1.85f;
        }
        tickGeometry(120,10,34.65f,2.6f,1.7f,.93f,ticks,major);
        tickGeometry(60,5,31,5,2,2,seconds,five);
        foundation.scale(5,5);foundation.translate(24,74);
        changeLook(0);
        new Thread(()->{
            try{planet=new Planet(ctx.getAssets());}catch(Exception e){android.util.Log.e("Prism","Globe",e);}
        },"Prism.globe").start();
    }
    private void changeLook(int id){
        material=new VisualLook(id);ICE=material.bright;WHITE=material.white;SKY=material.secondary;GOLD=material.accent;
        memoPaint.setColor(WHITE);glows.clear();
        scan.look(material);base.eraseColor(0);
        c=foundation;makeGlass();c=null;
        base.prepareToDraw();
    }
    private static void tickGeometry(int count,int step,float radius,float big,float mid,float tiny,
                                     float[] marks,float[] large){
        for(int i=0;i<count;i++){
            double r=i*2*Math.PI/count;
            float x=(float)Math.sin(r),y=-(float)Math.cos(r);
            float inner=radius-(i%step==0?big:i%5==0?mid:tiny);
            int at=i*4;
            marks[at]=x*radius;marks[at+1]=y*radius;
            marks[at+2]=x*inner;marks[at+3]=y*inner;
            if(i%step==0)System.arraycopy(marks,at,large,at/step,4);
        }
    }
    private void paint(int col,float width){
        ink.setColor(col);ink.setStyle(width==0?Paint.Style.FILL:Paint.Style.STROKE);ink.setStrokeWidth(width);
    }
    private void rule(float x,float y,float end,float v,float w,int col){
        paint(col,w);c.drawLine(x,y,end,v,ink);
    }
    private void path(float w,int col,float... v){
        line.rewind();line.moveTo(v[0],v[1]);
        for(int i=2;i<v.length;i+=2)line.lineTo(v[i],v[i+1]);
        paint(col,w);c.drawPath(line,ink);
    }
    private void dot(float x,float y,float r,int col){paint(col,0);c.drawCircle(x,y,r,ink);}
    private void ring(float x,float y,float r,float width,int col){paint(col,width);c.drawCircle(x,y,r,ink);}
    private void glow(float x,float y,float r,int col){
        Shader g=glows.get(col);
        if(g==null){
            g=new RadialGradient(0,0,1,col,col&0xffffff,Shader.TileMode.CLAMP);glows.put(col,g);
        }
        paint(0xffffffff,0);ink.setShader(g);
        c.save();c.translate(x,y);c.scale(r,r);c.drawCircle(0,0,1,ink);
        c.restore();ink.setShader(null);
    }
    private void rect(float x,float y,float x1,float y1,float r,int col){
        paint(col,0);c.drawRoundRect(x,y,x1,y1,r,r,ink);
    }
    private void text(String s,float x,float y,float size,int col,boolean strong,Paint.Align a){
        ink.setTypeface(strong?condensed:mono);ink.setTextSize(size*5);ink.setTextAlign(a);
        paint(col,0);c.save();c.scale(.2f,.2f);c.drawText(s,5*x,5*y,ink);c.restore();
    }
    private void label(String s,float x,float y,float size,int col){text(s,x,y,size,col,false,Paint.Align.LEFT);}
    private void right(String s,float x,float y,float size,int col){text(s,x,y,size,col,false,Paint.Align.RIGHT);}
    private void bold(String s,float x,float y,float size,int col){text(s,x,y,size,col,true,Paint.Align.LEFT);}
    private void dashes(float a,float b,float y){
        paint(VisualLook.alpha(ICE,159),.39f);
        c.save();c.translate(a-19,y);
        c.drawLines(bars,0,Math.min(bars.length,(int)Math.ceil((b-a)/3.45f)*4),ink);
        c.restore();
    }
    private void beam(float x,float y,float ex,float ey,float thickness){
        float r=thickness;
        path(0,0x19bdeaff,x,y-r*.5f,ex,ey-r,ex,ey+r,x,y+r*.5f);
        rule(x,y,ex,ey,.82f,0x9fe3f6ff);
    }
    private void makeGlass(){
        // Reflective edge, dark glass and the light diffuser over the two markers.
        if(material.id!=0)material.plate(c);
        else{
        paint(0xffffffff,0);
        ink.setShader(new LinearGradient(-6,-60,68,68,new int[]{0xbc152434,0x91121c2b,0xae071426,0x7e101c30},
                new float[]{0,.46f,.68f,1},Shader.TileMode.CLAMP));
        c.drawRoundRect(-17.9f,-68.5f,202,68.5f,8,8,ink);
        ink.setShader(new LinearGradient(-17.8f,0,17,0,new int[]{0xff18222c,0xff283a4a,0xff304459,0xff172737},
                new float[]{0,.054f,.45f,1},Shader.TileMode.CLAMP));
        c.drawRoundRect(-17.8f,-68.7f,17.25f,68.7f,2.1f,2.1f,ink);ink.setShader(null);
        glow(3,0,55,0x2538b4f9);
        for(float y=-66;y<=66;y+=1.05f)rule(17,y,199,y,.16f,0x0cddf4ff);
        path(0,0x0cffffff,17,-67,183,-67,69,66,17,66);
        path(0,0x0cffffff,133,-67,143,-67,38,66,26,66);
        }
        for(int s:new int[]{-1,1}){
            c.save();c.scale(1,s);
            glow(-5,-54,16,VisualLook.alpha(material.ambient,70));
            beam(-16,-49,16,-65,4.2f);beam(-17,-49,13,-61,1.25f);
            rule(-15,-50,7,-66,.32f,0x9fe6f5ff);
            path(.4f,0x95c2eaff,-15,-46,-15,-61,-11,-66,4,-66);
            path(.55f,ICE,12,-52,12,-60,17,-65,34,-65);
            path(.35f,0xaed7ecff,34,-65,70,-65,72,-67,115,-67,117,-65,166,-65,168,-67,188,-67);
            path(1.02f,ICE,178,-66,191,-66,199,-58,199,-45);
            path(.53f,GOLD,189,-64,191,-64,196.5f,-58.5f,196.5f,-56);
            for(int j=0;j<17;j++)rule(126+j*2.6f,-67,126+j*2.6f,-65.4f,.28f,0x93dcf2ff);
            c.restore();
        }
        if(material.id==0)for(float w:new float[]{2.2f,.8f,.37f}){
            paint(w>2?0x295fc5fc:w>.6f?0x7c96d5ff:0xf0e0f7ff,w);
            c.drawRoundRect(-17.55f,-68.4f,202,68.4f,7.9f,7.9f,ink);
        }
        path(.47f,SKY,12,-53,12,-27,13,-25,13,25,12,27,12,53);
        path(.5f,0xa5e3f4ff,199,-45,199,-28,197,-26,197,26,199,28,199,45);
        for(int j=-18;j<=18;j++)rule(200,j*1.48f,200-(j%6==0?2.0f:1),j*1.48f,.49f,j%6==0?GOLD:0xadb0d6ef);
        for(int i=-60;i<=60;i+=3)rule(-14.6f,i,-14.6f+(i%12==0?2.1f:.8f),i,.31f,0x7ad6efff);
        path(.85f,ICE,-10,2,-4,-6,2,2,-10,2);
        path(.78f,GOLD,-7,5,4,5,1,.8f);
        for(float x=20;x<103;x+=1.43f)rule(x,62,x,60.8f,.36f,0xbec4deed);
        glow(29,-66,8,VisualLook.alpha(material.ambient,80));
        glow(183,65,8,VisualLook.alpha(material.ambient,66));
    }
    private void updateClock(long t){
        long wall=System.currentTimeMillis();
        if(lastSecond!=wall/1000||lastFormat!=widget.military){
            lastFormat=widget.military;
            lastSecond=wall/1000;Calendar cal=Calendar.getInstance();
            cal.setTimeInMillis(wall);
            int h=cal.get(Calendar.HOUR_OF_DAY);boolean military=widget.military;
            hours=military?h:(h+11)%12+1;mins=cal.get(Calendar.MINUTE);secs=cal.get(Calendar.SECOND);
            ampm=military?"24H":(h>=12?"PM":"AM");
            week=String.format(Locale.US,"%ta",cal).toUpperCase(Locale.US);
            date=String.format(Locale.US,"%tb %td",cal,cal).toUpperCase(Locale.US);
            calendarLine=week+"  "+date;
            day=String.format(Locale.US,"DAY %03d",cal.get(Calendar.DAY_OF_YEAR));
            int tz=cal.getTimeZone().getOffset(wall)/60000;
            zone=String.format(Locale.US,"UTC%c%02d:%02d",tz>=0?'+':'-',Math.abs(tz)/60,Math.abs(tz)%60);
        }
        if(t-lastPower>=5000){
            lastPower=t;percent=battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            if(percent<0||percent>100){pct="--";percent=0;}else pct=percent+"%";
        }
    }
    private void header(String title,String status,boolean lock){
        dashes(19,192,-51);rule(19,-51,36,-51,1.1f,GOLD);
        bold("PRISM",19,-54.7f,8.6f,WHITE);label("/",41.4f,-54.9f,6.3f,GOLD);
        label(title,48.5f,-54.9f,6.3f,ICE);
        right(status,166,-54.9f,5.85f,SKY);
        dot(171,-57,.95f,lock?GOLD:SKY);right(lock?"LOCK":"HOLD",191,-54.9f,6.3f,ICE);
    }
    private void time(int a,int b,int s,String caption,int color){
        digits.draw(c,a,22,-43.4f,1.025f,WHITE);digits.draw(c,b,81,-43.4f,1.025f,WHITE);
        rect(70.25f,-37.35f,74.95f,-32.65f,.7f,WHITE);rect(70.25f,-23.5f,74.95f,-18.8f,.7f,WHITE);
        digits.draw(c,s,132,-28.6f,.56f,color);
        bold(caption,130.5f,-34,12.1f,ICE);
    }
    private void battery(){
        ring(30,26.6f,7.45f,2.25f,0x619cc4dc);
        paint(GOLD,2.25f);c.drawArc(22.55f,19.15f,37.45f,34.05f,-90,percent*3.60f,false,ink);
        ring(30,26.6f,9.25f,.26f,0xade9f7ff);
        rule(30,16.9f,30,20.7f,.8f,0xff192a3b);
        label("POWER",43,22,6.45f,SKY);
        bold(pct,42,35.95f,percent<100?17.4f:14.4f,WHITE);
    }
    private void wave(long t,boolean active,String cap,String val){
        int key=active?(int)(t%2000/25):80;
        Path wave=waveCache[key];
        if(wave==null){
            wave=waveCache[key]=new Path();wave.moveTo(19,52.4f);
            if(!active)wave.lineTo(95,52.4f);
            else for(int j=1;j<=162;j++){
                float u=j/162f;
                float y=angle[(int)(512*u)]*(.9f*angle[(int)(4237*u+key*25.6f)&1023]
                        +2.4f*angle[(int)(9290*u-key*38.4f)&1023]+1.4f*angle[(int)(4074*u+key*12.8f)&1023]);
                wave.lineTo(19+u*76,52.4f+y);
            }
        }
        paint(VisualLook.alpha(material.ambient,101),1.8f);c.drawPath(wave,ink);paint(ICE,.66f);c.drawPath(wave,ink);
        glow(95,52.4f,3.8f,VisualLook.alpha(GOLD,173));dot(95,52.4f,1.07f,GOLD);
        label(cap,101,51,5.4f,SKY);bold(val,101,57.9f,7.3f,GOLD);
    }
    private void globe(long t){
        final float x=159.5f,y=26,r=29.7f;
        c.save();c.translate(x,y);
        glow(0,0,42,VisualLook.alpha(material.ambient,143));
        ring(0,0,r+2,.34f,VisualLook.alpha(ICE,185));
        paint(VisualLook.alpha(ICE,182),.36f);c.drawLines(ticks,ink);
        paint(ICE,.7f);c.drawLines(major,ink);
        paint(GOLD,1.25f);c.drawArc(-32,-32,32,32,18,13,false,ink);c.drawArc(-32,-32,32,32,142,9,false,ink);
        // Put the far half of the orbit and satellite behind the rotating globe.
        double orbit=(t%8000)*Math.PI/4000;
        orbit(orbit,false);
        if(planet!=null)planet.draw(c,0,0,r,t,material.sphere);
        ring(0,0,r,.53f,VisualLook.alpha(ICE,219));
        paint(0x76cdf6ff,.87f);c.drawArc(-r+1,-r+1,r-1,r-1,195,107,false,ink);
        orbit(orbit,true);
        c.restore();
    }
    private void orbit(double a,boolean front){
        c.save();c.rotate(-27);
        paint(front?0xecf5f9ff:0x9db1d5f6,front?.55f:.38f);
        c.drawArc(-37,-9.3f,37,9.3f,front?0:180,180,false,ink);
        if((Math.sin(a)>0)==front){
            float px=(float)Math.cos(a)*37,py=(float)Math.sin(a)*9.3f;
            glow(px,py,6.9f,VisualLook.alpha(GOLD,235));ring(px,py,2.6f,.46f,GOLD);dot(px,py,1.45f,WHITE);
        }
        c.restore();
    }
    private void clock(long t,boolean lock,boolean image){
        header("LOCAL TIME",zone,lock);time(hours,mins,secs,ampm,GOLD);
        bold(calendarLine,19,4.5f,15.3f,ICE);right(day,119,2,6.1f,SKY);
        dashes(19,119,11.1f);dashes(19,119,42.2f);rule(75,15.6f,75,37,.36f,0xb0bfdaeb);
        battery();
        button(FORMAT,widget.military?"转 12H":"转 24H",false,true,t);
        wave(t,lock,"LINK",lock?(image?"IMAGE":"2 / 2"):"HOLD");
        globe(t);
        if(active(FORMAT,t))ring(159.5f,26,35.3f,.83f,GOLD);
    }
    private void dial(long value){
        float a=value%60000*.006f;
        c.save();c.translate(159.5f,26);
        glow(0,0,38,VisualLook.alpha(material.ambient,136));dot(0,0,32,VisualLook.alpha(material.shade,160));
        ring(0,0,34,.42f,0xb3c5edff);ring(0,0,29,.26f,SKY);
        paint(SKY,.42f);c.drawLines(seconds,ink);paint(SKY,.89f);c.drawLines(five,ink);
        paint(GOLD,.42f);c.drawLines(seconds,0,4*(1+(int)(a/6)),ink);
        paint(GOLD,.89f);c.drawLines(five,0,4*(1+(int)(a/30)),ink);
        paint(GOLD,1.1f);c.drawArc(-33,-33,33,33,-90,a,false,ink);
        text("60",0,-18,6,ICE,false,Paint.Align.CENTER);text("15",20.8f,2.3f,6,ICE,false,Paint.Align.CENTER);
        text("30",0,22.5f,6,ICE,false,Paint.Align.CENTER);text("45",-20.8f,2.3f,6,ICE,false,Paint.Align.CENTER);
        text("SEC",0,12,5.6f,SKY,false,Paint.Align.CENTER);
        c.rotate(a);rule(0,4,0,-27,1.15f,GOLD);dot(0,0,2.1f,WHITE);dot(0,0,1,GOLD);
        c.restore();
    }
    private void stopwatch(long t,long value,boolean running,boolean lock){
        header("STOPWATCH","MIN / SEC",lock);
        int min=(int)(value/60000%60),sec=(int)(value/1000%60),cs=(int)(value/10%100);
        time(min,sec,cs,"1/100",running?GOLD:SKY);
        bold(running?"RUNNING":value>0?"PAUSED":"STANDBY",19,4.7f,15,running?GOLD:ICE);
        if(shownHour!=value/3600000){shownHour=(int)(value/3600000);hrs=shownHour+" HRS";}
        right(hrs,117,3.6f,8.8f,ICE);
        dashes(19,119,11);dashes(19,119,42);
        button(WATCH,running?"暂停":value>0?"继续":"开始",true,true,t);
        button(ZERO,"归零",false,true,t);
        wave(t,running,"UNIT","10 MS");dial(value);
    }
    private void scanner(Engine.Frame f,long t,boolean lock){
        long real=t;
        boolean frozen=widget.freezeTime!=0;
        if(frozen)t=widget.freezeTime;
        float progress=(t%3500)/3500f;
        float u=.5f-.5f*(float)Math.cos(6.2831853f*progress);
        if(!frozen || scan.last<0)scan.update(f,t);
        header("OPTICAL SCAN",frozen?"FROZEN":"LUMA",lock);
        scan.draw(c,t,u,frozen);
        for(int i=0;i<4;i++){
            c.save();c.translate(i%2==0?24:132,i<2?-45:50);c.scale(i%2==0?1:-1,i<2?1:-1);
            path(.93f,ICE,0,8,0,0,8,0);c.restore();
        }
        for(int i=-40;i<=45;i+=5)rule(20,i,i%20==0?23:21,i,.45f,SKY);
        float y=-44+93*u;
        c.save();c.translate(0,y);ink.setShader(scan.halo);
        rect(23,-7,133,4,0,0xffffffff);ink.setShader(null);c.restore();
        rule(23,y,133,y,1.04f,GOLD);rule(25,y-.22f,131,y-.22f,.32f,WHITE);
        glow(24,y,5.9f,GOLD);dot(24,y,1.1f,WHITE);
        rect(28,-41,54,-32,1.3f,GOLD);bold("SCAN",32.6f,-34.4f,8.65f,0xff142131);
        path(.55f,ICE,73,2,83,2);path(.55f,ICE,78,-3,78,7);ring(78,2,7,.34f,0x7ef5fafe);
        label("EDGE PIXELS",141,-38,7.2f,SKY);
        if(lastCount!=scan.count){lastCount=scan.count;edgeCount=Integer.toString(lastCount);}
        bold(edgeCount,140,-22,19.5f,GOLD);
        dashes(140,189,-16);dashes(140,189,26);
        label("132 x 116",25,58,5.4f,ICE);
        right(frozen?"FROZEN":sweepText[Math.round(100*u)],131,58,5.65f,ICE);
        button(FREEZE,frozen?"继续":"定格",true,true,real);
    }
    private boolean active(int id,long now){
        return widget.pointing&&widget.hover==id || widget.pressed==id&&now-widget.pressTime<230;
    }
    private void uiText(String s,float x,float y,float size,int col){
        ink.setTypeface(ui);ink.setTextAlign(Paint.Align.CENTER);ink.setTextSize(size*5);
        paint(col,0);c.save();c.scale(.2f,.2f);c.drawText(s,x*5,y*5-(ink.ascent()+ink.descent())*.5f,ink);c.restore();
    }
    private void glyph(int id,float x,float y,int col,String title){
        c.save();c.translate(x,y);
        switch(id){
            case WATCH: case RUN: case FREEZE:
                if("暂停".equals(title)||"定格".equals(title)){
                    rect(-3.4f,-4,-1,4,.35f,col);rect(1,-4,3.4f,4,.35f,col);
                }else path(0,col,-3,-4.3f,4,0,-3,4.3f);
                break;
            case ZERO:case RESET:
                paint(col,1.22f);c.drawArc(-3.7f,-3.7f,3.7f,3.7f,-147,284,false,ink);
                path(1.22f,col,-3.9f,-4.9f,-3.9f,-1.3f,-.3f,-1.3f);
                break;
            case SET:
                ring(0,0,4,.98f,col);path(1.15f,col,0,-2.5f,0,.2f,2.1f,1.5f);break;
            case EDIT:
                path(1.1f,col,0,-3.5f,-4.2f,-3.5f,-4.2f,4.2f,3.7f,4.2f,3.7f,.5f);
                path(0,col,-2,2,-1.4f,-.3f,3.7f,-5.1f,5,-3.7f,.1f,1.5f);break;
        }
        c.restore();
    }
    private void button(int id,String title,boolean primary,boolean enabled,long now){
        RectF r=BOX[id];
        float x=r.centerX(),y=r.centerY();
        boolean hover=enabled&&active(id,now);
        boolean flash=widget.pressed==id&&now-widget.pressTime<205;
        int fill=flash?0xfff7fafb:hover?WHITE:!enabled?VisualLook.alpha(material.shade,112):primary?GOLD:VisualLook.alpha(material.shade,189);
        int edge=hover?WHITE:!enabled?VisualLook.alpha(SKY,71):primary?WHITE:VisualLook.alpha(ICE,174);
        int col=flash||hover||enabled&&primary?material.shade:enabled?ICE:VisualLook.alpha(SKY,144);
        if(hover){
            paint(VisualLook.alpha(GOLD,105),2);c.drawRoundRect(r,3.65f,3.65f,ink);
        }
        paint(fill,0);c.drawRoundRect(r,3.65f,3.65f,ink);
        paint(edge,hover?.99f:.49f);c.drawRoundRect(r,3.65f,3.65f,ink);
        if(id==PLUS||id==MINUS){
            float sx=x-5f;
            rule(sx-4,y,sx+4,y,1.65f,col);
            if(id==PLUS)rule(sx,y-4,sx,y+4,1.65f,col);
            text("1",x+4.4f,y+4.65f,15,col,true,Paint.Align.CENTER);
            return;
        }
        boolean icon=id==WATCH||id==RUN||id==FREEZE||id==ZERO||id==RESET||id==SET||id==EDIT;
        int size=id==FORMAT?8:id>=THREE&&id<=TWENTY_FIVE?8:9;
        if(icon)glyph(id,x-12.2f,y,col,title);
        uiText(title,x+(icon?6.5f:0),y,size,col);
    }
    private void countdown(long t,boolean lock){
        Timer timer=widget.timer;
        long value=timer.left(t);
        boolean running=timer.deadline!=0;
        boolean done=value==0;
        int minute=(int)(value/60000),second=(int)(value/1000%60),frac=(int)(value/10%100);
        header("COUNTDOWN",done?"COMPLETE":running?"RUNNING":value==timer.duration?"READY":"PAUSED",lock);
        time(minute,second,frac,"1/100",running||done?GOLD:SKY);
        float part=value/(float)timer.duration;
        ring(176,-28,13,1.8f,0x507fa4c4);
        paint(GOLD,2);c.drawArc(163,-41,189,-15,-90,360*part,false,ink);
        if(done){
            float pulse=.5f+.5f*(float)Math.sin(t*.0075);
            glow(176,-28,13+4*pulse,0x7affb72e);
            path(1.8f,GOLD,170,-28,174,-24,182,-32);
        }else text(rates[Math.round(part*100)],176,-25,9.1f,ICE,true,Paint.Align.CENTER);
        if(done){
            rule(19,-1,80,-1,.75f,GOLD);rule(130,-1,191,-1,.75f,GOLD);
            uiText("时间到",105,-1,9.6f,GOLD);
        }else{
            rect(19,-2,191,0,1,0x555a81a0);
            rect(19,-2,19+172*part,0,1,GOLD);
            glow(19+172*part,-1,3.3f,VisualLook.alpha(GOLD,158));
        }
        button(THREE,"3 分钟",timer.duration==180000,true,t);
        button(FIVE,"5 分钟",timer.duration==300000,true,t);
        button(TWENTY_FIVE,"25 分钟",timer.duration==1500000,true,t);
        button(RUN,done?"重来":running?"暂停":value==timer.duration?"开始":"继续",true,true,t);
        button(RESET,"重置",false,true,t);button(SET,"设时",false,true,t);
    }
    private void counter(long t,boolean lock){
        int n=widget.count;
        header("COUNTER",n==9999?"MAX":"AUTO SAVE",lock);
        final float s=1.39f;
        digits.draw(c,n/100,43.5f,-38,s,n>=100?WHITE:SKY);
        digits.draw(c,n%100,43.5f+48.8f*s,-38,s,WHITE);
        // Decimal scale for the last digit.
        for(int j=0;j<10;j++){
            float x=25+j*16.25f;
            rect(x,13,x+13,15.6f,1,j==n%10?GOLD:0x75a8cfe7);
        }
        button(MINUS,"",false,n>0,t);
        button(CLEAR,widget.undo(t)?"撤销":"归零",false,n>0||widget.undo(t),t);
        button(PLUS,"",true,n<9999,t);
    }
    private void memo(long t,boolean lock){
        String msg=widget.note;
        if(!msg.equals(memoValue)){
            memoValue=msg;
            memoLayout=StaticLayout.Builder.obtain(msg,0,msg.length(),memoPaint,805)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false).setLineSpacing(5,1).setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).build();
        }
        int rows=5;
        widget.notePages=(memoLayout.getLineCount()+rows-1)/rows;
        widget.notePage=Math.min(widget.notePage,widget.notePages-1);
        header("CARD NOTE",msg.isEmpty()?"NEW":(widget.notePage+1)+" / "+widget.notePages,lock);
        if(msg.isEmpty()){
            ring(106,-26,11,.52f,0xad8cbbdd);
            c.save();c.translate(106,-26);c.scale(1.45f,1.45f);glyph(EDIT,0,0,GOLD,"");c.restore();
            uiText("在这张卡片上留一句话",105,-1,10.6f,WHITE);
            uiText("点下方编辑，内容会保存在本机",105,15,7.6f,SKY);
        }else{
            int start=widget.notePage*rows;
            int end=Math.min(start+rows,memoLayout.getLineCount());
            float top=memoLayout.getLineTop(start);
            float scale=Math.min(.2f,68/(memoLayout.getLineBottom(end-1)-top));
            c.save();c.clipRect(23,-45,190,24);
            c.translate(24,-45);c.scale(scale,scale);
            c.clipRect(0,0,805,memoLayout.getLineBottom(end-1)-top);
            c.translate(0,-top);memoLayout.draw(c);c.restore();
        }
        dashes(19,191,27);
        if(widget.notePages>1){
            button(PREV,"上页",false,widget.notePage>0,t);
            button(NEXT,"下页",false,widget.notePage+1<widget.notePages,t);
        }else{
            dot(24,44.6f,1.45f,GOLD);
            label("LOCAL",30,47,6.3f,SKY);
            right(msg.length()+" / 240",112,47,6.6f,ICE);
        }
        button(EDIT,"编辑",true,true,t);
    }
    private void cursor(long t){
        float x=widget.cursorX,y=widget.cursorY;
        if(!widget.pointing||x<-18||y<-68||x>202||y>68||!Float.isFinite(x)||!Float.isFinite(y))return;
        boolean over=widget.hover>=0;
        boolean confirmed=over&&(widget.progress>=.999f||
                widget.pressed==widget.hover&&t-widget.pressTime<280);
        if(confirmed){
            ring(x,y,7.3f,1.3f,WHITE);dot(x,y,6.7f,0xff20354a);
            path(1.6f,GOLD,x-3.4f,y,x-1,y+2.8f,x+4,y-3);
        }else{
            ring(x,y,6.4f,2.18f,0xe0030e1a);
            ring(x,y,6.4f,.81f,over?WHITE:SKY);
            dot(x,y,2.15f,0xe004121d);dot(x,y,1.12f,over?GOLD:WHITE);
            if(over){
                paint(GOLD,1.58f);
                c.drawArc(x-6.4f,y-6.4f,x+6.4f,y+6.4f,-90,360*Math.max(0,Math.min(1,widget.progress)),false,ink);
            }
        }
    }
    private void particles(long t){
        float phase=t%6000/6000f;
        for(int i=0;i<dustSize.length;i++)dustSize[i]=0;
        for(int i=0;i<specks.length;i+=3){
            float u=specks[i]+phase;if(u>1)u-=1;
            float v=specks[i+1];
            int k=(int)((.34f+.65f*specks[i+2])*8*angle[(int)(u*512)]);
            if(k<1)continue;
            int n=dustSize[k];
            dust[k][n]=-15+26*u;dust[k][n+1]=v+angle[(int)(1024*u+163*v)&1023]*2;
            dustSize[k]+=2;
        }
        for(int i=1;i<dustSize.length;i++)if(dustSize[i]>0){
            paint(VisualLook.alpha(ICE,i*16),.26f+i*.073f);
            c.drawPoints(dust[i],0,dustSize[i],ink);
        }
    }
    void render(Canvas dst,Engine.Frame f,long timer,boolean running,int mode,long reveal,WidgetState widgets,int revealMs){
        widget=widgets;
        long t=SystemClock.elapsedRealtime();
        if(mode==0)updateClock(t);
        if(!perspective.setPolyToPoly(source,0,f.v,0,4))return;
        if(material.id!=look)changeLook(look);
        // Project draw commands directly onto the host canvas. Only the glass and
        // small source textures need uploads. A temporary layer is needed only on fade.
        c=dst;
        int root=c.save();
        c.concat(perspective);
        if(f.v[8]<.998f)c.saveLayerAlpha(screen,Math.max(0,Math.round(f.v[8]*255)));
        int panel=c.save();
        float u=Math.min(1,Math.max(0,(t-reveal)/(float)revealMs));
        float x=16+187*(1-(1-u)*(1-u));
        if(u<1)c.clipRect(-22,-72,x,72);
        c.drawBitmap(base,null,screen,composite);
        material.shimmer(c,t);
        particles(t);
        boolean lock=f.lock()==2;
        if(mode==0)clock(t,lock,f.face()!=0);
        else if(mode==1)stopwatch(t,timer,running,lock);
        else if(mode==2)scanner(f,t,lock);
        else if(mode==3)countdown(t,lock);
        else if(mode==4)counter(t,lock);
        else if(mode==5)memo(t,lock);
        else if(mode==6&&plugin!=null){
            int saved=c.save();c.clipRect(17,-64,195,61);
            plugin.draw(c,t);c.restoreToCount(saved);
        }
        if(lock)cursor(t);
        c.restoreToCount(panel);
        if(u<1){
            c.save();c.translate(x,0);ink.setShader(material.sweep);
            rect(-26,-66,0,66,0,0xffffffff);ink.setShader(null);c.restore();
            rule(x,-66,x,66,1.1f,ICE);
            for(int j=0;j<22;j++){
                float y=-64+5.91f*j;
                rule(x-22*specks[j],y,x+9*specks[j],y,.34f,0xb4bcf1ff);
            }
        }
        c.restoreToCount(root);c=null;
    }
}
