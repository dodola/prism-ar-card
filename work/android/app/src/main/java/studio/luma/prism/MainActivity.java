package studio.luma.prism;

import android.Manifest;
import android.app.*;
import android.os.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.provider.Settings;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import android.util.Log;
import java.io.InputStream;

public final class MainActivity extends Activity implements CameraFeed.Listener {
    private static final int WHITE=0xfff4faff, GOLD=0xffffca70, INK=0xff102130, GLASS=0xa50a1725;
    private static final int LEFT=Gravity.START, RIGHT=Gravity.END, CENTER=Gravity.CENTER_HORIZONTAL, TOP=Gravity.TOP, BOTTOM=Gravity.BOTTOM;
    private static final String CAMERA=Manifest.permission.CAMERA;
    private Stage stage;
    private FrameLayout toolbar;
    private TextView mode,hint,swap,play,reset,compare;
    private LinearLayout watch;
    private final TextView[] tabs=new TextView[3];
    private final View[] underlines=new View[3];
    private boolean held;
    private float x0,y0;
    private final Runnable showSource=()->{held=true;stage.comparing=true;toolbar.setVisibility(View.INVISIBLE);stage.invalidate();};
    private CameraFeed camera;
    private Engine.Frame sample,scanSample;
    private boolean live,resumed,denied;
    private int current=-99;
    private int dp(float d){return (int)(d*getResources().getDisplayMetrics().density+.5f);}
    private GradientDrawable bg(int fill,int stroke,float radius){
        GradientDrawable g=new GradientDrawable();g.setColor(fill);g.setCornerRadius(dp(radius));
        if(stroke!=0)g.setStroke(Math.max(1,dp(.65f)),stroke);
        return g;
    }
    private TextView label(String title,float size,int color){
        TextView b=new TextView(this);b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setTextColor(color);b.setTextSize(size);b.setSingleLine(true);b.setIncludeFontPadding(false);b.setText(title);
        return b;
    }
    private void icon(TextView b,String k,int col,int size){
        b.setCompoundDrawables(new Symbol(k,col,dp(size)),null,null,null);b.setCompoundDrawablePadding(dp(7));
    }
    private TextView button(String text,String sym,boolean hot,View.OnClickListener action){
        int col=hot?INK:WHITE;
        TextView b=label(text,13,col);
        int pad=dp(text.isEmpty()?11:13);
        b.setPadding(pad,0,pad,0);
        if(hot)b.setTypeface(Typeface.DEFAULT_BOLD);
        icon(b,sym,col,19);
        if(text.isEmpty())b.setCompoundDrawablePadding(0);
        b.setMinHeight(dp(42));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55ffffff),bg(hot?GOLD:GLASS,hot?0:0x44d9ecff,11),null));
        b.setOnClickListener(action);b.setFocusable(true);return b;
    }
    private void place(View v,int gravity,int dx,int dy){
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(-2,-2,gravity);
        if((gravity & Gravity.HORIZONTAL_GRAVITY_MASK)==Gravity.LEFT)p.setMarginStart(dp(dx));
        else if((gravity&Gravity.HORIZONTAL_GRAVITY_MASK)==Gravity.RIGHT)p.setMarginEnd(dp(dx));
        if((gravity&Gravity.VERTICAL_GRAVITY_MASK)==Gravity.TOP)p.topMargin=dp(dy);else p.bottomMargin=dp(dy);
        toolbar.addView(v,p);
    }
    private LinearLayout row(View... list){
        LinearLayout group=new LinearLayout(this);group.setOrientation(LinearLayout.HORIZONTAL);group.setGravity(Gravity.CENTER_VERTICAL);
        for(int i=0;i<list.length;i++){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            if(!(list[i] instanceof TextView)){lp.width=Math.max(1,dp(.65f));lp.height=dp(15);}
            if(i>0)lp.setMarginStart(dp(9));group.addView(list[i],lp);
        }
        return group;
    }
    private void immersive(){
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|
                View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
    public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)immersive();}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);immersive();
        FrameLayout root=new FrameLayout(this);setContentView(root);
        stage=new Stage(this);root.addView(stage,new FrameLayout.LayoutParams(-1,-1));
        toolbar=new FrameLayout(this);root.addView(toolbar,new FrameLayout.LayoutParams(-1,-1));
        if(Build.VERSION.SDK_INT>=28)root.setOnApplyWindowInsetsListener((v,insets)->{
            DisplayCutout d=insets.getDisplayCutout();
            toolbar.setPadding(d==null?0:d.getSafeInsetLeft(),d==null?0:d.getSafeInsetTop(),d==null?0:d.getSafeInsetRight(),d==null?0:d.getSafeInsetBottom());
            return insets;
        });
        TextView brand=label("PRISM",16,WHITE);brand.setTypeface(Typeface.createFromAsset(getAssets(),"Rajdhani-Bold.ttf"));brand.setLetterSpacing(.14f);brand.setTextSize(19);
        icon(brand,"prism",WHITE,26);brand.setMinHeight(dp(44));
        mode=label("卡片预览",12,WHITE);mode.setShadowLayer(4,0,1,0xaa07121e);
        View line=new View(this);line.setBackgroundColor(0x77fffefe);line.setMinimumWidth(Math.max(1,dp(.65f)));line.setMinimumHeight(dp(15));
        place(row(brand,line,mode),TOP|LEFT,22,10);
        TextView info=button("","info",false,v->guide());info.setContentDescription("使用说明");
        TextView hide=button("","hide",false,v->toggleBars());hide.setContentDescription("隐藏控件，轻触画面恢复");
        place(row(hide,info),TOP|RIGHT,20,10);
        compare=button("按住对比","eye",false,v->{});
        compare.setOnTouchListener((v,e)->{
            int k=e.getActionMasked();
            if(k==MotionEvent.ACTION_DOWN){stage.comparing=true;stage.invalidate();v.setPressed(true);}
            if(k==MotionEvent.ACTION_UP||k==MotionEvent.ACTION_CANCEL){stage.comparing=false;stage.invalidate();v.setPressed(false);if(k==MotionEvent.ACTION_UP)v.performClick();}
            return true;
        });
        place(compare,BOTTOM|LEFT,20,14);
        swap=button("开启相机","camera",true,v->{if(live)demo();else requestCamera();});
        place(swap,BOTTOM|RIGHT,20,14);
        play=button("暂停","pause",false,v->{stage.toggle();refreshButtons();});
        reset=button("归零","clear",false,v->stage.zero());
        if(getResources().getConfiguration().screenWidthDp<590){
            reset.setText("");reset.setCompoundDrawablePadding(0);reset.setContentDescription("归零");
        }
        watch=row(play,reset);
        place(watch,BOTTOM|LEFT,20,14);
        LinearLayout menu=new LinearLayout(this);menu.setGravity(Gravity.CENTER_VERTICAL);
        menu.setBackground(bg(0xc4091624,0x59e1f3ff,12));
        String[] names={"时钟","秒表","扫描"};
        for(int i=0;i<names.length;i++){
            final int at=i;
            FrameLayout cell=new FrameLayout(this);
            TextView txt=label(names[i],13,WHITE);tabs[i]=txt;
            txt.setBackground(new RippleDrawable(ColorStateList.valueOf(0x36ffffff),bg(0x00000000,0,12),null));
            txt.setOnClickListener(v->select(at));txt.setFocusable(true);
            cell.addView(txt,new FrameLayout.LayoutParams(-1,-1));
            View dash=new View(this);dash.setBackground(bg(GOLD,0,1));underlines[i]=dash;
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(18),dp(2),BOTTOM|CENTER);
            lp.bottomMargin=dp(3);cell.addView(dash,lp);
            menu.addView(cell,new LinearLayout.LayoutParams(dp(getResources().getConfiguration().screenWidthDp<630?49:64),dp(42)));
        }
        place(menu,BOTTOM|CENTER,0,14);
        hint=label("",14,WHITE);hint.setBackground(bg(0xca0a1725,0x55aadfff,11));
        hint.setPadding(dp(19),dp(10),dp(19),dp(10));hint.setVisibility(View.GONE);
        place(hint,Gravity.CENTER,0,0);
        stage.setOnClickListener(v->toggleBars());
        stage.setContentDescription("轻触隐藏或恢复控件，滑动切换模式，长按对比原图");
        stage.setOnTouchListener((v,e)->{
            int a=e.getActionMasked();
            float dx=e.getX()-x0,dy=e.getY()-y0;
            if(a==MotionEvent.ACTION_DOWN){
                x0=e.getX();y0=e.getY();held=false;
                v.postDelayed(showSource,320);
            }else if(a==MotionEvent.ACTION_MOVE){
                if(Math.abs(dx)>dp(12)||Math.abs(dy)>dp(12))v.removeCallbacks(showSource);
            }else if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){
                v.removeCallbacks(showSource);
                if(held){
                    held=false;stage.comparing=false;
                    toolbar.setVisibility(stage.controls?View.VISIBLE:View.INVISIBLE);
                    stage.invalidate();
                }else if(a==MotionEvent.ACTION_UP){
                    if(Math.abs(dx)>dp(44)&&Math.abs(dx)>Math.abs(dy)) select((stage.page+(dx<0?1:2))%3);
                    else if(Math.abs(dx)<dp(16)&&Math.abs(dy)<dp(16))v.performClick();
                }
            }
            return true;
        });
        select(0);
        demo();
        new Thread(()->{
            long p=0;
            try(InputStream s=getAssets().open("studio.png")){
                BitmapFactory.Options op=new BitmapFactory.Options();
                op.inPreferredConfig=Bitmap.Config.ARGB_8888;op.inMutable=true;
                Engine.Frame f=new Engine.Frame(BitmapFactory.decodeStream(s,null,op));
                p=Engine.open();
                f.state=Engine.sample(p,f.image,26.25/36*f.image.getWidth(),f.v);
                Log.i("Prism","Sample state="+f.state);
                if(f.state!=11)throw new Exception("Sample lock "+f.state);
                runOnUiThread(()->{sample=f;if(!live){stage.set(f);refreshButtons();}});
            }catch(Exception e){
                Log.e("Prism","Sample",e);
                runOnUiThread(()->{if(!live){mode.setText("预览加载失败");}});
            }finally{if(p!=0)Engine.close(p);}
            p=0;
            try(InputStream s=getAssets().open("bench.jpg")){
                BitmapFactory.Options op=new BitmapFactory.Options();
                op.inPreferredConfig=Bitmap.Config.ARGB_8888;op.inMutable=true;
                Engine.Frame f=new Engine.Frame(BitmapFactory.decodeStream(s,null,op));
                p=Engine.open();
                f.state=Engine.sample(p,f.image,26.25/36*f.image.getWidth(),f.v);
                Log.i("Prism","Bench state="+f.state);
                if(f.state==11)runOnUiThread(()->{
                    scanSample=f;
                    if(!live&&stage.page==2){stage.set(f);refreshButtons();}
                });
            }catch(Exception e){Log.e("Prism","Bench sample",e);}
            finally{if(p!=0)Engine.close(p);}
        },"prism.sample").start();
    }
    private void toggleBars(){
        stage.controls=!stage.controls;stage.comparing=false;
        toolbar.setVisibility(stage.controls?View.VISIBLE:View.INVISIBLE);stage.invalidate();
        immersive();
    }
    private void select(int page){
        if(stage.page!=page)stage.change(page);
        if(!live && sample!=null)stage.set(page==2 && scanSample!=null?scanSample:sample);
        for(int i=0;i<3;i++){
            tabs[i].setTextColor(i==page?GOLD:0xffe1edf6);
            tabs[i].setTypeface(i==page?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
            tabs[i].setSelected(i==page);
            underlines[i].setVisibility(page==i?View.VISIBLE:View.INVISIBLE);
        }
        refreshButtons();
    }
    private void guide(){
        String note="80 毫米卡片 · 一张 40 × 30 毫米标签纸印两码。沿虚线裁成约 17.4 毫米见方，保留白边。卡片箭头朝上，02 贴右上，03 贴右下，不旋转。也兼容原 138 毫米版。\n\n横握手机，先从约 25 厘米处对准双码。把卡片放在画面左边，右边留出空间。移动时保持两个码完整可见。\n\n左右滑动切换时钟、秒表和扫描。秒表在首次进入且锁定后开始，切换页面会继续计时。先暂停再归零可停在零点。扫描根据画面明暗绘制轮廓和点阵。\n\n轻触画面隐藏或恢复按钮，长按查看原图。所有取景只在本机处理。";
        new AlertDialog.Builder(this).setTitle("棱镜 AR   /   使用说明").setMessage(note)
            .setPositiveButton("知道了",null).show();
    }
    private void refreshButtons(){
        boolean timing=stage.page==1&&stage.started;
        watch.setVisibility(timing?View.VISIBLE:View.GONE);
        compare.setVisibility(timing?View.GONE:View.VISIBLE);
        play.setText(stage.running?"暂停":stage.offset>0?"继续":"开始");icon(play,stage.running?"pause":"play",WHITE,18);
        play.setVisibility(stage.started?View.VISIBLE:View.GONE);
        reset.setVisibility(stage.started?View.VISIBLE:View.GONE);
    }
    private void demo(){
        stopFeed();live=false;stage.clear(true);current=-99;
        if(sample!=null)stage.set(stage.page==2 && scanSample!=null?scanSample:sample);
        if(!stage.controls)toggleBars();
        swap.setText("开启相机");icon(swap,"camera",INK,19);
        hint.setVisibility(View.GONE);mode.setText("卡片预览");mode.setTextColor(WHITE);
        refreshButtons();
    }
    private void requestCamera(){
        if(checkSelfPermission(CAMERA)==PackageManager.PERMISSION_GRANTED){
            live=true;stage.clear(false);refreshButtons();
            swap.setText("返回预览");icon(swap,"back",INK,19);
            if(resumed)startFeed();
        }else if(denied && !shouldShowRequestPermissionRationale(CAMERA)){
            new AlertDialog.Builder(this).setMessage("在系统设置中允许相机权限后，再点「开启相机」。")
                .setPositiveButton("应用设置",(d,i)->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))))
                .setNegativeButton("取消",null).show();
        }else requestPermissions(new String[]{CAMERA},40);
    }
    public void onRequestPermissionsResult(int request,String[] perm,int[] result){
        super.onRequestPermissionsResult(request,perm,result);
        if(request!=40)return;
        if(result.length>0 && result[0]==PackageManager.PERMISSION_GRANTED)requestCamera();
        else{denied=true;Toast.makeText(this,"已保留卡片预览。实时取景需要相机权限。",Toast.LENGTH_LONG).show();}
    }
    private void startFeed(){
        if(camera!=null)return;
        if(checkSelfPermission(CAMERA)!=PackageManager.PERMISSION_GRANTED){demo();return;}
        current=-1;mode.setText("开启中");mode.setTextColor(WHITE);
        hint.setText("正在开启后置相机");hint.setVisibility(View.VISIBLE);
        camera=new CameraFeed(this,this);
    }
    private void stopFeed(){
        if(camera!=null){camera.stop();camera=null;}
        stage.frame=null;stage.invalidate();
    }
    @Override protected void onResume(){super.onResume();resumed=true;if(live)startFeed();}
    @Override protected void onPause(){resumed=false;if(live)stopFeed();super.onPause();}
    @Override public void onBackPressed(){
        if(!stage.controls)toggleBars();
        else if(live)demo();
        else super.onBackPressed();
    }
    @Override public void error(CameraFeed src,String message){
        if(camera!=src)return;
        demo();Toast.makeText(this,message,Toast.LENGTH_LONG).show();
    }
    @Override public void show(CameraFeed src,Engine.Frame f){
        if(src!=camera)return;
        Engine.Frame previous=stage.frame;
        stage.set(f);src.release(previous);
        if(f.state==current)return;
        current=f.state;
        Log.i("Prism","Live state="+current);
        refreshButtons();
        if(f.lock()>0){
            mode.setText(f.lock()==2?"双码已锁定":"跟踪中");
            mode.setTextColor(0xffc3f4ff);hint.setVisibility(View.GONE);
        }else{
            mode.setText("实时取景");mode.setTextColor(WHITE);
            hint.setText(f.tags()==0?"让 02 和 03 同时入镜":f.tags()==1?"已看到 02，请露出下方的 03":f.tags()==2?"已看到 03，请露出上方的 02":"稍微后退，检查顺序、间距和方向");
            hint.setVisibility(View.VISIBLE);
        }
    }
}
