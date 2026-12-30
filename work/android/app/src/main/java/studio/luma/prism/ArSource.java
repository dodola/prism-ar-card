package studio.luma.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.Image;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;

import com.google.ar.core.AugmentedImage;
import com.google.ar.core.AugmentedImageDatabase;
import com.google.ar.core.Camera;
import com.google.ar.core.CameraConfig;
import com.google.ar.core.CameraConfigFilter;
import com.google.ar.core.CameraIntrinsics;
import com.google.ar.core.Config;
import com.google.ar.core.Frame;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.ImageInsufficientQualityException;
import com.google.ar.core.exceptions.NotYetAvailableException;

import java.util.ArrayList;
import java.util.List;

/** Owns the camera exclusively. All native calls run on CameraFeed's worker. */
final class ArSource {
    interface Listener {
        // Image and coordinate arrays are borrowed until this callback returns.
        // A zero faceId has no current visual pose, but OpenCV can still use the image.
        void image(Image image, int orientation, double focal, int faceId,
                   float[] cardXY, float[] panelXY, float confidence, long captureNs);
        void failed(String reason, Throwable ex);
        void ready(int registered, int total);
    }

    private static final int MAX_IMAGES = 1000;
    private static final long FRAME_TIMEOUT_MS = 5000;
    private final Context app;
    private final Handler worker;
    private final List<CardStore.Face> faces;
    private final Listener listener;
    private final Runnable step = this::advance;
    private final int[] faceIds;
    private final ArGl gl = new ArGl();
    private Session session;
    private AugmentedImageDatabase database;
    private int next, registered, orientation, active;
    private long lastStamp, lastDelivery;
    private boolean started, resumed, advancing, received, trackingReported;
    private volatile boolean closed;

    private final int[] dimensions = new int[2];
    private final float[] focal = new float[2], principal = new float[2], matrix = new float[16];
    private final float[] candidateCard = new float[8], candidatePanel = new float[8];
    private final float[] card = new float[8], panel = new float[8];

    ArSource(Context app, Handler worker, List<CardStore.Face> faces, Listener listener) {
        this.app = app.getApplicationContext();
        this.worker = worker;
        this.faces = new ArrayList<>(faces);
        this.listener = listener;
        faceIds = new int[Math.min(MAX_IMAGES, faces.size())];
    }

    void start() {
        if (closed || started) return;
        started = true;
        worker.post(step);
    }

    void stop() {
        closed = true;
        worker.removeCallbacks(step);
        if (Looper.myLooper() != worker.getLooper()) worker.post(this::release);
        else if (!advancing) release();
        // During a listener callback advance() first closes its borrowed Image.
    }

    /** One gallery face or one frame per task, so cancellation cannot queue behind the full gallery. */
    private void advance() {
        if (closed) return;
        advancing = true;
        int delay = 0;
        try {
            if (session == null) {
                session = new Session(app);
                selectCamera();
                database = new AugmentedImageDatabase(session);
            } else if (database != null) {
                if (next < faces.size() && registered < MAX_IMAGES) register(next++);
                else beginFrames();
            } else if (!pump()) {
                if (SystemClock.elapsedRealtime() - lastDelivery > (received ? FRAME_TIMEOUT_MS : 2*FRAME_TIMEOUT_MS))
                    throw new IllegalStateException("ARCore CPU frame timeout");
                delay = 4; // BLOCKING can return a duplicate frame at startup.
            }
        } catch (Exception | LinkageError | OutOfMemoryError ex) {
            if (!closed) {
                String reason = resumed ? "ARCore 取景中断" :
                        database != null && registered == 0 && next >= faces.size()
                                ? "没有可用于 ARCore 的卡面" : "ARCore 启动失败";
                closed = true;
                release();
                listener.failed(reason, ex);
            }
        } finally {
            advancing = false;
            if (closed) release();
            else worker.postDelayed(step, delay);
        }
    }

    private void selectCamera() throws Exception {
        CameraConfig initial = session.getCameraConfig(), best = initial;
        // Keep ARCore's lens and frame rate. A secondary 720p stream can
        // starve the tracking stream on machines with few CPU cores.
        boolean light = Runtime.getRuntime().availableProcessors() <= 4;
        for (CameraConfig c : session.getSupportedCameraConfigs(new CameraConfigFilter(session))) {
            if (!initial.getCameraId().equals(c.getCameraId())
                    || !initial.getFpsRange().equals(c.getFpsRange())
                    || c.getDepthSensorUsage() != initial.getDepthSensorUsage()
                    || c.getFacingDirection() != CameraConfig.FacingDirection.BACK) continue;
            if (cost(c.getImageSize(),light) < cost(best.getImageSize(),light)) best = c;
        }
        if (best != initial) session.setCameraConfig(best);
        CameraManager mgr = app.getSystemService(CameraManager.class);
        Integer angle = mgr.getCameraCharacteristics(best.getCameraId())
                .get(CameraCharacteristics.SENSOR_ORIENTATION);
        if (angle == null) throw new IllegalStateException("Unknown sensor orientation");
        orientation = angle;
        // Our offscreen viewport matches the unrotated CPU image. Stage applies
        // the actual screen rotation and crop to both the overlay and image.
        Size viewport = best.getImageSize();
        session.setDisplayGeometry(orientation / 90, viewport.getWidth(), viewport.getHeight());
    }

    private static int cost(Size size, boolean light) {
        int w = size.getWidth(), h = size.getHeight();
        if (light) return Math.abs(w-640)+Math.abs(h-480);
        return Math.abs(w-1280) + Math.abs(h-720) + (w*h>1280*960 ? 2000 : 0);
    }

    private void register(int i) {
        Bitmap bitmap = faces.get(i).load(app);
        if (bitmap == null) return;
        try {
            if (closed) return;
            // Width refers to this exact crop. Never infer it from the print format,
            // or the case size. Do not share user names or persist another copy.
            float meters = CardStore.widthMm(app,faces.get(i)) * .001f;
            int index = meters>0 ? database.addImage("face-" + i, bitmap, meters)
                    : database.addImage("face-" + i, bitmap);
            faceIds[index] = i + 1;
            registered++;
        } catch (ImageInsufficientQualityException ignored) {
            // The OpenCV gallery retains this face at the same one-based ID.
            Log.i("Prism","ARCore skipped low-detail face="+(i+1));
        } finally {
            bitmap.recycle();
        }
    }

    private void beginFrames() throws Exception {
        if (registered == 0) throw new IllegalStateException("No ARCore image references");
        Config config = new Config(session)
                .setUpdateMode(Config.UpdateMode.BLOCKING)
                .setPlaneFindingMode(Config.PlaneFindingMode.DISABLED)
                .setLightEstimationMode(Config.LightEstimationMode.DISABLED)
                .setFocusMode(Config.FocusMode.AUTO)
                .setAugmentedImageDatabase(database);
        session.configure(config);
        database = null;
        if (closed) return;
        session.setCameraTextureNames(new int[]{gl.open()});
        if (closed) return;
        session.resume();
        resumed = true;
        lastDelivery = SystemClock.elapsedRealtime();
        if (!closed) listener.ready(registered, faces.size());
    }

    private boolean pump() throws Exception {
        Frame frame = session.update();
        long stamp = frame.getTimestamp();
        if (closed || stamp == 0 || stamp == lastStamp) return false;
        lastStamp = stamp;
        try (Image image = frame.acquireCameraImage()) {
            if (image.getFormat() != ImageFormat.YUV_420_888)
                throw new IllegalStateException("Unsupported ARCore image format");
            if (!closed) deliver(frame, image);
            received = true;
            lastDelivery = SystemClock.elapsedRealtime();
            return true;
        } catch (NotYetAvailableException warmingUp) {
            return false;
        }
    }

    private void deliver(Frame frame, Image image) {
        int w = image.getWidth(), h = image.getHeight();
        Camera camera = frame.getCamera();
        CameraIntrinsics intrinsics = camera.getImageIntrinsics();
        intrinsics.getImageDimensions(dimensions, 0);
        intrinsics.getFocalLength(focal, 0);
        intrinsics.getPrincipalPoint(principal, 0);
        float sx = (float)w / dimensions[0], sy = (float)h / dimensions[1];
        float fx = focal[0]*sx, fy = focal[1]*sy;
        float cx = principal[0]*sx, cy = principal[1]*sy;
        boolean calibrated = fx>0 && fy>0 && fx<w*5 && fy<h*5 && cx>0 && cx<w && cy>0 && cy<h;
        int selected = 0;
        float score = 0, rank = 0;
        if (calibrated && camera.getTrackingState()==TrackingState.TRACKING) {
            if (!trackingReported) {
                Log.i("Prism","ARCore camera tracking");
                trackingReported = true;
            }
            Pose inverse = null;
            for (AugmentedImage target : session.getAllTrackables(AugmentedImage.class)) {
                // Moving cards must never use LAST_KNOWN_POSE, even while TRACKING.
                if (target.getTrackingState()!=TrackingState.TRACKING
                        || target.getTrackingMethod()!=AugmentedImage.TrackingMethod.FULL_TRACKING) continue;
                int index = target.getIndex();
                if (index<0 || index>=faceIds.length || faceIds[index]==0) continue;
                if (inverse==null) inverse = camera.getPose().inverse();
                inverse.compose(target.getCenterPose()).toMatrix(matrix, 0);
                float quality = ArProjection.project(matrix, target.getExtentX(), target.getExtentZ(),
                        fx, fy, cx, cy, w, h, candidateCard, candidatePanel);
                int id = faceIds[index];
                float merit = quality + (active==id ? .08f : 0);
                if (quality<=0 || merit<=rank) continue;
                rank = merit;
                score = quality;
                selected = id;
                System.arraycopy(candidateCard, 0, card, 0, 8);
                System.arraycopy(candidatePanel, 0, panel, 0, 8);
            }
        }
        if (selected!=0 && selected!=active)
            Log.i("Prism", "ARCore FULL_TRACKING face=" + selected);
        active = selected;
        if (!closed) listener.image(image, orientation, calibrated ? (fx+fy)*.5 : w*.81,
                selected, selected==0 ? null : card, selected==0 ? null : panel, score, frame.getTimestamp());
    }

    private void release() {
        Session closing = session;
        if (closing == null) return;
        session = null;
        database = null;
        try {
            if (resumed) closing.pause();
        } catch (RuntimeException | LinkageError ex) {
            Log.w("Prism", "ARCore pause failed", ex);
        } finally {
            resumed = false;
            try {
                gl.close();
            } catch (RuntimeException | LinkageError ex) {
                Log.w("Prism", "ARCore EGL cleanup failed", ex);
            }
        }
        // pause() releases the camera. close() may take seconds. On normal stop
        // queue it before CameraFeed calls quitSafely() on this background looper.
        Runnable free = () -> {
            try { closing.close(); }
            catch (RuntimeException | LinkageError ex) { Log.w("Prism", "ARCore close failed", ex); }
        };
        if (advancing || !worker.post(free)) free.run();
    }
}
