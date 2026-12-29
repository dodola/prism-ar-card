package studio.luma.prism;
import android.graphics.*;
import android.graphics.drawable.Drawable;
final class Symbol extends Drawable{
    final String key;
    final int size;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    Symbol(String s,int col,int px){
        key=s;size=px;p.setColor(col);p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.85f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        setBounds(0,0,px,px);
    }
    private void trace(Canvas c,float... xy){
        Path f=new Path();f.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)f.lineTo(xy[i],xy[i+1]);
        c.drawPath(f,p);
    }
    public void draw(Canvas c){
        c.save();Rect r=getBounds();c.translate(r.left,r.top);c.scale(r.width()/24f,r.height()/24f);
        switch(key){
            case "prism":
                p.setColor(0xffb7eaff);trace(c,9,5,20,3,22,5,22,19,20,21,9,19);
                p.setColor(0xffffffff);p.setStrokeWidth(3);trace(c,6,5,2,5,2,19,6,19);
                p.setColor(0xffffbd5f);p.setStrokeWidth(1.65f);trace(c,7,12,10,12,12,9,15,15,17,12,19,12);
                p.setStrokeWidth(1.85f);break;
            case "camera":
                trace(c,4,7,7,7,9,4,15,4,17,7,20,7,22,9,22,19,20,21,4,21,2,19,2,9,4,7);
                c.drawCircle(12,13,4,p);break;
            case "eye":
                Path eye=new Path();eye.moveTo(2,12);eye.cubicTo(7,2,17,2,22,12);eye.cubicTo(17,22,7,22,2,12);c.drawPath(eye,p);
                c.drawCircle(12,12,3,p);break;
            case "pause":
                p.setStrokeWidth(3);trace(c,8,5,8,19);trace(c,16,5,16,19);break;
            case "play":
                p.setStyle(Paint.Style.FILL);trace(c,6,3,20,12,6,21,6,3);break;
            case "clear":
                trace(c,4,3,4,9,10,9);
                c.drawArc(4,4,20,20,-153,297,false,p);break;
            case "back":
                trace(c,11,5,4,12,11,19);trace(c,4,12,21,12);break;
            case "hide":
                trace(c,4,9,4,4,9,4);trace(c,15,4,20,4,20,9);trace(c,20,15,20,20,15,20);trace(c,9,20,4,20,4,15);break;
            case "info":
                c.drawCircle(12,12,9,p);trace(c,12,11,12,16);trace(c,12,7.5f,12,7.7f);break;
        }
        c.restore();
    }
    public int getIntrinsicHeight(){return size;}
    public int getIntrinsicWidth(){return size;}
    public void setAlpha(int a){p.setAlpha(a);}
    public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
