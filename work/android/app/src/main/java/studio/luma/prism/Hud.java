package studio.luma.prism;

import android.content.Context;
import android.graphics.*;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.text.format.DateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.Random;

/** Optical plane uses the tracker's reference units. Scale is determined by the tag pair. */
final class Hud {
    private static final int ICE=0xffe3f5ff, WHITE=0xfffffdf5, SKY=0xffabceea, GOLD=0xffffc45d;
    private static final int W=1220,H=740;
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint composite=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Bitmap base=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
    private final Bitmap current=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
    private final Canvas c=new Canvas(current);
    private final Matrix perspective=new Matrix();
    private final float[] source={0,0,W,0,W,H,0,H};
    private final RectF screen=new RectF(-24,-74,220,74);
    private final Path line=new Path();
    private final Numerals digits=new Numerals();
    private final ScanLayer scan=new ScanLayer();
    private final Typeface condensed,mono;
    private final BatteryManager battery;
    private final Context ctx;
    private long lastSecond=-1,lastPower=-10000;
    private String week="",date="",day="",zone="",ampm="",pct="";
    private int hours,mins,secs,percent;
    private final float[] specks=new float[190*3];
    volatile Planet planet;
    Hud(Context context){
        ctx=context.getApplicationContext();
        battery=(BatteryManager)ctx.getSystemService(Context.BATTERY_SERVICE);
        condensed=Typeface.createFromAsset(ctx.getAssets(),"Rajdhani-Bold.ttf");
        mono=Typeface.createFromAsset(ctx.getAssets(),"ShareTechMono-Regular.ttf");
        ink.setStrokeJoin(Paint.Join.ROUND);
        Random rand=new Random(1757);
        for(int i=0;i<specks.length;i+=3){specks[i]=rand.nextFloat();specks[i+1]=rand.nextFloat()*130-65;specks[i+2]=rand.nextFloat();}
        c.scale(5,5);c.translate(24,74);
        makeGlass();
        Canvas foundation=new Canvas(base);foundation.drawBitmap(current,0,0,null);
        new Thread(()->{
            try{planet=new Planet(ctx.getAssets());}catch(Exception e){android.util.Log.e("Prism","Globe",e);}
        },"Prism.globe").start();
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
        paint(0xffffffff,0);ink.setShader(new RadialGradient(x,y,r,col,col&0xffffff,Shader.TileMode.CLAMP));
        c.drawCircle(x,y,r,ink);ink.setShader(null);
    }
    private void rect(float x,float y,float x1,float y1,float r,int col){
        paint(col,0);c.drawRoundRect(x,y,x1,y1,r,r,ink);
    }
    private void text(String s,float x,float y,float size,int col,boolean strong,Paint.Align a){
        ink.setTypeface(strong?condensed:mono);ink.setTextSize(size);ink.setTextAlign(a);
        paint(col,0);c.drawText(s,x,y,ink);
    }
    private void label(String s,float x,float y,float size,int col){text(s,x,y,size,col,false,Paint.Align.LEFT);}
    private void right(String s,float x,float y,float size,int col){text(s,x,y,size,col,false,Paint.Align.RIGHT);}
    private void bold(String s,float x,float y,float size,int col){text(s,x,y,size,col,true,Paint.Align.LEFT);}
    private void dashes(float a,float b,float y){
        for(float x=a;x<b;x+=3.45f)rule(x,y,Math.min(x+1.85f,b),y,.39f,0x9fc0e3fa);
    }
    private void beam(float x,float y,float ex,float ey,float thickness){
        float r=thickness;
        path(0,0x19bdeaff,x,y-r*.5f,ex,ey-r,ex,ey+r,x,y+r*.5f);
        rule(x,y,ex,ey,.82f,0x9fe3f6ff);
    }
    private void makeGlass(){
        // Reflective edge, dark glass and the light diffuser over the two markers.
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
        for(int s:new int[]{-1,1}){
            c.save();c.scale(1,s);
            glow(-5,-54,16,0x4653cafa);
            beam(-16,-49,16,-65,4.2f);beam(-17,-49,13,-61,1.25f);
            rule(-15,-50,7,-66,.32f,0x9fe6f5ff);
            path(.4f,0x95c2eaff,-15,-46,-15,-61,-11,-66,4,-66);
            path(.55f,0xf1ecfbff,12,-52,12,-60,17,-65,34,-65);
            path(.35f,0xaed7ecff,34,-65,70,-65,72,-67,115,-67,117,-65,166,-65,168,-67,188,-67);
            path(1.02f,0xffe5faff,178,-66,191,-66,199,-58,199,-45);
            path(.53f,GOLD,189,-64,191,-64,196.5f,-58.5f,196.5f,-56);
            for(int j=0;j<17;j++)rule(126+j*2.6f,-67,126+j*2.6f,-65.4f,.28f,0x93dcf2ff);
            c.restore();
        }
        for(float w:new float[]{2.2f,.8f,.37f}){
            paint(w>2?0x295fc5fc:w>.6f?0x7c96d5ff:0xf0e0f7ff,w);
            c.drawRoundRect(-17.55f,-68.4f,202,68.4f,7.9f,7.9f,ink);
        }
        path(.47f,0xffbbd8ed,12,-53,12,-27,13,-25,13,25,12,27,12,53);
        path(.5f,0xa5e3f4ff,199,-45,199,-28,197,-26,197,26,199,28,199,45);
        for(int j=-18;j<=18;j++)rule(200,j*1.48f,200-(j%6==0?2.0f:1),j*1.48f,.49f,j%6==0?GOLD:0xadb0d6ef);
        for(int i=-60;i<=60;i+=3)rule(-14.6f,i,-14.6f+(i%12==0?2.1f:.8f),i,.31f,0x7ad6efff);
        path(.85f,ICE,-10,2,-4,-6,2,2,-10,2);
        path(.78f,GOLD,-7,5,4,5,1,.8f);
        dashes(19,192,-51);
        rule(19,-51,36,-51,1.1f,GOLD);
        for(float x=20;x<103;x+=1.43f)rule(x,62,x,60.8f,.36f,0xbec4deed);
        glow(29,-66,8,0x5082d8ff);glow(183,65,8,0x4275dfff);
    }
    private void updateClock(long t){
        long wall=System.currentTimeMillis();
        if(lastSecond!=wall/1000){
            lastSecond=wall/1000;Calendar cal=Calendar.getInstance();
            cal.setTimeInMillis(wall);
            int h=cal.get(Calendar.HOUR_OF_DAY);boolean military=DateFormat.is24HourFormat(ctx);
            hours=military?h:(h+11)%12+1;mins=cal.get(Calendar.MINUTE);secs=cal.get(Calendar.SECOND);
            ampm=military?"24H":(h>=12?"PM":"AM");
            week=String.format(Locale.US,"%ta",cal).toUpperCase(Locale.US);
            date=String.format(Locale.US,"%tb %td",cal,cal).toUpperCase(Locale.US);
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
        float offset=t%2000/2000f*6.283185f;
        line.rewind();line.moveTo(19,52.4f);
        for(int j=0;j<=162;j++){
            float u=j/162f;
            double y=active?Math.sin(Math.PI*u)*(.9*Math.sin(26*u+offset*2)+2.4*Math.sin(57*u-offset*3)+1.4*Math.sin(25*u+offset)):0;
            line.lineTo(19+u*76,52.4f+(float)y);
        }
        paint(0x6590d5ff,1.8f);c.drawPath(line,ink);paint(ICE,.66f);c.drawPath(line,ink);
        glow(95,52.4f,3.8f,0xadffad34);dot(95,52.4f,1.07f,GOLD);
        label(cap,101,51,5.4f,SKY);bold(val,101,57.9f,7.3f,GOLD);
    }
    private void globe(long t){
        final float x=159.5f,y=26,r=29.7f;
        c.save();c.translate(x,y);
        glow(0,0,42,0xa441a8f1);
        ring(0,0,r+2,.34f,0xbadbf1ff);
        for(int i=0;i<120;i++){
            float d=i%10==0?2.6f:(i%5==0?1.7f:.93f);
            rule(0,-34.65f,0,-34.65f+d,i%10==0?.7f:.36f,i%10==0?ICE:0xb6d5efff);
            c.rotate(3);
        }
        paint(GOLD,1.25f);c.drawArc(-32,-32,32,32,18,13,false,ink);c.drawArc(-32,-32,32,32,142,9,false,ink);
        // Put the far half of the orbit and satellite behind the rotating globe.
        double orbit=(t%8000)*Math.PI/4000;
        orbit(orbit,false);
        if(planet!=null)planet.draw(c,0,0,r,t);
        ring(0,0,r,.53f,0xdbeeffff);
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
            glow(px,py,6.9f,0xebffab20);ring(px,py,2.6f,.46f,GOLD);dot(px,py,1.45f,WHITE);
        }
        c.restore();
    }
    private void clock(long t,boolean lock){
        header("LOCAL TIME",zone,lock);time(hours,mins,secs,ampm,GOLD);
        bold(week+"  "+date,19,4.5f,15.3f,ICE);right(day,119,2,6.1f,SKY);
        dashes(19,119,11.1f);dashes(19,119,42.2f);rule(75,15.6f,75,37,.36f,0xb0bfdaeb);
        battery();
        bold("AR CARD",80,24,11.35f,ICE);bold(lock?"READY":"HOLD",80,35.3f,9.2f,GOLD);
        for(int j=0;j<4;j++)rect(107+j*3.5f,29,109.2f+j*3.5f,35.1f,.26f,lock?GOLD:0x60ffb34f);
        wave(t,lock,"LINK",lock?"2 / 2":"HOLD");
        globe(t);
    }
    private void dial(long value){
        float a=value%60000*.006f;
        c.save();c.translate(159.5f,26);
        glow(0,0,38,0x953c94b7);dot(0,0,32,0x7b06111f);
        ring(0,0,34,.42f,0xb3c5edff);ring(0,0,29,.26f,SKY);
        for(int i=0;i<60;i++){
            rule(0,-31,0,i%5==0?-26:-29,i%5==0?.89f:.42f,i*6<=a?GOLD:SKY);
            c.rotate(6);
        }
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
        right((value/3600000)+" HRS",117,3.6f,8.8f,ICE);
        dashes(19,119,11);dashes(19,119,42);rule(75,15.6f,75,37,.36f,0xb0bfdaeb);
        battery();label("TOTAL",81,22.1f,6.4f,SKY);bold((value/1000)+" s",80,35.7f,13.8f,ICE);
        wave(t,running,"UNIT","10 MS");dial(value);
    }
    private void scanner(Engine.Frame f,long t,boolean lock){
        float progress=(t%3500)/3500f;
        float u=.5f-.5f*(float)Math.cos(6.2831853f*progress);
        scan.update(f,t);header("OPTICAL SCAN","LUMA",lock);
        scan.draw(c,t,u);
        for(int i=0;i<4;i++){
            c.save();c.translate(i%2==0?24:132,i<2?-45:50);c.scale(i%2==0?1:-1,i<2?1:-1);
            path(.93f,ICE,0,8,0,0,8,0);c.restore();
        }
        for(int i=-40;i<=45;i+=5)rule(20,i,i%20==0?23:21,i,.45f,SKY);
        float y=-44+93*u;
        ink.setShader(new LinearGradient(0,y-7,0,y+4,new int[]{0x00ffba29,0x52ffbb38,0x00ffba29},new float[]{0,.63f,1},Shader.TileMode.CLAMP));
        rect(23,y-7,133,y+4,0,0xffffffff);ink.setShader(null);
        rule(23,y,133,y,1.04f,GOLD);rule(25,y-.22f,131,y-.22f,.32f,WHITE);
        glow(24,y,5.9f,0xffffac21);dot(24,y,1.1f,WHITE);
        rect(28,-41,54,-32,1.3f,GOLD);bold("SCAN",32.6f,-34.4f,8.65f,0xff142131);
        path(.55f,ICE,73,2,83,2);path(.55f,ICE,78,-3,78,7);ring(78,2,7,.34f,0x7ef5fafe);
        label("SWEEP",141,-38,7.2f,SKY);bold(Math.round(u*100)+"%",140,-22,21,WHITE);
        dashes(140,189,-16);dashes(140,189,26);label("EDGE PIXELS",141,36,6.35f,SKY);
        bold(Integer.toString(scan.count),140,49,15.8f,GOLD);
        label("LUMINANCE  /  132 x 116",25,58,5.4f,ICE);
        right("REALTIME",189,58,5.5f,SKY);
    }
    private void particles(long t){
        for(int i=0;i<specks.length;i+=3){
            float u=(specks[i]+t%6000/6000f)%1f;float v=specks[i+1];
            int brightness=(int)((.32f+.65f*specks[i+2])*126*Math.sin(u*Math.PI));
            dot(-15+26*u,v+(float)Math.sin(6.28*u+v)*2,.13f+specks[i+2]*.28f,(brightness<<24)|0xb2e7ff);
        }
    }
    void render(Canvas dst,Engine.Frame f,long timer,boolean running,int mode,long reveal){
        long t=SystemClock.elapsedRealtime();updateClock(t);
        if(!perspective.setPolyToPoly(source,0,f.v,0,4))return;
        current.eraseColor(0);
        c.save();
        float u=Math.min(1,Math.max(0,(t-reveal)/540f));
        float x=16+187*(1-(1-u)*(1-u));
        if(u<1)c.clipRect(-22,-72,x,72);
        c.drawBitmap(base,null,screen,null);
        particles(t);
        boolean lock=f.lock()==2;
        if(mode==0)clock(t,lock);
        else if(mode==1)stopwatch(t,timer,running,lock);
        else scanner(f,t,lock);
        c.restore();
        if(u<1){
            ink.setShader(new LinearGradient(x-26,0,x,0,0x006addff,0x99c7ebff,Shader.TileMode.CLAMP));
            rect(x-26,-66,x,66,0,0xffffffff);ink.setShader(null);
            rule(x,-66,x,66,1.1f,ICE);
            for(int j=0;j<22;j++){
                float y=-64+5.91f*j;
                rule(x-22*specks[j],y,x+9*specks[j],y,.34f,0xb4bcf1ff);
            }
        }
        composite.setAlpha(Math.min(255,Math.round(f.v[8]*255)));
        dst.drawBitmap(current,perspective,composite);
    }
}
