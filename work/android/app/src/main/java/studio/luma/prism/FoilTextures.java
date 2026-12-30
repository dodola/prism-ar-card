package studio.luma.prism;

import android.graphics.*;
import java.util.Random;

/** One immutable set of micro-engraving textures shared by previews and camera views. */
final class FoilTextures {
    private static final int W=384,H=608;
    private static volatile Sheet ready;
    private static boolean pending;
    private static final class Sheet {
        final Bitmap[] faces=new Bitmap[5];
        final Path[] facets=new Path[12];
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Random random=new Random(1956);
        Canvas sheet(int style){
            Bitmap b=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
            b.setDensity(Bitmap.DENSITY_NONE);faces[style]=b;
            p.reset();p.setAntiAlias(true);
            return new Canvas(b);
        }
        void iridescence(){
            Canvas c=sheet(1);
            p.setStrokeWidth(.8f);
            for(int i=-H;i<W+H;i+=6){
                p.setColor(0x28ecffff);c.drawLine(i,0,i-H*.64f,H,p);
                p.setColor(0x15052661);c.drawLine(i+1.55f,0,i+1.55f-H*.64f,H,p);
            }
            Path diamond=new Path();
            diamond.moveTo(0,-7);diamond.lineTo(5,0);diamond.lineTo(0,7);diamond.lineTo(-5,0);diamond.close();
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.1f);
            for(int j=0;j<20;j++)for(int i=0;i<9;i++){
                int x=21+i*48+(j%2)*24,y=19+j*32;
                float s=.2f+random.nextFloat()*.83f;
                p.setColor(random.nextBoolean()?0x57eaffff:0x67ffd9fc);
                int n=c.save();c.translate(x,y);c.scale(s,s);
                c.drawPath(diamond,p);c.restoreToCount(n);
            }
        }
        void facet(Canvas c,float x,float y,float a,float b,float u,float v){
            Path triangle=new Path();
            triangle.moveTo(x,y);triangle.lineTo(a,b);triangle.lineTo(u,v);triangle.close();
            int key=random.nextInt(facets.length);
            facets[key].addPath(triangle);
            p.setStyle(Paint.Style.FILL);
            int hue=key%4;
            p.setColor(hue==0?0xff242a7e:hue==1?0xff93ecff:hue==2?0xffa196ff:0xffd8ffff);
            p.setAlpha(random.nextInt(77)+18);
            c.drawPath(triangle,p);
            p.setStrokeWidth(.92f);p.setStyle(Paint.Style.STROKE);
            p.setColor(0x3bc7fcff);c.drawPath(triangle,p);
            if(random.nextInt(6)==0){
                p.setColor(0xb0e8ffff);p.setStrokeWidth(1.2f);c.drawLine(x,y,a,b,p);
            }
        }
        void crystal(){
            Canvas c=sheet(2);
            for(int i=0;i<facets.length;i++)facets[i]=new Path();
            int cols=11,rows=15;
            float[][] x=new float[rows][cols],y=new float[rows][cols];
            for(int i=0;i<rows;i++)for(int j=0;j<cols;j++){
                x[i][j]=j*44-28+(random.nextFloat()-.5f)*35;
                y[i][j]=i*48-32+(random.nextFloat()-.5f)*38;
            }
            for(int i=0;i<rows-1;i++)for(int j=0;j<cols-1;j++){
                int s=random.nextBoolean()?j:j+1,t=2*j+1-s;
                facet(c,x[i][s],y[i][s],x[i][t],y[i][t],x[i+1][t],y[i+1][t]);
                facet(c,x[i][s],y[i][s],x[i+1][t],y[i+1][t],x[i+1][s],y[i+1][s]);
            }
        }
        void nebula(){
            Canvas c=sheet(3);
            for(int i=0;i<4;i++){
                int color=i%2>0?0x00ba6bff:0x0032e8ff;
                p.setShader(new RadialGradient(37+i*108,514-i*144,184,0x74000000|color,color,Shader.TileMode.CLAMP));
                c.drawRect(0,0,W,H,p);
            }
            p.setShader(null);
            for(int i=0;i<290;i++){
                float x=random.nextFloat()*W;
                float y=i<94?random.nextFloat()*H:508-x*1.27f+(float)random.nextGaussian()*56;
                float z=random.nextFloat();
                p.setColor(i%3==0?0xff74faff:i%3==1?0xffd2c0ff:0xfff5fcff);
                p.setAlpha((int)(70+180*z));
                c.drawCircle(x,y,.55f+1.24f*z*z*z,p);
            }
        }
        private void rosette(Canvas c,float x,float y,float degrees){
            Path lobe=new Path();
            lobe.moveTo(0,-38);
            lobe.cubicTo(29,-204,-12,-212,0,-111);
            lobe.cubicTo(12,-212,-29,-204,0,-38);lobe.close();
            int n=c.save();c.translate(x,y);c.rotate(degrees);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.02f);
            for(int i=0;i<32;i++){
                p.setColor(i%3==1?0x86ffef9a:0x6fd59529);c.drawPath(lobe,p);c.rotate(4.5f);
            }
            p.setColor(0x9cffe9a0);
            for(int r:new int[]{42,49,54,58,151,155,170})c.drawCircle(0,0,r,p);
            c.restoreToCount(n);
        }
        void gold(){
            Canvas c=sheet(4);p.setStrokeWidth(1.10f);
            for(int i=-H;i<W+H;i+=3){
                p.setColor(random.nextBoolean()?0x35ffe98e:0x2c6c3811);p.setAlpha(12+random.nextInt(36));
                c.drawLine(i,0,i-H*.72f,H,p);
            }
            rosette(c,-14,-13,68);rosette(c,W+14,H+13,-112);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.2f);p.setColor(0xe4fff3a9);c.drawRoundRect(8,8,W-8,H-8,17,17,p);
            p.setStrokeWidth(1.5f);p.setColor(0xddac6922);c.drawRoundRect(11,11,W-11,H-11,15,15,p);
            p.setStrokeWidth(1.1f);p.setColor(0xcffff9cf);c.drawRoundRect(15,15,W-15,H-15,13,13,p);
            for(int i=0;i<120;i++){
                float x=random.nextFloat()*W,y=random.nextFloat()*H;
                float s=.34f+random.nextFloat()*2.4f;
                p.setStyle(Paint.Style.FILL);p.setColor(i%2==0?0x97ffce64:0xa1fff6ce);
                int n=c.save();c.translate(x,y);c.rotate(70*random.nextFloat());
                c.drawRect(-s,-s*.68f,s,s*.68f,p);c.restoreToCount(n);
            }
        }
    }

    static synchronized void prepare(){
        if(pending || ready!=null)return;
        pending=true;
        Thread build=new Thread(()->{
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            try{
                Sheet textures=new Sheet();
                textures.iridescence();textures.crystal();textures.nebula();textures.gold();
                for(int i=1;i<=4;i++)textures.faces[i].prepareToDraw();
                ready=textures;
            }catch(OutOfMemoryError|RuntimeException ignored){
                // The base film and point glints still work without the detailed engraving.
            }
        },"prism.foil");
        build.start();
    }
    static Bitmap get(int style){
        Sheet s=ready;return s==null?null:s.faces[style];
    }
    static void reflect(Canvas c,Paint p,int max,double time,float yaw,float pitch,float bank){
        Sheet s=ready;if(s==null)return;
        for(int i=0;i<s.facets.length;i++){
            double a=i*.523598776;
            double response=Math.sin(a+time*.74+yaw*3.6+pitch*Math.cos(a)*2.7+bank);
            if(response<.58)continue;
            float z=(float)((response-.58)/.42);
            p.setColor(i%2==0?0xffe6ffff:0xffd6bcff);p.setAlpha((int)(max*z*z));
            c.drawPath(s.facets[i],p);
        }
    }
}
