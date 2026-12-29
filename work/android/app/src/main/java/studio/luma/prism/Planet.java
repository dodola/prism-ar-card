package studio.luma.prism;

import android.content.res.AssetManager;
import android.graphics.*;
import java.io.*;
import org.json.*;

/** Orthographic sphere. The land and graticule rotate together under a fixed key light. */
final class Planet {
    private static final int N=360, M=1440, L=M/2;
    private final int[] tex=new int[M*L],uv=new int[N*N],pixels=new int[N*N];
    private final int[] ocean=new int[N*N],ground=new int[N*N];
    private final Bitmap frame=Bitmap.createBitmap(N,N,Bitmap.Config.ARGB_8888);
    private final Paint filter=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final RectF dst=new RectF();
    private int old=-1;
    static int rgb(int r,int g,int b){return 0xff000000|(Math.min(255,r)<<16)|(Math.min(255,g)<<8)|Math.min(b,255);}
    Planet(AssetManager assets)throws Exception{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(InputStream in=assets.open("land.json")){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))>0)bytes.write(buf,0,n);
        }
        JSONArray features=new JSONObject(bytes.toString("UTF-8")).getJSONArray("features");
        Bitmap map=Bitmap.createBitmap(M,L,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(map);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setStrokeJoin(Paint.Join.ROUND);
        Path coast=new Path();coast.setFillType(Path.FillType.EVEN_ODD);
        for(int i=0;i<features.length();i++){
            JSONObject geometry=features.getJSONObject(i).getJSONObject("geometry");
            JSONArray list=geometry.getJSONArray("coordinates");
            if(geometry.getString("type").equals("Polygon"))polygon(coast,list);
            else for(int j=0;j<list.length();j++)polygon(coast,list.getJSONArray(j));
        }
        c.drawColor(Color.BLACK);
        p.setColor(0xff007a00);c.drawPath(coast,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(6f);p.setColor(0x540000ff);c.drawPath(coast,p);
        p.setStrokeWidth(2.25f);p.setColor(0xffff7a89);c.drawPath(coast,p);
        p.setStrokeWidth(1.35f);p.setColor(0xb0000085);
        for(int i=0;i<M;i+=60)c.drawLine(i,0,i,L,p);
        for(int i=0;i<L;i+=60)c.drawLine(0,i,M,i,p);
        map.getPixels(tex,0,M,0,0,M,L);map.recycle();
        for(int i=0;i<tex.length;i++){
            int cc=tex[i],edge=(cc>>16)&255,grid=cc&255;
            int land=(cc>>8)&255;
            int dot=(i%8<2 && (i/M)%8<2 && land>48)?17:0;
            int light=Math.min(158,(edge*5/10)+(grid*4/10)+dot);
            tex[i]=light*0x010101|(land>42?0x01000000:0);
        }
        double pitch=Math.toRadians(18),tilt=Math.toRadians(-17);
        for(int j=0;j<N;j++)for(int i=0;i<N;i++){
            int idx=j*N+i;
            double u=(i+.5)*2/N-1,v=1-(j+.5)*2/N,r=u*u+v*v;
            if(r>1){uv[idx]=-1;continue;}
            double z=Math.sqrt(1-r);
            double x=u*Math.cos(tilt)-v*Math.sin(tilt),y=u*Math.sin(tilt)+v*Math.cos(tilt);
            double lon=Math.atan2(x,z*Math.cos(pitch)-y*Math.sin(pitch));
            double lat=Math.asin(y*Math.cos(pitch)+z*Math.sin(pitch));
            int tx=(int)(M*(1+lon/Math.PI)*.5),ty=(int)(L*(.5-lat/Math.PI));
            uv[idx]=Math.min(L-1,ty)*M+Math.min(tx,M-1);
            double key=Math.max(0,.46*z+.66*v-.46*u);
            double rim=Math.pow(1-z,3);
            int a=(int)(key*34+rim*75),b=(int)(key*41+rim*38);
            ocean[idx]=rgb(12+a,30+a,54+(int)(key*32+rim*45));
            ground[idx]=rgb(48+b,86+(int)(key*49+rim*26),107+(int)(key*32+rim*23));
        }
    }
    private static void polygon(Path path,JSONArray list)throws JSONException{
        for(int j=0;j<list.length();j++){
            JSONArray ring=list.getJSONArray(j);
            for(int i=0;i<ring.length();i++){
                JSONArray point=ring.getJSONArray(i);
                float x=(float)((point.getDouble(0)+180)*M/360),y=(float)((90-point.getDouble(1))*L/180);
                if(i==0)path.moveTo(x,y);else path.lineTo(x,y);
            }
            path.close();
        }
    }
    void draw(Canvas c,float x,float y,float r,long elapsed){
        int shift=(int)((elapsed%42000L)*M/42000L+35*4)%M;
        if(shift!=old){
            old=shift;
            for(int i=0;i<pixels.length;i++){
                int loc=uv[i];if(loc<0)continue;
                int a=tex[loc+shift-((loc%M+shift>=M)?M:0)];
                int base=(a>>>24)>0?ground[i]:ocean[i];
                int s=a&255;
                pixels[i]=rgb(((base>>16)&255)+s,((base>>8)&255)+s,(base&255)+s);
            }
            frame.setPixels(pixels,0,N,0,0,N,N);
        }
        dst.set(x-r,y-r,x+r,y+r);
        c.drawBitmap(frame,null,dst,filter);
    }
}
