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

final class CameraFeed {
    interface Listener {
        void show(CameraFeed feed,Engine.Frame frame);
        void error(CameraFeed feed,String message);
    }
    final Listener listener;
    final CameraManager mgr;
    final Handler ui=new Handler(Looper.getMainLooper());
    final HandlerThread thread=new HandlerThread("prism.camera");
    final Handler handler;
    final ArrayBlockingQueue<Engine.Frame> queue=new ArrayBlockingQueue<>(3);
    volatile boolean closed;
    private long engine;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private int orientation,af;
    private double focal;
    private int bad;
    CameraFeed(Context c,Listener l){
        mgr=(CameraManager)c.getSystemService(Context.CAMERA_SERVICE);
        listener=l;
        thread.start();
        handler=new Handler(thread.getLooper());
        handler.post(this::open);
    }
    private void fail(String message,Throwable t){
        Log.e("Prism",message,t);
        ui.post(()->{if(!closed)listener.error(this,message);});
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
            Log.i("Prism","Input "+w+"x"+h+" rotation "+orientation+" f="+focal);
            engine=Engine.open();
            reader=ImageReader.newInstance(w,h,ImageFormat.YUV_420_888,3);
            for(int k=0;k<3;k++)queue.add(new Engine.Frame(Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)));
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
                c.setRepeatingRequest(req.build(),null,handler);
            }catch(Exception e){fail("相机无法输出图像，请重新开启",e);}
        }
        public void onConfigureFailed(CameraCaptureSession c){fail("此相机无法启动预览",null);}
    };
    private void receive(ImageReader src){
        if(closed)return;
        try(Image im=src.acquireLatestImage()){
            if(im==null)return;
            Engine.Frame frame=queue.poll();
            if(frame==null)return;
            Image.Plane[] p=im.getPlanes();
            frame.orientation=orientation;
            frame.state=Engine.frame(engine,frame.image,p[0].getBuffer().slice(),p[1].getBuffer().slice(),p[2].getBuffer().slice(),
                p[0].getRowStride(),p[1].getRowStride(),p[2].getRowStride(),p[1].getPixelStride(),p[2].getPixelStride(),
                focal,SystemClock.elapsedRealtimeNanos()*1e-9,frame.v);
            if(frame.state<0){
                queue.offer(frame);
                if(++bad==5)fail("无法读取相机图像",null);
                return;
            }
            ui.post(()->{if(!closed)listener.show(this,frame);});
        }catch(Exception e){if(!closed)fail("取景中断，请重新开启相机",e);}
    }
    void release(Engine.Frame f){ if(!closed && f!=null)queue.offer(f); }
    void stop(){
        if(closed)return;
        closed=true;
        handler.post(()->{
            if(session!=null)session.close();
            if(device!=null)device.close();
            if(reader!=null)reader.close();
            if(engine!=0){Engine.close(engine);engine=0;}
            thread.quitSafely();
        });
    }
}
