package studio.luma.prism;
import android.graphics.Bitmap;
import java.nio.ByteBuffer;
final class Engine {
    static { System.loadLibrary("c++_shared");System.loadLibrary("opencv_java4");System.loadLibrary("prism"); }
    static native int add(long p,Bitmap ref,int id);
    static native int quality(Bitmap ref);
    static native boolean corners(Bitmap src,float[] xy);
    static native long openHand(byte[] palm,byte[] hand);
    static native void closeHand(long p);
    static native boolean point(long p,Bitmap sample,int rotation,float[] xy);
    static native long open();
    static native void close(long p);
    static native int sample(long p,Bitmap b,double f,float[] a);
    static native int convert(Bitmap b,ByteBuffer y,ByteBuffer u,ByteBuffer v,int sy,int su,int sv,int pu,int pv);
    static native boolean copyGray(ByteBuffer src,ByteBuffer dst,int w,int h,int stride);
    static native int track(long p,ByteBuffer gray,int w,int h,double f,double time,float[] a);
    static final class Frame {
        final Bitmap image;
        final float[] v=new float[25];
        final float[] raw=new float[9],card=new float[8];
        final long[] stats=new long[3]; // pose timestamp, cost, contributing tracker(s)
        long timeNs,receivedNs,convertedNs,deliveredNs,sensorNs;
        boolean hasCard;
        int state,orientation;
        Frame(Bitmap b){image=b;}
        int lock(){return (state>>2)&3;}
        int face(){return state>>>4;}
        int tags(){return state&3;}
    }
}
