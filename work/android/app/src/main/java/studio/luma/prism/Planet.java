package studio.luma.prism;

import android.content.res.AssetManager;
import android.graphics.*;
import android.os.SystemClock;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;

/** Orthographic sphere. The land and graticule rotate together under a fixed key light. */
final class Planet implements Runnable {
    private static final int N=360, M=1440, L=M/2;
    // A second longitude wrap enables contiguous lookups across the meridian.
    private final short[] tex=new short[2*M*L];
    private final int[] uv=new int[N*N],pixels=new int[N*N];
    private final int[] start=new int[N],stop=new int[N];
    private final int[] ocean=new int[N*N],ground=new int[N*N];
    private final Bitmap[] frames=new Bitmap[3];
    private static final Executor worker=new ThreadPoolExecutor(0,1,5,TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),task->new Thread(()->{
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                task.run();
            },"Prism.orbit"));
    private final AtomicBoolean busy=new AtomicBoolean();
    private volatile int front,old=-1;
    private int request;
    private final Paint filter=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final RectF dst=new RectF();
    // Ten-bit lanes leave room for the coast and grid intensities before saturation.
    private static int rgb(int r,int g,int b){return (r<<20)|(g<<10)|b;}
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
        int[] row=new int[M];
        for(int y=0;y<L;y++){
            map.getPixels(row,0,M,0,y,M,1);
            int offset=y*2*M;
            for(int x=0;x<M;x++){
                int cc=row[x],edge=(cc>>16)&255,grid=cc&255,land=(cc>>8)&255;
                int dot=(x%8<2&&y%8<2&&land>48)?17:0;
                int light=Math.min(158,(edge*5/10)+(grid*4/10)+dot);
                tex[offset+x]=(short)(light|(land>42?256:0));
            }
            System.arraycopy(tex,offset,tex,offset+M,M);
        }
        map.recycle();
        double pitch=Math.toRadians(18),tilt=Math.toRadians(-17);
        double ct=Math.cos(tilt),st=Math.sin(tilt),cp=Math.cos(pitch),sp=Math.sin(pitch);
        for(int j=0;j<N;j++)for(int i=0;i<N;i++){
            int idx=j*N+i;
            double u=(i+.5)*2/N-1,v=1-(j+.5)*2/N,r=u*u+v*v;
            if(r>1)continue;
            if(stop[j]==0)start[j]=idx;
            stop[j]=idx+1;
            double z=Math.sqrt(1-r);
            double x=u*ct-v*st,y=u*st+v*ct;
            double lon=Math.atan2(x,z*cp-y*sp);
            double lat=Math.asin(y*cp+z*sp);
            int tx=(int)(M*(1+lon/Math.PI)*.5),ty=(int)(L*(.5-lat/Math.PI));
            uv[idx]=Math.min(L-1,ty)*2*M+Math.min(tx,M-1);
            double key=Math.max(0,.46*z+.66*v-.46*u);
            double rim=(1-z)*(1-z)*(1-z);
            int a=(int)(key*34+rim*75),b=(int)(key*41+rim*38);
            ocean[idx]=rgb(12+a,30+a,54+(int)(key*32+rim*45));
            ground[idx]=rgb(48+b,86+(int)(key*49+rim*26),107+(int)(key*32+rim*23));
        }
        for(int i=0;i<frames.length;i++)frames[i]=Bitmap.createBitmap(N,N,Bitmap.Config.ARGB_8888);
        request=rotation(SystemClock.elapsedRealtime());run();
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
    private static int rotation(long elapsed){return (int)((elapsed%42000L)*M/42000L+35*4)%M;}
    @Override public void run(){
        try{
            int shift=request,back=(front+1)%frames.length;
            for(int y=0;y<N;y++)for(int i=start[y],end=stop[y];i<end;i++){
                int a=tex[uv[i]+shift];
                int light=(a>255?ground[i]:ocean[i])+(a&255)*0x100401;
                // Saturate the three nine-bit intensity values independently.
                light|=((light&0x10040100)>>>8)*255;
                pixels[i]=0xff000000|((light>>>4)&0xff0000)|((light>>>2)&0xff00)|(light&255);
            }
            frames[back].setPixels(pixels,0,N,0,0,N,N);
            frames[back].prepareToDraw();
            front=back;old=shift;
        }finally{busy.set(false);}
    }
    void draw(Canvas c,float x,float y,float r,long elapsed,ColorFilter theme){
        int shift=rotation(elapsed);
        if(shift!=old&&busy.compareAndSet(false,true)){
            request=shift;worker.execute(this);
        }
        dst.set(x-r,y-r,x+r,y+r);
        filter.setColorFilter(theme);
        c.drawBitmap(frames[front],null,dst,filter);
    }
}
