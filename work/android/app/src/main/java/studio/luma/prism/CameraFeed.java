package studio.luma.prism;

import android.annotation.SuppressLint;
import android.content.Context;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.graphics.*;
import android.media.*;
import android.os.*;
import android.util.*;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.*;
import android.view.Choreographer;

final class CameraFeed {
    interface Listener {
        void show(CameraFeed feed,Engine.Frame frame);
        void error(CameraFeed feed,String message);
        void spatialReady(CameraFeed feed,int registered,int total);
        void unavailable(CameraFeed feed,String reason);
    }
    final Listener listener;
    final CameraManager mgr;
    final Handler ui=new Handler(Looper.getMainLooper());
    final HandlerThread thread=new HandlerThread("prism.camera",android.os.Process.THREAD_PRIORITY_DISPLAY);
    final Handler handler;
    final ArrayBlockingQueue<Engine.Frame> queue=new ArrayBlockingQueue<>(3);
    // The camera handler only copies a luminance image and converts the preview.
    // A slow rediscovery never owns an ImageReader image, bitmap or view.
    private static final class Luma {
        final ByteBuffer pixels;
        final float[] card=new float[8],panel=new float[8];
        long time;
        double focal;
        int face;
        float confidence;
        Luma(int size){pixels=ByteBuffer.allocateDirect(size);}
    }
    private final HandlerThread analysisThread=new HandlerThread("prism.track",-2);
    private Handler analysis;
    private final ArrayBlockingQueue<Luma> freeY=new ArrayBlockingQueue<>(3);
    private final AtomicReference<Luma> work=new AtomicReference<>();
    private final AtomicReference<Engine.Frame> pending=new AtomicReference<>();
    private final AtomicBoolean requested=new AtomicBoolean();
    private final PoseTimeline timeline=new PoseTimeline();
    private final HybridTracker hybrid=new HybridTracker();
    private ArSource ar;
    private boolean fusionReported;
    final boolean spatial;
    private final float[] pose=new float[25];
    private final Choreographer vsync=Choreographer.getInstance();
    private final Choreographer.FrameCallback present=this::deliver;
    private final Runnable runTracker=this::analyze;
    private Engine.Frame shown;
    private final float[] measured=new float[25];
    private int width,height;
    private final FrameClock clock=new FrameClock();
    private long lastConfirmed;
    private boolean realtime;
    private void requestDraw(){
        if(!closed&&requested.compareAndSet(false,true))vsync.postFrameCallback(present);
    }
    private void deliver(long frameTime){
        requested.set(false);
        if(closed)return;
        Engine.Frame latest=pending.getAndSet(null);
        boolean fresh=latest!=null;
        if(!fresh)latest=shown;
        if(latest==null)return;
        long previous=latest.stats[0];
        int state=timeline.read(latest.timeNs,measured,latest.stats);
        if(!fresh&&previous==latest.stats[0])return;
        if(fresh&&shown!=null&&shown.lock()==2&&FrameClock.awaitMeasurement(
                latest.receivedNs-shown.receivedNs,latest.timeNs-latest.stats[0],
                SystemClock.elapsedRealtimeNanos()-latest.receivedNs)){
            // Never put an older frame in front of a newer pending one.
            if(!pending.compareAndSet(null,latest))queue.offer(latest);
            requestDraw();return;
        }
        System.arraycopy(measured,0,latest.v,0,25);
        // A native fade can briefly bridge a missed image. Never let a
        // camera with stalled timestamps keep that fade visible indefinitely.
        if((state&12)==8)lastConfirmed=latest.receivedNs;
        else if((state&12)==4&&(lastConfirmed==0||latest.receivedNs-lastConfirmed>160_000_000L)){
            state=0;latest.v[8]=0;latest.stats[2]=HybridTracker.NONE;
        }
        latest.state=state;
        latest.deliveredNs=SystemClock.elapsedRealtimeNanos();
        shown=latest;
        listener.show(this,latest);
    }
    private void loadGallery(){
        try{
            if(closed)return;
            engine=Engine.open();
            if(engine==0)throw new IllegalStateException("OpenCV");
            for(int i=0;i<faces.size()&&!closed;i++){
                Bitmap ref=faces.get(i).load(app);
                if(ref!=null){
                    try{
                        if(Engine.add(engine,ref,i+1)<=0)Log.w("Prism","Skipped low-detail reference "+(i+1));
                    }finally{ref.recycle();}
                }
            }
        }catch(RuntimeException|OutOfMemoryError ex){fail("卡片库加载失败，请重新打开取景",ex);}
    }
    private void submit(ByteBuffer source,int stride,long time,double fx,int id,float[] card,float[] panel,float quality){
        Luma next=freeY.poll();
        if(next==null)return;
        if(!Engine.copyGray(source,next.pixels,width,height,stride)){freeY.offer(next);return;}
        // Copy the borrowed AR projection into the same slot as this sensor image.
        // If a busy tracker drops a frame, its AR observation drops with it.
        next.time=time;next.focal=fx;
        next.face=(id>0&&id<=faces.size()&&card!=null&&panel!=null)?id:0;
        next.confidence=next.face==0?0:quality;
        if(next.face>0){
            System.arraycopy(card,0,next.card,0,8);
            System.arraycopy(panel,0,next.panel,0,8);
        }
        Luma dropped=work.getAndSet(next);
        if(dropped!=null)freeY.offer(dropped);
        else analysis.post(runTracker);
    }
    private void analyze(){
        Luma in=work.getAndSet(null);
        if(in==null)return;
        try{
            if(closed||engine==0)return;
            long start=SystemClock.elapsedRealtimeNanos();
            int state=Engine.track(engine,in.pixels,width,height,in.focal,in.time*1e-9,pose);
            if(closed||state<0)return;
            int source=state>0?HybridTracker.VISION:HybridTracker.NONE;
            if(spatial){
                state=hybrid.combine(in.time,state,pose,in.face,in.card,in.panel,in.confidence);
                source=hybrid.source();
                if(source==HybridTracker.FUSED&&!fusionReported){
                    fusionReported=true;
                    Log.i("Prism","First fused pose face="+(state>>>4));
                }
            }
            timeline.publish(in.time,state,pose,SystemClock.elapsedRealtimeNanos()-start,source);
            requestDraw();
        }finally{freeY.offer(in);}
    }
    volatile boolean closed;
    private long engine;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private int orientation,af;
    private Range<Integer> fastPreview;
    private double focal;
    private int bad;
    final List<CardStore.Face> faces;
    final boolean recording;
    private final Context app;
    CameraFeed(Context c,Listener l,boolean captureOnly,String preferred,boolean useSpatial){
        app=c.getApplicationContext();
        recording=captureOnly;
        spatial=!captureOnly&&useSpatial;
        faces=captureOnly?Collections.emptyList():CardStore.list(app);
        if(!captureOnly){
            // A recently previewed card should be checked in the first gallery group.
            for(int i=0;i<faces.size();i++)if(faces.get(i).id.equals(preferred)){
                Collections.swap(faces,0,i);break;
            }
            analysisThread.start();analysis=new Handler(analysisThread.getLooper());
        }
        mgr=(CameraManager)c.getSystemService(Context.CAMERA_SERVICE);
        listener=l;
        thread.start();
        handler=new Handler(thread.getLooper());
        if(!captureOnly)analysis.post(this::loadGallery);
        handler.post(spatial?this::openSpatial:this::open);
    }
    private void fail(String message,Throwable t){
        Log.e("Prism",message,t);
        ui.post(()->{if(!closed)listener.error(this,message);});
    }
    private void fallback(String reason,Throwable ex){
        if(closed)return;
        Log.w("Prism","ARCore fallback: "+reason,ex);
        ui.post(()->{if(!closed)listener.unavailable(this,reason);});
    }
    private void buffers(int w,int h){
        width=w;height=h;
        for(int k=0;k<3;k++){
            if(!recording)freeY.add(new Luma(w*h));
            queue.add(new Engine.Frame(Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)));
        }
    }
    private void openSpatial(){
        if(closed)return;
        try{
            ar=new ArSource(app,handler,faces,new ArSource.Listener(){
                public void image(Image im,int rotation,double fx,int id,float[] card,float[] panel,float quality,long captureNs){
                    if(closed)return;
                    if(width==0){
                        buffers(im.getWidth(),im.getHeight());
                        Log.i("Prism","AR input "+width+"x"+height+" rotation "+rotation+" f="+fx);
                    }
                    if(width!=im.getWidth()||height!=im.getHeight()){
                        fallback("相机分辨率已更改",null);return;
                    }
                    processImage(im,rotation,fx,id,card,panel,quality,captureNs);
                }
                public void ready(int registered,int total){
                    ui.post(()->{if(!closed)listener.spatialReady(CameraFeed.this,registered,total);});
                }
                public void failed(String reason,Throwable ex){fallback(reason,ex);}
            });
            ar.start();
        }catch(RuntimeException|LinkageError|OutOfMemoryError e){fallback("无法初始化 ARCore",e);}
    }
    @SuppressLint("MissingPermission")
    private void open(){
        try{
            if(closed)return;
            String selected=null;
            for(String id:mgr.getCameraIdList()){
                CameraCharacteristics info=mgr.getCameraCharacteristics(id);
                if(Objects.equals(info.get(CameraCharacteristics.LENS_FACING),CameraCharacteristics.LENS_FACING_BACK)){
                    selected=id;break;
                }
            }
            if(selected==null){fail("未找到后置摄像头",null);return;}
            CameraCharacteristics ch=mgr.getCameraCharacteristics(selected);
            StreamConfigurationMap map=ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size best=null;double cost=Double.MAX_VALUE;
            for(Size s:map.getOutputSizes(ImageFormat.YUV_420_888)){
                int w=s.getWidth(),h=s.getHeight();
                if((w&1)!=0 || (h&1)!=0)continue;
                double delta=Math.abs(w-1280)+Math.abs(h-720)*.8+Math.abs((double)w/h-16./9.)*350;
                if(delta<cost){best=s;cost=delta;}
            }
            if(best==null){fail("后置相机没有可用的预览分辨率",null);return;}
            int w=best.getWidth(),h=best.getHeight();
            // Use a normal camera session only. A variable range lets exposure
            // fall back to 30 fps in dim conditions without forcing short exposures.
            if(!recording)try{
                long ns=map.getOutputMinFrameDuration(ImageFormat.YUV_420_888,best);
                Range<Integer>[] targets=ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                if(targets!=null)for(Range<Integer> range:targets){
                    int lower=range.getLower(),upper=range.getUpper();
                    if(upper<30||upper>60||lower>30||ns>1020000000L/upper)continue;
                    if(ns==0&&upper>30)continue;
                    if(fastPreview==null||upper>fastPreview.getUpper()||
                      (upper==fastPreview.getUpper()&&lower>fastPreview.getLower()))fastPreview=range;
                }
            }catch(IllegalArgumentException ignored){fastPreview=null;}
            orientation=ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            SizeF sensor=ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            float[] fl=ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            focal=w*.81;
            if(sensor!=null && fl!=null && fl.length>0 && sensor.getWidth()>0 && sensor.getHeight()>0){
                double px=fl[0]*Math.max(w/sensor.getWidth(),h/sensor.getHeight());
                if(px>w*.34 && px<w*2.6)focal=px;
            }
            af=-1;
            int[] modes=ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            if(modes!=null)for(int mode:modes){
                if(mode==CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)af=mode;
                if(mode==CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO){af=mode;break;}
            }
            Log.i("Prism","Input "+w+"x"+h+" rotation "+orientation+" f="+focal+" target="+fastPreview);
            buffers(w,h);
            realtime=Objects.equals(ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE),
                CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME);
            reader=ImageReader.newInstance(w,h,ImageFormat.YUV_420_888,3);
            reader.setOnImageAvailableListener(this::receive,handler);
            mgr.openCamera(selected,new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice cam){
                    if(closed){cam.close();return;}
                    device=cam;
                    try{cam.createCaptureSession(Collections.singletonList(reader.getSurface()),callbacks,handler);}
                    catch(Exception e){fail("无法开始预览，请重新开启相机",e);}
                }
                public void onDisconnected(CameraDevice c){c.close();fail("相机连接已中断，请重试",null);}
                public void onError(CameraDevice c,int n){c.close();fail("相机暂不可用，请关闭其他拍摄应用后重试",null);}
            },handler);
        }catch(Exception e){fail("打开后置相机失败，请检查相机权限",e);}
    }
    private final CameraCaptureSession.StateCallback callbacks=new CameraCaptureSession.StateCallback(){
        public void onConfigured(CameraCaptureSession c){
            if(closed){c.close();return;}
            session=c;
            try{
                CaptureRequest.Builder req=device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                req.addTarget(reader.getSurface());
                if(af>=0)req.set(CaptureRequest.CONTROL_AF_MODE,af);
                if(fastPreview!=null){
                    try{
                        req.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,fastPreview);
                        c.setRepeatingRequest(req.build(),null,handler);
                        return;
                    }catch(IllegalArgumentException rejected){
                        req.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,null);
                    }
                }
                c.setRepeatingRequest(req.build(),null,handler);
            }catch(Exception e){fail("相机无法输出图像，请重新开启",e);}
        }
        public void onConfigureFailed(CameraCaptureSession c){fail("此相机无法启动预览",null);}
    };
    private void receive(ImageReader src){
        if(closed)return;
        try(Image im=src.acquireLatestImage()){
            if(im!=null)processImage(im,orientation,focal,0,null,null,0,im.getTimestamp());
        }catch(Exception e){if(!closed)fail("取景中断，请重新开启相机",e);}
    }
    private void processImage(Image im,int rotation,double fx,int id,float[] card,float[] panel,float quality,long sensor){
        Engine.Frame frame=queue.poll();
        if(frame==null)return;
        frame.receivedNs=SystemClock.elapsedRealtimeNanos();
        frame.sensorNs=realtime&&sensor>0&&sensor<=frame.receivedNs?sensor:0;
        frame.timeNs=clock.tick(sensor,frame.receivedNs);
        frame.orientation=rotation;
        Image.Plane[] p=im.getPlanes();
        ByteBuffer y=p[0].getBuffer().slice();
        if(!recording)submit(y,p[0].getRowStride(),frame.timeNs,fx,id,card,panel,quality);
        frame.state=Engine.convert(frame.image,y,p[1].getBuffer().slice(),p[2].getBuffer().slice(),
            p[0].getRowStride(),p[1].getRowStride(),p[2].getRowStride(),p[1].getPixelStride(),p[2].getPixelStride());
        frame.convertedNs=SystemClock.elapsedRealtimeNanos();
        if(frame.state<0){
            queue.offer(frame);
            if(++bad==5){
                if(spatial)fallback("ARCore 相机图像不可用",null);
                else fail("无法读取相机图像",null);
            }
            return;
        }
        bad=0;
        Engine.Frame stale=pending.getAndSet(frame);
        if(stale!=null)queue.offer(stale);
        requestDraw();
    }
    void release(Engine.Frame f){ if(!closed && f!=null)queue.offer(f); }
    void stop(Runnable released){
        if(closed)return;
        closed=true;
        vsync.removeFrameCallback(present);shown=null;
        pending.set(null);
        handler.post(()->{
            if(ar!=null)ar.stop();
            if(session!=null)session.close();
            if(device!=null)device.close();
            if(reader!=null)reader.close();
            if(analysis!=null){
                work.set(null);
                analysis.post(()->{
                    if(engine!=0){Engine.close(engine);engine=0;}
                    analysisThread.quitSafely();
                });
            }
            ui.post(released);
            thread.quitSafely();
        });
    }
}
