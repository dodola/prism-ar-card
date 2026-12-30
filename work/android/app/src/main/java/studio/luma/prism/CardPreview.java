package studio.luma.prism;
import android.content.Context;
import android.graphics.*;
import java.io.*;

/** A neutral preview desk with the selected reference, evaluated by the camera tracker. */
final class CardPreview {
    static Engine.Frame load(Context app,CardStore.Face face,boolean gear)throws Exception{
        long engine=Engine.open();
        if(engine==0)throw new IOException("engine");
        try{
            Bitmap bitmap;
            if(face==null){
                try(InputStream s=app.getAssets().open(gear?"bench.jpg":"studio.png")){
                    BitmapFactory.Options op=new BitmapFactory.Options();
                    op.inPreferredConfig=Bitmap.Config.ARGB_8888;op.inMutable=true;
                    bitmap=BitmapFactory.decodeStream(s,null,op);
                }
            }else{
                Bitmap reference=face.load(app);
                if(reference==null)throw new IOException("template");
                if(Engine.add(engine,reference,1)<=0)throw new IOException("features");
                bitmap=desk(reference);reference.recycle();
            }
            Engine.Frame f=new Engine.Frame(bitmap);
            f.state=Engine.sample(engine,bitmap,26.25/36*bitmap.getWidth(),f.v);
            android.util.Log.i("Prism","Preview state="+f.state);
            return f;
        }finally{Engine.close(engine);}
    }
    private static Bitmap desk(Bitmap ref){
        int w=2160,h=1080;
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(b);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        p.setShader(new RadialGradient(780,130,1600,new int[]{0xff7d91a1,0xff435a70,0xff1c2c3d},new float[]{0,.58f,1},Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,p);p.setShader(null);
        float aspect=(float)ref.getWidth()/ref.getHeight(),scale=Math.min(662,1570/(aspect+1.48f));
        float left=w/2f-scale*(aspect+1.40f)/2;
        float x1=left+aspect*scale,y=535;
        c.save();c.rotate(-5.2f,w/2f,h/2f);
        for(int i=-3;i<24;i++){
            float x=110*i;p.setColor(i%5==0?0x2ae7f4ff:0x1ae7f4ff);p.setStrokeWidth(i%5==0?1.8f:1.1f);
            c.drawLine(x,-300,x,1500,p);c.drawLine(-300,x,2500,x,p);
        }
        for(int i=0;i<22;i++)for(int j=0;j<12;j++){
            float x=110*i,v=j*110;
            p.setColor(0x52c3d6e4);c.drawLine(x-7,v,x+7,v,p);c.drawLine(x,v-7,x,v+7,p);
            p.setColor(0x5530475b);c.drawCircle(x,v,2,p);
        }
        RectF rect=new RectF(left,y-scale/2,x1,y+scale/2);
        float radius=Math.min(rect.width(),rect.height())*.052f;
        p.setColor(0xff121e29);p.setShadowLayer(29,3,21,0x9606101b);c.drawRoundRect(rect,radius,radius,p);p.clearShadowLayer();
        p.setColor(0xff233340);c.drawRoundRect(left,rect.top+5,x1,rect.bottom+5,radius,radius,p);
        Path path=new Path();path.addRoundRect(rect,radius,radius,Path.Direction.CW);c.clipPath(path);
        p.setColor(Color.WHITE);c.drawBitmap(ref,null,rect,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);p.setColor(0x68ffffff);c.drawPath(path,p);
        c.restore();
        return b;
    }
}
