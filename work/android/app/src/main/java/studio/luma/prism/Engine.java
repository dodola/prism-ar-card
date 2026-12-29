package studio.luma.prism;
import android.graphics.Bitmap;
import java.nio.ByteBuffer;
final class Engine {
    static { System.loadLibrary("prism"); }
    static native long open();
    static native void close(long p);
    static native int sample(long p,Bitmap b,double f,float[] a);
    static native int frame(long p,Bitmap b,ByteBuffer y,ByteBuffer u,ByteBuffer v,int sy,int su,int sv,int pu,int pv,double f,double time,float[] a);
    static final class Frame {
        final Bitmap image;
        final float[] v=new float[25];
        int state,orientation;
        Frame(Bitmap b){image=b;}
        int lock(){return state>>2;}
        int tags(){return state&3;}
    }
}
