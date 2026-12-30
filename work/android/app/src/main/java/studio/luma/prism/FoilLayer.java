package studio.luma.prism;

import android.content.Context;
import android.graphics.*;
import java.util.Random;

/**
 * Reflections on the physical card plane. The silhouette always follows the current
 * homography. Only the lighting normal is damped to hide subpixel tracking noise.
 * No bitmap readbacks, framebuffer copies, new paints or offscreen layers per frame.
 */
final class FoilLayer {
    private static final int W=384,H=608;
    private static final float[] RECT={0,0,W,0,W,H,0,H};
    private static final int[] LIGHT={0,0xffcefaff,0xffe1faff,0xffb2fbff,0xffffdc78};
    private static final RectF EXTENT=new RectF(0,0,W,H);
    private final RectF rim=new RectF(3,3,W-3,H-3);
    private final Matrix warp=new Matrix();
    private final Path clip=new Path(),star=new Path();
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Shader[] films=new Shader[5],halos=new Shader[5];
    private final float[] dust=new float[148*3],micro=new float[148*2];
    private final float[] sparks=new float[19*4];
    private final Shader shine,edge;
    private float yaw,pitch,roll,flatten,amount;
    private long previous;
    private int lastStyle;

    private static LinearGradient strip(int[] color,float[] position){
        return new LinearGradient(-400,0,400,0,color,position,Shader.TileMode.MIRROR);
    }
    FoilLayer(Context context){
        clip.addRoundRect(1,1,W-1,H-1,21,21,Path.Direction.CW);
        star.moveTo(0,-1);star.quadTo(.06f,-.1f,.77f,0);
        star.quadTo(.06f,.1f,0,1);star.quadTo(-.06f,.1f,-.77f,0);
        star.quadTo(-.06f,-.1f,0,-1);star.close();
        films[1]=strip(new int[]{
            0x548355ee,0x63097eee,0x7711dbff,0x823dffd2,0x61afff97,
            0x79ffed86,0x85ff8e7a,0x85fc6ff7,0x82966bff,0x67159dff,0x725effed},
            new float[]{0,.11f,.20f,.30f,.37f,.45f,.52f,.61f,.73f,.86f,1});
        films[2]=strip(new int[]{
            0x64072b54,0x762f99ee,0x58769dfe,0x8ddafaff,0x9990f6ff,0x775c79dc,0x7424225a},
            new float[]{0,.21f,.31f,.46f,.53f,.70f,1});
        films[3]=strip(new int[]{
            0x8312153c,0x7b302e96,0x73462ca8,0x7e311765,0x8d124687,0x7213325b},
            new float[]{0,.24f,.47f,.64f,.86f,1});
        films[4]=strip(new int[]{
            0x68412508,0x8bce7c12,0x9edeb056,0x9df5ad28,0xc7fff1a9,0xbaffa42b,0x796e390d,0x88db8a21,0x9affcb65},
            new float[]{0,.18f,.27f,.38f,.48f,.54f,.74f,.86f,1});
        shine=new LinearGradient(-170,0,170,0,new int[]{
            0x00edfeff,0x29ecfaff,0x31efffff,0x0cffffff,0x6cffffff,0xafffffff,0x4dffffff,
            0x0dfeffff,0x59ffffff,0x13fffffc,0x00fffef3},
            new float[]{0,.12f,.18f,.23f,.45f,.485f,.507f,.67f,.71f,.745f,1},
            Shader.TileMode.CLAMP);
        edge=new LinearGradient(0,0,208,384,new int[]{0xdfffffff,0x54c2d6f7,0x09ffffff,0xe8ffffff,0x4597dfff},
            new float[]{0,.16f,.39f,.68f,1},Shader.TileMode.MIRROR);
        for(int i=1;i<=4;i++){
            int c=LIGHT[i]&0xffffff;
            halos[i]=new RadialGradient(0,0,1,new int[]{0xffffffff,0xab000000|c,0x34000000|c,c},
                new float[]{0,.13f,.4f,1},Shader.TileMode.CLAMP);
        }
        Random random=new Random(41770);
        for(int i=0;i<dust.length;i+=3){
            dust[i]=9+random.nextFloat()*(W-18);dust[i+1]=8+random.nextFloat()*(H-16);
            dust[i+2]=random.nextFloat()*6.283f;
        }
        for(int i=0;i<sparks.length;i+=4){
            int n=i/4;float x=(n%4+.17f+.65f*random.nextFloat())*W/4,
                y=(n/4+.18f+.66f*random.nextFloat())*H/5;
            // Leave room for the focal illustration and central lettering.
            if(x>W*.30f && x<W*.70f && y>H*.28f && y<H*.67f)x=x<W/2 ? x*.43f : W-(W-x)*.47f;
            sparks[i]=x;sparks[i+1]=y;sparks[i+2]=random.nextFloat()*6.283f;
            sparks[i+3]=9+random.nextFloat()*14;
        }
        FoilTextures.prepare();
    }
    private static float distance(float[] corners,int a,int b){
        float x=corners[a]-corners[b],y=corners[a+1]-corners[b+1];return (float)Math.sqrt(x*x+y*y);
    }
    private static float clamp(float f,float lo,float hi){return Math.min(hi,Math.max(lo,f));}
    private int opacity(float alpha){return Math.min(255,Math.max(0,(int)(alpha*amount+.5f)));}
    private boolean project(float[] q,long now,int style){
        if(q==null||q.length<8)return false;
        for(int i=0;i<8;i++)if(!Float.isFinite(q[i])||Math.abs(q[i])>1e5f)return false;
        float sign=0;
        for(int i=0;i<8;i+=2){
            int j=(i+2)%8,k=(i+4)%8;
            float det=(q[j]-q[i])*(q[k+1]-q[i+1])-(q[k]-q[i])*(q[j+1]-q[i+1]);
            if(Math.abs(det)<60 || det*sign<0)return false;
            sign=det;
        }
        float top=distance(q,0,2),bottom=distance(q,6,4),left=distance(q,0,6),right=distance(q,2,4);
        if(Math.min(Math.min(top,bottom),Math.min(left,right))<5 || !warp.setPolyToPoly(RECT,0,q,0,4))return false;
        float t=(previous==0||style!=lastStyle||now-previous>280||now<previous)?1:
            1-(float)Math.exp(-(now-previous)/54f);
        previous=now;lastStyle=style;
        // Opposite-edge ratios estimate the change of surface normal independently of zoom.
        float x=clamp((right-left)*6.7f/(right+left),-1,1);
        float y=clamp((top-bottom)*5.6f/(top+bottom),-1,1);
        float bank=(q[3]-q[1]+q[5]-q[7])/(top+bottom);
        yaw+=(x-yaw)*t;pitch+=(y-pitch)*t;roll+=(bank-roll)*t;
        flatten=clamp((left+right)*W/((top+bottom)*H),.42f,1.90f);
        return true;
    }

    /** cardXY and the destination canvas are in the same sensor coordinates. */
    void draw(Canvas c,float[] cardXY,int style,long now,float intensity){
        if(c==null||style<1||style>4||!(intensity>0)||!project(cardXY,now,style))return;
        amount=Math.min(1,intensity);
        double time=now*.001;
        float phase=(float)Math.sin(time*.73),wander=(float)Math.sin(time*.47+.6);
        float position=148*yaw+95*pitch+118*roll+104*phase+34*wander;
        float angle=31+13*roll-9*yaw+6*floatSin(time*.39);
        float dx=(float)Math.cos(Math.toRadians(angle)),dy=(float)Math.sin(Math.toRadians(angle));
        int save=c.save();
        try{
            c.concat(warp);
            if(!c.clipPath(clip))return;
            ink.setStyle(Paint.Style.FILL);
            int s=c.save();
            c.translate(W*.5f,H*.5f);c.rotate(angle);
            c.translate(position*.90f,0);
            ink.setColor(Color.WHITE);ink.setShader(films[style]);
            ink.setAlpha(opacity(style==4?225:style==1?200:178));
            c.drawRect(-1000,-560,1000,560,ink);
            ink.setShader(null);c.restoreToCount(s);
            Bitmap texture=FoilTextures.get(style);
            if(texture!=null){
                ink.setAlpha(opacity(248));c.drawBitmap(texture,null,EXTENT,ink);
            }
            if(style==3)orbits(c,time);
            if(style==2)FoilTextures.reflect(c,ink,opacity(117),time,yaw,pitch,roll);
            float center=clamp(position*1.46f,-343,343);
            s=c.save();c.translate(W*.5f,H*.5f);c.rotate(angle);c.translate(center,0);
            ink.setStyle(Paint.Style.FILL);ink.setColor(Color.WHITE);
            ink.setShader(shine);ink.setAlpha(opacity(style==3?67:style==4?165:180));
            c.drawRect(-170,-450,170,450,ink);
            ink.setShader(null);c.restoreToCount(s);
            ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(3.1f);ink.setShader(edge);
            ink.setAlpha(opacity(232));c.drawRoundRect(rim,19,19,ink);ink.setShader(null);
            ink.setStyle(Paint.Style.FILL);
            glitter(c,style,time,center,dx,dy);
        }finally{
            ink.setShader(null);ink.setStyle(Paint.Style.FILL);
            c.restoreToCount(save);
        }
    }
    private static float floatSin(double a){return (float)Math.sin(a);}
    private void orbits(Canvas c,double time){
        int save=c.save();
        c.translate(W*.5f+yaw*15,H*.5f-pitch*17);c.rotate(-28+7*roll);
        for(int i=0;i<3;++i){
            float a=233-22*i,b=93+59*i;
            float angle=(float)((time*(i==1?-25:19)+93+i*107)%360);
            ink.setStyle(Paint.Style.STROKE);ink.setColor(i==1?0xffb0aaff:0xff8ceeff);
            ink.setStrokeWidth(1.5f);ink.setAlpha(opacity(116));c.drawOval(-a,-b,a,b,ink);
            ink.setColor(0xffdfffff);ink.setAlpha(opacity(224));ink.setStrokeWidth(2);
            c.drawArc(-a,-b,a,b,angle,i==1?33:-33,false,ink);
            float x=a*(float)Math.cos(Math.toRadians(angle)),y=b*floatSin(Math.toRadians(angle));
            ink.setStyle(Paint.Style.FILL);
            shineAt(c,3,x,y,17,1);
            c.rotate(38);
        }
        c.restoreToCount(save);
    }
    private void glitter(Canvas c,int style,double time,float center,float dx,float dy){
        int count=0;
        for(int i=0;i<dust.length;i+=3){
            float x=dust[i],y=dust[i+1];
            float distance=Math.abs(dx*(x-W/2)+dy*(y-H/2)-center);
            float pulse=floatSin(time*1.96+dust[i+2]+yaw*2.8+pitch);
            if(pulse<.79f && (distance>59||pulse<-.12f))continue;
            micro[count++]=x;micro[count++]=y;
        }
        ink.setColor(LIGHT[style]);ink.setStrokeWidth(style==2?2.5f:1.75f);
        ink.setAlpha(opacity(style==2?231:182));
        if(count>0)c.drawPoints(micro,0,count,ink);
        for(int i=0;i<sparks.length;i+=4){
            float x=sparks[i],y=sparks[i+1];
            float d=Math.abs(dx*(x-W/2)+dy*(y-H/2)-center);
            float r=sparks[i+2];
            float sweep=Math.max(0,1-d/122);
            float wave=.5f+.5f*floatSin(time*(1.06+r*.12)+r*5+yaw*2.5+pitch*2.3);
            float level=clamp(sweep*sweep*.8f+wave*wave*wave*.86f,0,1);
            if(level<.23f)continue;
            shineAt(c,style,x,y,sparks[i+3]*(.62f+.67f*level),level);
        }
    }
    private void shineAt(Canvas c,int style,float x,float y,float radius,float level){
        int save=c.save();c.translate(x,y);c.scale(radius*flatten,radius);c.rotate(-12+17*roll);
        ink.setColor(0xffffffff);ink.setShader(halos[style]);ink.setAlpha(opacity(213*level));
        c.drawCircle(0,0,1,ink);ink.setShader(null);
        ink.setAlpha(opacity(360*level));c.drawPath(star,ink);
        if(level>.68f){
            c.scale(.47f,.47f);c.rotate(45);
            ink.setColor(LIGHT[style]);ink.setAlpha(opacity(230*level));c.drawPath(star,ink);
        }
        c.restoreToCount(save);
    }
}
