package studio.luma.prism;

import android.graphics.*;
import java.util.Random;

/** A material changes the backplate, edge light, accent pigment and globe together. */
final class VisualLook {
    static final int CLASSIC=0, AURORA=1, AMBER=2, ICE=3;
    final int id,white,bright,secondary,accent,ambient,shade;
    final ColorFilter sphere;
    final Shader sweep;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Shader glint;
    private static final Shader.TileMode CLAMP=Shader.TileMode.CLAMP;

    static int alpha(int color,int value){ return color&0xffffff|value<<24; }

    VisualLook(int index){
        id=index;
        switch(index){
            case AURORA:
                white=0xfffffbff;bright=0xffecdeff;secondary=0xffccb5ff;
                accent=0xff54fad7;ambient=0xffbb76ff;shade=0xff160e2d;
                sphere=new ColorMatrixColorFilter(new float[]{
                    .55f,.17f,.18f,0,13, -.23f,.81f,.30f,0,-15,
                    .15f,.21f,.96f,0,26, 0,0,0,1,0});
                break;
            case AMBER:
                white=0xffffebbb;bright=0xffffd889;secondary=0xfffabb6b;
                accent=0xffffad36;ambient=0xffff8731;shade=0xff251305;
                sphere=new ColorMatrixColorFilter(new float[]{
                    .30f,1.02f,.18f,0,3, .2f,.63f,.12f,0,-12,
                    .1f,.32f,.06f,0,-17, 0,0,0,1,0});
                break;
            case ICE:
                white=0xfffcffff;bright=0xffdffbff;secondary=0xffb7eeff;
                accent=0xff7fe8ff;ambient=0xff4ebdff;shade=0xff062338;
                sphere=new ColorMatrixColorFilter(new float[]{
                    .95f,.18f,.06f,0,1, .17f,1.02f,.1f,0,8, .05f,.17f,1,0,16, 0,0,0,1,0});
                break;
            default:
                white=0xfffffdf5;bright=0xffe3f5ff;secondary=0xffabceea;
                accent=0xffffc45d;ambient=0xff72c4fb;shade=0xff0b2136;sphere=null;
        }
        sweep=new LinearGradient(-26,0,0,0,alpha(ambient,0),alpha(bright,153),CLAMP);
        if(index==AMBER){
            glint=new LinearGradient(0,-8,0,0,alpha(ambient,0),alpha(ambient,36),CLAMP);
        }else{
            int color=index==ICE?0xffc4faff:0xff23ffd4;
            glint=new LinearGradient(-30,0,20,0,new int[]{alpha(color,0),alpha(color,22),
                    alpha(bright,5),alpha(bright,17),alpha(color,0)},new float[]{0,.51f,.52f,.67f,1},CLAMP);
        }
    }
    private void wash(Canvas c,float x,float y,float radius,int color){
        p.setShader(new RadialGradient(x,y,radius,color,alpha(color,0),CLAMP));
        c.drawCircle(x,y,radius,p);p.setShader(null);
    }

    /** Rendered only when a new look is selected. */
    void plate(Canvas c){
        int[] face,band,rim;
        if(id==AURORA){
            face=new int[]{0xe5140e35,0xd42e164f,0xda1c153a,0xdd0b2940};
            band=new int[]{0xff100c27,0xff534784,0xff35265e,0xff15102f};
            rim=new int[]{0xff7ffbdc,0xffa568fe,0xffffa1f9,0xff8464ff,0xff62fff1};
        }else if(id==AMBER){
            face=new int[]{0xe4201106,0xdf301806,0xe92c190c,0xe40f0b07};
            band=new int[]{0xff2e1607,0xff6c3c13,0xff50280d,0xff271303};
            rim=new int[]{0xffea872c,0xffffd87e,0xffa96b25,0xffffbe48,0xffffe09e};
        }else{
            face=new int[]{0xb10b3552,0x9a114664,0xa5052840,0xb0074a65};
            band=new int[]{0xff063451,0xff327698,0xff225471,0xff0e334a};
            rim=new int[]{0xffeaffff,0xff55bcff,0xffbfeeff,0xff75e8ff,0xfff3ffff};
        }
        Path body=new Path();
        body.addRoundRect(-17.8f,-68.5f,202,68.5f,8,8,Path.Direction.CW);
        c.save();c.clipPath(body);
        p.setStyle(Paint.Style.FILL);p.setColor(0xffffffff);
        p.setShader(new LinearGradient(17,-67,192,67,face,null,CLAMP));c.drawPath(body,p);p.setShader(null);
        if(id==AURORA){
            wash(c,51,70,105,0x666c26e1);wash(c,185,-53,61,0x4661ffe5);
            wash(c,170,68,83,0x4dea6cdc);
            // The same curve at different phase offsets makes a soft auroral curtain.
            Path strip=new Path();
            p.setStyle(Paint.Style.STROKE);
            p.setShader(new LinearGradient(26,-50,188,-36,
                    new int[]{0x00122577,0x55e25bcf,0x656927ff,0x72943bff,0x6c50ffdc},null,CLAMP));
            for(int j=0;j<32;j++){
                float offset=j*.82f;strip.rewind();strip.moveTo(14,53-offset);
                strip.cubicTo(46,18-offset,75,65-offset,115,11-offset*1.65f);
                strip.cubicTo(146,-37-offset,174,8-offset,209,-46-offset*1.45f);
                p.setStrokeWidth(j==0?.7f:1.2f);p.setAlpha(j==0?155:Math.max(0,87-j*3));
                c.drawPath(strip,p);
            }
            p.setShader(null);p.setStyle(Paint.Style.FILL);
            Random stars=new Random(602);
            for(int i=0;i<124;i++){
                p.setColor(alpha(bright,30+stars.nextInt(109)));
                c.drawCircle(16+stars.nextFloat()*183,-68+stars.nextFloat()*136,.12f+stars.nextFloat()*.23f,p);
            }
        }else if(id==AMBER){
            wash(c,118,-40,103,0x28ff9f26);wash(c,170,43,73,0x22ff681a);
            p.setColor(0x25ffb044);p.setStrokeWidth(.24f);
            for(int x=14;x<201;x+=12)c.drawLine(x,-67,x,67,p);
            p.setStrokeWidth(.3f);
            for(float y=-66;y<=67;y+=1.7f)c.drawLine(14,y,200,y,p);
            p.setColor(0x85ffaa32);
            for(int i=0;i<11;i++)c.drawLine(185-i*2.1f,-62,182-i*2.1f,-65,p);
        }else{
            wash(c,12,-70,104,0x4880d2ff);wash(c,213,67,98,0x2c53fff3);
            int[] glass={0x12aff6ff,0x04cde9ff,0x2fc1fdff,0x08108ac5,0x195fdcff,0x02ffffff};
            p.setShader(new LinearGradient(40,-62,152,32,glass,new float[]{0,.31f,.5f,.503f,.68f,1},CLAMP));
            c.drawPath(body,p);p.setShader(null);
            Path facet=new Path();
            for(int i=0;i<4;i++){
                float x=59+i*43;
                facet.rewind();facet.moveTo(x,-70);facet.lineTo(x+(i%2==0?7:16),-70);facet.lineTo(x-81,69);facet.lineTo(x-84,69);facet.close();
                p.setColor(i%2==0?0x12ffffff:0x0b9fdbff);c.drawPath(facet,p);
            }
            p.setColor(0xbce5ffff);p.setStrokeWidth(.52f);
            c.drawLine(161,-66,182,-66,p);c.drawLine(80,65,113,65,p);
        }
        p.setStyle(Paint.Style.FILL);p.setColor(Color.WHITE);
        p.setShader(new LinearGradient(-17.8f,0,17,0,band,new float[]{0,.06f,.45f,1},CLAMP));
        c.drawRect(-18,-69,17.25f,69,p);p.setShader(null);
        wash(c,3,0,55,alpha(ambient,46));c.restore();
        p.setShader(new LinearGradient(-17,-67,192,67,rim,null,CLAMP));p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(.98f);p.setColor(Color.WHITE);c.drawPath(body,p);
        p.setStrokeWidth(.3f);c.drawRoundRect(-16.15f,-66.85f,200.35f,66.85f,6.5f,6.5f,p);
        p.setShader(null);p.setStyle(Paint.Style.FILL);
    }
    void shimmer(Canvas c,long now){
        if(id==CLASSIC)return;
        c.save();c.clipRect(16,-65,198,65);
        if(id==AMBER){
            c.translate(0,-66+140*(now%6300L)/6300f);
            p.setShader(glint);c.drawRect(16,-8,198,0,p);
        }else{
            float u=(now%(id==ICE?6700L:9800L))/(id==ICE?6700f:9800f);
            c.translate(-66+339*u,0);c.rotate(id==ICE?31:44);
            p.setShader(glint);c.drawRect(-30,-199,20,199,p);
        }
        p.setShader(null);c.restore();
    }
}
