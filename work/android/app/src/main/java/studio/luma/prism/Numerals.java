package studio.luma.prism;
import android.graphics.*;

/** Geometric display figures on a 16 x 30 unit centreline, optically corrected. */
final class Numerals {
    private final Path[] paths=new Path[10];
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    Numerals(){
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
    }
    void draw(Canvas c,int pair,float x,float y,float scale,int color){
        c.save();c.translate(x,y);c.scale(scale,scale);
        for(int i=0;i<2;i++){
            Path d=paths[(i==0?pair/10:pair)%10];
            pen.setColor(color);pen.setAlpha(25);pen.setStrokeWidth(7.9f);c.drawPath(d,pen);
            pen.setAlpha(42);pen.setStrokeWidth(5.5f);c.drawPath(d,pen);
            pen.setAlpha(255);pen.setStrokeWidth(3.95f);c.drawPath(d,pen);
            c.translate(24.4f,0);
        }
        c.restore();
    }
}
