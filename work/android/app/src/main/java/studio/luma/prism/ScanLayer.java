package studio.luma.prism;
import android.graphics.*;

/** Rectify the unobstructed camera region and derive a relief from visible edges.
 *  Single-camera brightness is used for relief height, never reported as distance. */
final class ScanLayer {
    static final int W=132,H=116;
    final Bitmap src=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
    final Bitmap edges=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
    final int[] pixels=new int[W*H],luma=new int[W*H],values=new int[W*H];
    final Canvas c=new Canvas(src);
    final Matrix rect=new Matrix();
    final float[] to={0,0,W,0,W,H,0,H},from=new float[8];
    private final float[] bounds={-24,-74,220,-74,220,74,-24,74};
    final Paint p=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
    final RectF box=new RectF(25,-44,131,49);
    private final float[] q={box.left,box.top,box.right,box.top,box.right,box.bottom,box.left,box.bottom};
    private VisualLook material;
    Shader halo;
    void look(VisualLook s){
        material=s;
        int clear=s.accent&0xffffff;
        halo=new LinearGradient(0,-7,0,4,new int[]{clear,0x52000000|clear,clear},
                new float[]{0,.63f,1},Shader.TileMode.CLAMP);
    }
    final float[] dots=new float[W*H*2],bright=new float[W*H*2];
    int count;
    long last=-100;
    void update(Engine.Frame f,long now){
        if(now-last<48)return;
        last=now;
        // Express sample bounds in the physical coordinates of the projected rectangle.
        if(!rect.setPolyToPoly(bounds,0,f.v,0,4))return;rect.mapPoints(from,q);
        if(!rect.setPolyToPoly(from,0,to,0,4))return;
        src.eraseColor(0xff060a0e);p.setAlpha(255);c.drawBitmap(f.image,rect,p);
        src.getPixels(pixels,0,W,0,0,W,H);
        for(int i=0;i<pixels.length;i++){
            int col=pixels[i];luma[i]=(((col>>16)&255)*77+((col>>8)&255)*150+(col&255)*29)>>8;
        }
        count=0;
        for(int y=1;y<H-1;y++)for(int x=1;x<W-1;x++){
            int i=y*W+x;
            int v=Math.abs(luma[i-1]-luma[i+1])+Math.abs(luma[i-W]-luma[i+W]);
            int m=Math.min(255,3*v);values[i]=m;
            int light=luma[i];
            int r0=Math.min(255,9+light/12+m*3/5),g0=Math.min(255,27+light/5+m);
            int b0=Math.min(255,44+light/4+m);
            pixels[i]=0xff000000|(r0<<16)|(g0<<8)|b0;
            if(v>=22)count++;
        }
        edges.setPixels(pixels,0,W,0,0,W,H);
    }
    void draw(Canvas layer,long t,float sweep,boolean frozen){
        p.setAlpha(frozen?255:205);layer.drawBitmap(src,null,box,p);
        layer.save();layer.clipRect(box.left,box.top,box.right,box.top+box.height()*sweep);
        p.setColorFilter(material.sphere);
        p.setAlpha(234);layer.drawBitmap(edges,null,box,p);layer.restore();p.setColorFilter(null);
        int n=0,m=0;
        double a=.53*Math.sin(.00138*t),sc=Math.cos(a),sn=Math.sin(a);
        for(int y=2;y<H-2;y+=2)for(int x=2;x<W-2;x+=2){
            int i=y*W+x,value=values[i];
            float depth=(luma[i]-115)*.042f+value*.019f;
            float sx=(float)(163+(x-W/2)*.357*sc+depth*sn),sy=(float)(6+(y-H/2)*.158+depth*.86+(x-W/2)*.065*sn);
            if(value>63){bright[m++]=sx;bright[m++]=sy;}
            else if(x%4==0){dots[n++]=sx;dots[n++]=sy;}
        }
        p.setColor(VisualLook.alpha(material.secondary,147));p.setStrokeWidth(.36f);layer.drawPoints(dots,0,n,p);
        p.setStrokeWidth(.62f);p.setColor(material.bright);layer.drawPoints(bright,0,m,p);
    }
}
