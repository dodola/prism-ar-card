package studio.luma.prism;

import android.content.Context;
import android.graphics.*;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/** Editable planar crop. All four handles remain in source coordinates. */
final class CropView extends View {
    private static final int GOLD=0xffffc976;
    private final Bitmap src;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Path shroud=new Path(),boundary=new Path();
    private final Matrix view=new Matrix(),inv=new Matrix();
    private final float[] points=new float[8],target=new float[8],touch=new float[2];
    private final float density;
    private int turns,index=-1,focusCorner;
    private float ox,oy;
    private final float[] proposal;
    CropView(Context context,Bitmap image,float[] automatic){
        super(context);
        density=getResources().getDisplayMetrics().density;
        src=image;
        proposal=automatic;
        setFocusable(true);
        setClickable(true);
        setContentDescription("拖动四角对齐卡边，拖动内部可整体平移。键盘回车切换角点，方向键微调。");
        reset(false);
    }
    private float dp(float n){return n*density;}
    private float w(){return src.getWidth()-1;}
    private float h(){return src.getHeight()-1;}
    private static float clamp(float v,float hi){return Math.max(0,Math.min(hi,v));}
    static boolean valid(float[] p){
        for(int i=0;i<8;i+=2){
            int j=(i+2)%8,k=(i+4)%8;
            float a=p[j]-p[i],b=p[j+1]-p[i+1],d=p[k]-p[j],e=p[k+1]-p[j+1];
            if(!Float.isFinite(a)||!Float.isFinite(b)||Math.hypot(a,b)<24||a*e-b*d<216)return false;
        }
        return true;
    }
    boolean hasProposal(){return proposal!=null;}
    void reset(boolean full){
        float m=full?0:.1f;
        float[] initial=proposal==null||full ? new float[]{w()*m,h()*m,w()*(1-m),h()*m,w()*(1-m),h()*(1-m),w()*m,h()*(1-m)}:proposal;
        for(int i=0;i<4;i++){
            int k=(i-turns+4)%4;
            points[i*2]=clamp(initial[k*2],w());
            points[i*2+1]=clamp(initial[k*2+1],h());
        }
        invalidate();
    }
    void rotate(){
        turns=(turns+1)%4;
        float x=points[6],y=points[7];
        System.arraycopy(points,0,points,2,6);
        points[0]=x;points[1]=y;
        layoutImage();
        invalidate();
    }
    float[] vertices(){return points.clone();}
    protected void onSizeChanged(int w,int h,int ow,int oh){layoutImage();}
    private void layoutImage(){
        float width=(turns%2==0?w():h())+1,height=(turns%2==0?h():w())+1;
        float s=Math.min((getWidth()-dp(38))/width,(getHeight()-dp(38))/height);
        view.setTranslate(-w()/2,-h()/2);
        view.postRotate(90*turns);view.postScale(s,s);
        view.postTranslate(getWidth()*.5f,getHeight()*.5f);
        view.invert(inv);
    }
    private void drawPoint(Canvas c,float x,float y,float r,int col){
        pen.setStyle(Paint.Style.FILL);pen.setColor(col);c.drawCircle(x,y,dp(r),pen);
    }
    private void line(Canvas c,float x,float y,float a,float b,float width,int col){
        pen.setColor(col);pen.setStrokeWidth(dp(width));c.drawLine(x,y,a,b,pen);
    }
    protected void onDraw(Canvas c){
        pen.setColor(Color.WHITE);c.drawBitmap(src,view,pen);
        view.mapPoints(target,points);
        boundary.rewind();
        boundary.moveTo(target[0],target[1]);
        for(int i=2;i<8;i+=2)boundary.lineTo(target[i],target[i+1]);
        boundary.close();
        shroud.rewind();
        shroud.setFillType(Path.FillType.EVEN_ODD);
        shroud.addRect(0,0,getWidth(),getHeight(),Path.Direction.CW);
        shroud.addPath(boundary);
        pen.setStyle(Paint.Style.FILL);pen.setColor(0x98061220);c.drawPath(shroud,pen);
        pen.setStyle(Paint.Style.STROKE);pen.setColor(GOLD);pen.setStrokeWidth(dp(1.45f));c.drawPath(boundary,pen);
        for(int s=1;s<3;s++){
            float t=s/3f,a=1-t;
            float[] p=target;
            line(c,p[0]*a+p[2]*t,p[1]*a+p[3]*t,p[6]*a+p[4]*t,p[7]*a+p[5]*t,.7f,0x66ffffff);
            line(c,p[0]*a+p[6]*t,p[1]*a+p[7]*t,p[2]*a+p[4]*t,p[3]*a+p[5]*t,.7f,0x66ffffff);
        }
        for(int i=0;i<4;i++){
            float x=target[2*i],y=target[2*i+1];
            boolean active=i==index||(!isInTouchMode()&&hasFocus()&&focusCorner==i);
            drawPoint(c,x,y,active?12:9,0xa807111b);
            drawPoint(c,x,y,active?10:7,active?GOLD:0xfff9fcff);
            drawPoint(c,x,y,3.5f,active?0xff102232:GOLD);
        }
        if(index>=0&&index<4&&getHeight()>dp(120)&&getWidth()>dp(170)){
            float x=target[index*2],y=target[index*2+1];
            float a=x<getWidth()/2f?getWidth()-dp(54):dp(54),b=dp(54),r=dp(42);
            drawPoint(c,a,b,44,GOLD);drawPoint(c,a,b,42,0xff0a1722);
            c.save();Path circle=new Path();circle.addCircle(a,b,r,Path.Direction.CW);
            c.clipPath(circle);c.translate(a,b);c.scale(2.45f,2.45f);c.translate(-x,-y);
            pen.setColor(Color.WHITE);c.drawBitmap(src,view,pen);c.restore();
            line(c,a-r/2,b,a+r/2,b,1,GOLD);line(c,a,b-r/2,a,b+r/2,1,GOLD);
            drawPoint(c,a,b,2,0xffffffff);
        }
    }
    private void adjust(float dx,float dy,int k){
        if(k==4){
            float minx=w(),miny=h(),maxx=0,maxy=0;
            for(int i=0;i<8;i+=2){
                minx=Math.min(minx,points[i]);maxx=Math.max(maxx,points[i]);
                miny=Math.min(miny,points[i+1]);maxy=Math.max(maxy,points[i+1]);
            }
            dx=Math.max(-minx,Math.min(w()-maxx,dx));
            dy=Math.max(-miny,Math.min(h()-maxy,dy));
            for(int i=0;i<8;i+=2){points[i]+=dx;points[i+1]+=dy;}
        }else if(k>=0){
            int i=2*k;
            float x=points[i],y=points[i+1];
            points[i]=clamp(x+dx,w());points[i+1]=clamp(y+dy,h());
            if(!valid(points)){points[i]=x;points[i+1]=y;}
        }
        invalidate();
    }
    @Override public boolean onTouchEvent(MotionEvent event){
        float x=event.getX(),y=event.getY();
        touch[0]=x;touch[1]=y;inv.mapPoints(touch);
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                view.mapPoints(target,points);
                float nearest=dp(33);index=-1;
                for(int i=0;i<4;i++){
                    float d=(float)Math.hypot(target[2*i]-x,target[2*i+1]-y);
                    if(d<nearest){index=i;nearest=d;}
                }
                if(index<0){
                    for(int i=0;i<8;i+=2){
                        int j=(i+2)%8;
                        if((target[j]-target[i])*(y-target[i+1])-(target[j+1]-target[i+1])*(x-target[i])<0)return false;
                    }
                    index=4;
                }else focusCorner=index;
                getParent().requestDisallowInterceptTouchEvent(true);
                ox=touch[0];oy=touch[1];invalidate();return true;
            case MotionEvent.ACTION_MOVE:
                adjust(touch[0]-ox,touch[1]-oy,index);
                ox=touch[0];oy=touch[1];return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                index=-1;invalidate();if(event.getActionMasked()==MotionEvent.ACTION_UP)performClick();return true;
            default:return true;
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public boolean onKeyDown(int key,KeyEvent event){
        if(key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_DPAD_CENTER){
            focusCorner=(focusCorner+1)%4;invalidate();return true;
        }
        if(key>=KeyEvent.KEYCODE_DPAD_UP&&key<=KeyEvent.KEYCODE_DPAD_RIGHT){
            touch[0]=key==KeyEvent.KEYCODE_DPAD_RIGHT?dp(1):key==KeyEvent.KEYCODE_DPAD_LEFT?-dp(1):0;
            touch[1]=key==KeyEvent.KEYCODE_DPAD_DOWN?dp(1):key==KeyEvent.KEYCODE_DPAD_UP?-dp(1):0;
            inv.mapVectors(touch);adjust(touch[0],touch[1],focusCorner);return true;
        }
        return super.onKeyDown(key,event);
    }
    static Bitmap rectify(Bitmap image,float[] pts){
        if(!valid(pts))return null;
        double[] lengths=new double[4];
        for(int i=0;i<4;i++){
            int a=i*2,b=(a+2)%8;
            lengths[i]=Math.hypot(pts[a]-pts[b],pts[a+1]-pts[b+1]);
        }
        double u=(lengths[0]+lengths[2])/2,v=(lengths[1]+lengths[3])/2;
        if(Math.min(u,v)<74||Math.max(u,v)<136||Math.max(u/v,v/u)>4)return null;
        double factor=Math.min(1,800/Math.max(u,v));
        int w=(int)Math.round(u*factor),h=(int)Math.round(v*factor);
        float[] dst={0,0,w,0,w,h,0,h};
        Matrix project=new Matrix();if(!project.setPolyToPoly(pts,0,dst,0,4))return null;
        Bitmap result=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(result);c.drawColor(Color.WHITE);
        c.drawBitmap(image,project,new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG));
        return result;
    }
}
