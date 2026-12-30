package studio.luma.prism;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.Log;
import java.util.Arrays;
import java.util.Locale;

/** Optional diagnostics. Count each camera image only once, even if its pose arrives later. */
final class FrameMeter {
    private static final int N=120;
    private final long[] preview=new long[N],tracking=new long[N],age=new long[N],sensor=new long[N];
    private final long[] convert=new long[N],waiting=new long[N],render=new long[N];
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private long previous,start,lastPose;
    private int n,m,a,s;
    private String line1="正在测量…",line2="";
    private boolean enabled;
    boolean toggle(){
        enabled=!enabled;
        reset();
        return enabled;
    }
    void reset(){
        previous=start=lastPose=0;
        n=m=a=s=0;
        line1="正在测量…";line2="";
    }
    private static String report(long[] values,int count){
        if(count==0)return "–";
        Arrays.sort(values,0,count);
        return Math.round(values[(count-1)/2]/1e6)+"/"+Math.round(values[(int)Math.ceil(.95*count)-1]/1e6);
    }
    void draw(Canvas c,Engine.Frame f,float dp,boolean visible){
        if(!enabled)return;
        long now=SystemClock.elapsedRealtimeNanos();
        if(previous!=f.timeNs){
            if(start==0)start=now;
            previous=f.timeNs;
            convert[n]=f.convertedNs-f.receivedNs;
            waiting[n]=f.deliveredNs-f.convertedNs;
            render[n]=now-f.deliveredNs;
            preview[n++]=now-f.receivedNs;
            if(f.sensorNs>0)sensor[s++]=now-f.sensorNs;
            if(f.stats[0]>0&&f.stats[0]<=f.timeNs){
                if(lastPose!=f.stats[0]){
                    lastPose=f.stats[0];
                    tracking[m++]=f.stats[1];
                }
                if(f.lock()==2)age[a++]=f.timeNs-f.stats[0];
            }
            if(n==N||now-start>=1500000000L){
                String fps=String.format(Locale.ROOT,"%.0f",1e9*(n-1)/Math.max(1,now-start));
                String p=report(preview,n),t=report(tracking,m),g=report(age,a);
                line1=fps+" FPS    预览 "+p+" ms    跟踪 "+t+" ms";
                line2="位置帧差 "+g+" ms    中位数 / P95";
                Log.i("Prism","Perf frames="+n+" fps="+fps+" callbackToDraw="+p+
                    " convert="+report(convert,n)+" queue="+report(waiting,n)+" draw="+report(render,n)+
                    " tracker="+t+" poseAge="+g+" sensorToDraw="+report(sensor,s)+" ms");
                n=m=a=s=0;start=0;
            }
        }
        if(!visible)return;
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(dp*11);
        float x=dp*17,y=dp*61;
        float width=Math.max(paint.measureText(line1),paint.measureText(line2))+dp*20;
        paint.setColor(0xc00a1520);
        c.drawRoundRect(x,y,x+width,y+dp*44,dp*9,dp*9,paint);
        paint.setColor(0xffffffff);c.drawText(line1,x+dp*10,y+dp*17,paint);
        paint.setColor(0xff9be8e1);c.drawText(line2,x+dp*10,y+dp*33,paint);
    }
}
