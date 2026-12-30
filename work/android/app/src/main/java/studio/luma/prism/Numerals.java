package studio.luma.prism;
import android.graphics.*;

/** Geometric display figures on a 16 x 30 unit centreline, optically corrected. */
final class Numerals {
    // One high-resolution alpha atlas keeps the exact stroke and glow at any tilt.
    private static final int SCALE=9,CW=28*SCALE,CH=42*SCALE;
    private final Bitmap atlas=Bitmap.createBitmap(5*CW,2*CH,Bitmap.Config.ALPHA_8);
    private final Rect[] source=new Rect[10];
    private final RectF box=new RectF();
    private final Paint filter=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    Numerals(){
        final Path[] paths=new Path[10];
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        for(int i=0;i<10;i++)paths[i]=new Path();
        Path d=paths[0];d.addRoundRect(0,0,16,30,5.15f,5.15f,Path.Direction.CW);
        d.moveTo(1.5f,27);d.lineTo(14.5f,3);
        d=paths[1];d.moveTo(1.6f,6);d.lineTo(8.6f,0);d.lineTo(8.6f,29.85f);d.moveTo(.9f,30);d.lineTo(15.4f,30);
        d=paths[2];d.moveTo(.3f,5.5f);d.quadTo(.3f,0,6,0);d.lineTo(10.5f,0);d.quadTo(16,0,16,5.45f);
        d.lineTo(16,8.5f);d.cubicTo(16,12,15.4f,12.55f,12.5f,14.8f);d.lineTo(3,22.2f);d.quadTo(0,24.3f,0,27.6f);
        d.lineTo(0,30);d.lineTo(16,30);
        d=paths[3];d.moveTo(.6f,0);d.lineTo(15.75f,0);d.lineTo(6.45f,13.65f);d.lineTo(10.8f,13.65f);
        d.quadTo(16,13.65f,16,19.2f);d.lineTo(16,24.6f);d.quadTo(16,30,10.1f,30);d.lineTo(5.4f,30);d.quadTo(.2f,30,.2f,25.2f);
        d=paths[4];d.moveTo(10,0);d.lineTo(-.8f,20.3f);d.lineTo(17.15f,20.3f);d.moveTo(12.6f,10.3f);d.lineTo(12.6f,30);
        d=paths[5];d.moveTo(15.5f,0);d.lineTo(.9f,0);d.lineTo(.25f,13.65f);d.lineTo(10.8f,13.65f);
        d.quadTo(16,13.65f,16,19.15f);d.lineTo(16,24.6f);d.quadTo(16,30,10.1f,30);d.lineTo(5.4f,30);d.quadTo(.2f,30,.2f,25.5f);
        d=paths[6];d.moveTo(15.3f,0);d.lineTo(6.25f,0);d.quadTo(0,0,0,6.7f);d.lineTo(0,24.8f);
        d.quadTo(0,30,5.4f,30);d.lineTo(10.6f,30);d.quadTo(16,30,16,24.8f);d.lineTo(16,19.4f);d.quadTo(16,14.4f,10.75f,14.4f);d.lineTo(.2f,14.4f);
        d=paths[7];d.moveTo(0,0);d.lineTo(16,0);d.lineTo(16,2.4f);d.lineTo(4.8f,30);
        d=paths[8];d.addRoundRect(.65f,0,15.35f,14.4f,5,5,Path.Direction.CW);d.addRoundRect(0,14.4f,16,30,5.2f,5.2f,Path.Direction.CW);
        Matrix reflect=new Matrix();reflect.setRotate(180,8,15);
        paths[6].transform(reflect,paths[9]);
        pen.setStyle(Paint.Style.STROKE);pen.setStrokeJoin(Paint.Join.ROUND);pen.setStrokeCap(Paint.Cap.ROUND);
        Canvas tile=new Canvas(atlas);
        for(int i=0;i<10;i++){
            int x=i%5*CW,y=i/5*CH;
            source[i]=new Rect(x,y,x+CW,y+CH);
            tile.save();tile.translate(x+6*SCALE,y+6*SCALE);tile.scale(SCALE,SCALE);
            pen.setAlpha(25);pen.setStrokeWidth(7.9f);tile.drawPath(paths[i],pen);
            pen.setAlpha(42);pen.setStrokeWidth(5.5f);tile.drawPath(paths[i],pen);
            pen.setAlpha(255);pen.setStrokeWidth(3.95f);tile.drawPath(paths[i],pen);
            tile.restore();
        }
        // Keep alpha masks bilinear. Some software GLES drivers cannot mipmap ALPHA_8.
        atlas.prepareToDraw();
    }
    void draw(Canvas c,int pair,float x,float y,float scale,int color){
        filter.setColor(color);
        box.set(x-6*scale,y-6*scale,x+22*scale,y+36*scale);
        c.drawBitmap(atlas,source[(pair/10)%10],box,filter);
        box.offset(24.4f*scale,0);
        c.drawBitmap(atlas,source[pair%10],box,filter);
    }
}
