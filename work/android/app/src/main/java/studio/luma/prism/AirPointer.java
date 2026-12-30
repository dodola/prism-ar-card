package studio.luma.prism;

import android.content.Context;
import android.graphics.*;
import android.os.*;
import java.io.EOFException;
import java.io.InputStream;
import java.util.Arrays;

/** Single outstanding downsampled camera frame. Inference never blocks the preview. */
final class AirPointer {
    interface Listener {
        void detected(AirPointer source,long serial,long time,float[] plane,float[] finger);
        void error(AirPointer source);
    }
    private final HandlerThread thread=new HandlerThread("prism.finger",android.os.Process.THREAD_PRIORITY_DEFAULT);
    private final Handler worker,ui=new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final Paint filter=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect sampleRect=new Rect();
    private volatile boolean stopped,ready;
    private boolean busy;
    private long next,ptr,lastImage;
    private Bitmap input;
    private Canvas sample;
    private static byte[] model(Context c,String name)throws Exception{
        // AssetInputStream.available() reports the remaining bytes of this APK asset.
        try(InputStream s=c.getAssets().open(name+".onnx")){
            byte[] bytes=new byte[s.available()];
            for(int offset=0;offset<bytes.length;){
                int n=s.read(bytes,offset,bytes.length-offset);
                if(n<=0)throw new EOFException(name);
                offset+=n;
            }
            return bytes;
        }
    }
    AirPointer(Context c,Listener l){
        listener=l;thread.start();worker=new Handler(thread.getLooper());
        Context app=c.getApplicationContext();
        worker.post(()->{
            try{
                if(stopped)return;
                ptr=Engine.openHand(model(app,"palm_detection_mediapipe"),model(app,"handpose_estimation_mediapipe"));
                ready=ptr!=0;
            }catch(Exception|OutOfMemoryError ex){android.util.Log.e("Prism","Hand model unavailable");}
            if(!ready)ui.post(()->{if(!stopped)listener.error(this);});
        });
    }
    void accept(Engine.Frame f,int rot,long serial){
        final long t=SystemClock.elapsedRealtime();
        if(!ready||busy||stopped||t<next||lastImage==f.timeNs)return;
        lastImage=f.timeNs;
        int w=f.image.getWidth(),h=f.image.getHeight();
        int sw=Math.min(w,640),sh=Math.max(1,Math.round(h*sw/(float)w));
        if(input==null||input.getWidth()!=sw||input.getHeight()!=sh){
            input=Bitmap.createBitmap(sw,sh,Bitmap.Config.ARGB_8888);sample=new Canvas(input);
            sampleRect.set(0,0,sw,sh);
        }
        sample.drawBitmap(f.image,null,sampleRect,filter);
        float[] corners=Arrays.copyOf(f.v,8);
        busy=true;
        worker.post(()->{
            if(stopped)return;
            float[] xy=new float[3];
            boolean hit=Engine.point(ptr,input,rot,xy);
            xy[0]*=(float)w/sw;xy[1]*=(float)h/sh;
            ui.post(()->{
                // Allow a fresh point at camera cadence. Only rate-limit reacquisition
                // when there is no hand. Keep at most one in-flight inference.
                next=t+(hit?15:44);
                busy=false;
                if(!stopped)listener.detected(this,serial,t,corners,hit?xy:null);
            });
        });
    }
    void close(){
        if(stopped)return;
        stopped=true;
        worker.post(()->{Engine.closeHand(ptr);ptr=0;thread.quitSafely();});
    }
}
