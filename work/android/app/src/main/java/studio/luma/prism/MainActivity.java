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
import java.util.concurrent.*;

public final class MainActivity extends Activity implements CameraFeed.Listener, AirPointer.Listener {
    private static final int WHITE=0xfff4faff,GOLD=0xffffca70,INK=0xff102130,GLASS=0xb00a1725;
    private static final int LEFT=Gravity.START, RIGHT=Gravity.END, CENTER=Gravity.CENTER_HORIZONTAL, TOP=Gravity.TOP, BOTTOM=Gravity.BOTTOM;
    private static final String CAMERA=Manifest.permission.CAMERA;
    private final ExecutorService previewLoader=Executors.newSingleThreadExecutor();
    private final Dwell dwell=new Dwell();
    private static final int[] DELAYS={300,450,650,900};
    private static final String[] SECONDS={"0.30","0.45","0.65","0.90"};
    private int speed;
    private final TextView[] tabs=new TextView[7];
    private final View[] underlines=new View[7];
    private Stage stage;
    private FrameLayout toolbar;
    private TextView mode,hint,swap,flip,air,shutter,brand,engineButton;
    private TrackingMode tracking;
    private boolean closingFeed,reopen;
    private long badgeUpdate;
    private View topTools,menu;
    private CameraFeed camera;
    private AirPointer pointer;
    private CardLibrary library;
    private CardStore.Face preview,activeFace;
    private DisplayEditor display;
    private ExtensionShelf shelf;
    private boolean browsing;
    private String activeId="pair",pluginId,bindingBefore,carryId;
    private int previewEpoch,current=-1,downButton=-1;
    private long serial,lastSeen;
    private String lockedId="";
    private boolean resumed,live,capturing,managing,denied,held,airEnabled,captureRequest,changed;
    private float x0,y0;
    private final Runnable showSource=()->{
        held=true;stage.comparing=true;resetAir();
        toolbar.setVisibility(View.INVISIBLE);stage.invalidate();
    };
    private final Runnable stalePointer=()->{
        if(stage.widgets.pointing){stage.widgets.pointing=false;stage.invalidate();}
    };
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
        b.setCompoundDrawables(new Symbol(k,col,dp(size)),null,null,null);
        b.setCompoundDrawablePadding(dp(b.getText().length()>0?6:0));
    }
    private void style(TextView b,boolean hot){
        b.setTextColor(hot?INK:WHITE);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55ffffff),bg(hot?GOLD:GLASS,hot?0:0x44d9ecff,11),null));
    }
    private TextView button(String text,String sym,boolean hot,View.OnClickListener action){
        TextView b=label(text,13,hot?INK:WHITE);
        int pad=dp(text.isEmpty()?10:12);b.setPadding(pad,0,pad,0);
        if(hot)b.setTypeface(Typeface.DEFAULT_BOLD);
        icon(b,sym,hot?INK:WHITE,19);
        b.setMinHeight(dp(42));b.setMinWidth(dp(42));style(b,hot);
        b.setOnClickListener(action);b.setFocusable(true);return b;
    }
    private void place(View v,int gravity,int dx,int dy){
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(-2,-2,gravity);
        if((gravity&Gravity.HORIZONTAL_GRAVITY_MASK)==Gravity.LEFT)p.setMarginStart(dp(dx));
        else if((gravity&Gravity.HORIZONTAL_GRAVITY_MASK)==Gravity.RIGHT)p.setMarginEnd(dp(dx));
        if((gravity&Gravity.VERTICAL_GRAVITY_MASK)==Gravity.TOP)p.topMargin=dp(dy);else p.bottomMargin=dp(dy);
        toolbar.addView(v,p);
    }
    private LinearLayout row(View... list){
        LinearLayout group=new LinearLayout(this);group.setOrientation(LinearLayout.HORIZONTAL);group.setGravity(Gravity.CENTER_VERTICAL);
        for(int i=0;i<list.length;i++){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            if(!(list[i] instanceof TextView)){lp.width=Math.max(1,dp(.65f));lp.height=dp(15);}
            if(i>0)lp.setMarginStart(dp(8));group.addView(list[i],lp);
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
        speed=Math.min(3,Math.max(0,getPreferences(MODE_PRIVATE).getInt("air.speed",1)));
        dwell.duration(DELAYS[speed]);
        installExamples();
        library=new CardLibrary(this);
        shelf=new ExtensionShelf(this);
        display=new DisplayEditor(this,stage);root.addView(display,new FrameLayout.LayoutParams(-1,-1));
        if(Build.VERSION.SDK_INT>=28)root.setOnApplyWindowInsetsListener((v,insets)->{
            DisplayCutout d=insets.getDisplayCutout();
            toolbar.setPadding(d==null?0:d.getSafeInsetLeft(),d==null?0:d.getSafeInsetTop(),d==null?0:d.getSafeInsetRight(),d==null?0:d.getSafeInsetBottom());
            fit(v.getWidth());return insets;
        });
        tracking=new TrackingMode(this,this::changeTracking);
        brand=label("PRISM",19,WHITE);brand.setTypeface(Typeface.createFromAsset(getAssets(),"Rajdhani-Bold.ttf"));brand.setLetterSpacing(.14f);
        icon(brand,"prism",WHITE,26);brand.setMinHeight(dp(44));
        mode=label("卡片预览",12,WHITE);mode.setShadowLayer(4,0,1,0xaa07121e);
        mode.setEllipsize(android.text.TextUtils.TruncateAt.END);
        engineButton=label("",12,WHITE);engineButton.setMinHeight(dp(40));engineButton.setWidth(dp(82));
        style(engineButton,false);
        engineButton.setFocusable(true);
        engineButton.setOnClickListener(v->{resetAir();tracking.show(false);});
        place(row(brand,engineButton,mode),TOP|LEFT,18,9);
        TextView info=button("","info",false,v->guide());info.setContentDescription("使用说明，长按切换取景性能数据");
        info.setOnLongClickListener(v->{
            toast(stage.meter.toggle()?"取景性能数据已开启":"取景性能数据已关闭");
            stage.invalidate();return true;
        });
        TextView hide=button("","hide",false,v->toggleBars());hide.setContentDescription("隐藏控件，轻触画面恢复");
        TextView cards=button("卡片库","cards",false,v->openLibrary());
        air=button("隔空","point",false,v->toggleAir());air.setContentDescription("隔空点击");
        air.setOnLongClickListener(v->{chooseSpeed();return true;});
        TextView tune=button("调节","tune",false,v->openEditor());tune.setContentDescription("调节尺寸、材质与闪卡");
        topTools=row(cards,tune,air,hide,info);place(topTools,TOP|RIGHT,16,10);
        flip=button("翻面","flip",false,v->{if(live){return;}CardStore.Face face=opposite();if(face!=null)previewFace(face);});
        place(flip,BOTTOM|LEFT,16,13);
        swap=button("开启相机","camera",true,v->{
            if(capturing)endCapture(null);
            else if(live)previewFace(preview);else requestCamera(false);
        });
        place(swap,BOTTOM|RIGHT,16,13);
        LinearLayout group=new LinearLayout(this);group.setGravity(Gravity.CENTER_VERTICAL);
        group.setBackground(bg(0xcd091624,0x59e1f3ff,12));
        String[] names={"时钟","秒表","扫描","倒计时","计数","便签","插件"};
        for(int i=0;i<names.length;i++){
            final int at=i;
            FrameLayout cell=new FrameLayout(this);
            TextView txt=label(names[i],13,WHITE);tabs[i]=txt;
            txt.setBackground(new RippleDrawable(ColorStateList.valueOf(0x36ffffff),bg(0x00000000,0,12),null));
            txt.setOnClickListener(v->{if(at==6)openShelf();else select(at);});txt.setFocusable(true);
            cell.addView(txt,new FrameLayout.LayoutParams(-1,-1));
            View dash=new View(this);dash.setBackground(bg(GOLD,0,1));underlines[i]=dash;
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(18),dp(2),BOTTOM|CENTER);
            lp.bottomMargin=dp(3);cell.addView(dash,lp);
            group.addView(cell,new LinearLayout.LayoutParams(dp(54),dp(42)));
        }
        menu=group;place(menu,BOTTOM|CENTER,0,13);
        shutter=button("拍摄卡片","camera",true,v->{Bitmap pic=stage.still();if(pic!=null)endCapture(pic);});
        shutter.setVisibility(View.GONE);place(shutter,BOTTOM|CENTER,0,13);
        hint=label("",13,WHITE);hint.setBackground(bg(0xc00a1725,0x55aadfff,11));hint.setPadding(dp(15),dp(8),dp(15),dp(8));
        hint.setVisibility(View.GONE);place(hint,TOP|CENTER,0,64);
        toolbar.addOnLayoutChangeListener((v,l,t,r,bm,ol,ot,or,ob)->fit(r-l));
        stage.setOnClickListener(v->toggleBars());
        stage.setContentDescription("点按投影内的按钮，左右滑动切换功能，长按查看原图");
        stage.setOnTouchListener((v,e)->gesture(e));
        CardStore.Face first=null;
        for(CardStore.Face f:CardStore.list(this)){if(f.builtIn&&!f.back){first=f;break;}}
        previewFace(first);
    }
    private void fit(int width){
        if(width<=0||menu==null)return;
        int inner=width-toolbar.getPaddingLeft()-toolbar.getPaddingRight();
        int inset=Math.max(dp(104),Math.max(swap.getMeasuredWidth(),flip.getMeasuredWidth()))+dp(24);
        int per=Math.min(dp(60),Math.max(dp(34),(inner-2*inset)/tabs.length));
        for(TextView tab:tabs){
            View cell=(View)tab.getParent();
            if(cell.getLayoutParams().width!=per){
                cell.getLayoutParams().width=per;cell.requestLayout();tab.setTextSize(per<dp(43)?10:13);
            }
        }
        int available=inner-topTools.getMeasuredWidth()-dp(52);
        boolean compact=available<dp(265);
        if(compact!=(brand.getText().length()==0)){
            brand.setText(compact?"":"PRISM");icon(brand,"prism",WHITE,26);
        }
        int max=Math.min(dp(196),available-dp(compact?123:201));
        brand.setVisibility(available<dp(122)?View.GONE:View.VISIBLE);
        mode.setVisibility(!capturing&&max<dp(43)?View.GONE:View.VISIBLE);
        max=Math.max(dp(45),max);
        if(mode.getMaxWidth()!=max)mode.setMaxWidth(max);
    }
    private boolean gesture(MotionEvent e){
        if(stage.layout.adjusting)return display.touch(e);
        if(capturing||managing||browsing)return true;
        float x=e.getX(),y=e.getY(),dx=x-x0,dy=y-y0;
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                x0=x;y0=y;held=false;downButton=stage.buttonAt(x,y);
                if(downButton<0)stage.postDelayed(showSource,360);
                break;
            case MotionEvent.ACTION_MOVE:
                if(Math.abs(dx)>dp(12)||Math.abs(dy)>dp(12))stage.removeCallbacks(showSource);break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP:
                stage.removeCallbacks(showSource);
                if(held){
                    held=false;stage.comparing=false;
                    toolbar.setVisibility(stage.controls?View.VISIBLE:View.INVISIBLE);
                    stage.invalidate();
                }else if(e.getActionMasked()==MotionEvent.ACTION_UP){
                    if(Math.abs(dx)>dp(44)&&Math.abs(dx)>Math.abs(dy))select(stage.page==6?(dx<0?0:5):(stage.page+(dx<0?1:5))%6);
                    else if(Math.abs(dx)<dp(16)&&Math.abs(dy)<dp(16)){
                        if(downButton>=0 && stage.buttonAt(x,y)==downButton)activate(downButton,false);
                        else if(downButton<0)stage.performClick();
                    }
                }
                break;
        }
        return true;
    }
    private void toggleBars(){
        stage.controls=!stage.controls;stage.comparing=false;
        toolbar.setVisibility(stage.controls?View.VISIBLE:View.INVISIBLE);stage.invalidate();immersive();
    }
    private void select(int page){
        if(stage.page!=page){resetAir();stage.change(page);}
        for(int i=0;i<tabs.length;i++){
            tabs[i].setTextColor(i==page?GOLD:0xffe1edf6);
            tabs[i].setTypeface(i==page?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
            tabs[i].setSelected(i==page);
            underlines[i].setVisibility(i==page?View.VISIBLE:View.INVISIBLE);
        }
        if(!live && preview==null && stage.frame!=null && (page==2)!=gearShown)loadSample();
    }
    private void activate(int key,boolean airborne){
        if(!stage.interactive())return;
        if(!airborne)resetAir();
        if(stage.page==6)stage.plugin.activate(key);else stage.widgets.activate(stage,key);
        stage.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        stage.invalidate();
    }

    private void guide(){
        String note="横握手机，把竖直卡片放在镜头偏左的位置。内置 M5Stack 蓝色正面打开时钟，白色背面打开扫描。白色背面建议至少占画面高度的三分之一，尽量别遮住上下文字。也支持原版 02、03 双码。\n\n点左上角的引擎按钮切换跟踪方式。自动融合会尝试启用 ARCore 和 OpenCV。双引擎取景时，「视觉」表示只采用 OpenCV 定位，「ARCore」表示空间跟踪接手，「融合」表示使用两路定位。移动卡片前先让整个图案清晰入镜。\n\n长按右上角的说明按钮，在实时取景时显示或隐藏性能数据。预览是收到相机帧到应用绘制的耗时，跟踪是识别耗时，位置帧差是画面和最近一次测量的时间差。\n\n在「卡片库」中拍摄或导入清晰的卡面。拖动四角贴合图案外边缘，校正朝向，给每一面选择打开时的功能。同一张卡可另录背面。知道图案实宽时，可在卡片库点「图宽 · 自动」，填入毫米数帮助 ARCore 更快定位。图片和便签保存在本机。\n\n「调节」可以拖动显示区域、拉动四角或双指缩放。材质和闪卡强度按卡面分别保存。实时取景会在调节时定格。\n\n「插件」可以导入本机 JSON 文件。选择插件后点「启用」临时体验，点「设为此面默认」让它随卡面打开。同一插件导入更高版本即可更新。\n\n左右滑动切换功能。轻点投影中的按钮操作，轻点别处隐藏或恢复控件，长按查看原图。\n\n开启「隔空」后，让整只手入镜，只伸食指，其余手指收起。对准按钮停留 "+SECONDS[speed]+" 秒，圆环填满就触发。移开手指再继续。长按「隔空」可以调整停留时长。请保持卡面清晰，避免手掌盖住卡片。输入文字和设置时长仍用手机触控。";
        new AlertDialog.Builder(this).setTitle("棱镜 AR   /   使用说明").setMessage(note).setPositiveButton("知道了",null).show();
    }
    private CardStore.Face opposite(){
        if(preview==null)return null;
        for(CardStore.Face f:CardStore.list(this))if(f.group.equals(preview.group)&&f.back!=preview.back)return f;
        return null;
    }
    private static String faceName(CardStore.Face f){
        return f==null?"经典双码":f.name+(f.back?" · 背面":" · 正面");
    }
    private void message(String msg){
        hint.setText(msg);hint.setVisibility(msg.isEmpty()?View.GONE:View.VISIBLE);
    }
    private void restyle(){
        engineButton.setVisibility(capturing?View.GONE:View.VISIBLE);badge();
        topTools.setVisibility(capturing?View.GONE:View.VISIBLE);
        menu.setVisibility(capturing?View.GONE:View.VISIBLE);
        shutter.setVisibility(capturing?View.VISIBLE:View.GONE);
        flip.setVisibility(!live&&!capturing&&opposite()!=null?View.VISIBLE:View.GONE);
        swap.setText(capturing?"取消":live?"返回预览":"开启相机");
        style(swap,!capturing);icon(swap,capturing||live?"back":"camera",capturing?WHITE:INK,19);
        style(air,airEnabled);icon(air,"point",airEnabled?INK:WHITE,19);
        air.setContentDescription(airEnabled?"关闭隔空点击":"开启隔空点击");
        if(capturing)mode.setText("拍照录入");
        if(!stage.controls)toggleBars();
    }
    private boolean gearShown;
    void previewFace(CardStore.Face f){
        stopFeed();managing=false;capturing=false;airEnabled=false;live=false;changed=false;preview=f;
        stage.covered=false;stage.registering=false;stage.clear(true);lockedId="";
        carryId=null;bindFace(f);restyle();loadSample();
    }
    private void loadSample(){
        int gen=++previewEpoch;
        CardStore.Face face=preview;
        final boolean gear=gearShown=stage.page==2;
        mode.setText(faceName(face));mode.setTextColor(WHITE);
        message("正在准备卡片预览");
        previewLoader.execute(()->{
            try{
                Engine.Frame f=CardPreview.load(getApplicationContext(),face,gear);
                runOnUiThread(()->{
                    if(live||capturing||isDestroyed()||gen!=previewEpoch)return;
                    stage.set(f);
                    message(f.lock()==2?"":"预览未锁定，建议使用更清晰的卡面");
                });
            }catch(Exception|OutOfMemoryError ex){
                Log.w("Prism","Preview not available",ex);
                runOnUiThread(()->{
                    if(gen!=previewEpoch||isDestroyed()||live||capturing)return;
                    if(face!=null&&face.builtIn){previewFace(null);return;}
                    message("无法载入预览，请在卡片库中重新录入");
                });
            }
        });
    }
    private void installExamples(){
        SharedPreferences flags=getSharedPreferences("prism.examples",MODE_PRIVATE);
        for(String[] entry:new String[][]{{"game.score","game-score"},{"daily.choice","choice"}}){
            if(flags.getBoolean(entry[0],false))continue;
            try(java.io.InputStream input=getAssets().open("packs/"+entry[1]+".json")){
                if(PluginStore.get(this,entry[0])==null)PluginStore.importPack(this,input);
                flags.edit().putBoolean(entry[0],true).apply();
            }catch(java.io.IOException ex){Log.w("Prism","Cannot install bundled example",ex);}
        }
    }
    private void bindFace(CardStore.Face f){
        activeFace=f;activeId=f==null?"pair":f.id;
        stage.bind(activeId);
        choosePlugin(ExtensionShelf.binding(this,activeId));
    }
    private void choosePlugin(String id){
        resetAir();
        pluginId=id!=null&&PluginStore.get(this,id)!=null?id:null;
        stage.plugin.bind(pluginId,activeId);
        select(pluginId!=null?6:activeFace==null?0:activeFace.page);
        stage.invalidate();
    }
    private void freeze(){
        stage.removeCallbacks(showSource);
        releaseFeed();
        closePointer();
    }
    private void unfreeze(){
        if(isDestroyed()||isFinishing())return;
        if(live){
            carryId=activeId;stage.frame=null;
            if(resumed)startFeed();
        }
        stage.covered=false;stage.invalidate();immersive();
    }
    private boolean ready(){
        if(capturing||managing||browsing||stage.layout.adjusting)return false;
        if(stage.frame==null||stage.frame.lock()!=2){
            toast(live?"请先对准卡面，或返回预览进行设置":"请稍等，正在载入卡面");return false;
        }
        return true;
    }
    private void openEditor(){
        if(!ready())return;
        freeze();stage.controls=false;toolbar.setVisibility(View.INVISIBLE);
        display.open(toolbar.getPaddingLeft(),toolbar.getPaddingTop(),toolbar.getPaddingRight(),toolbar.getPaddingBottom());
    }
    void displayClosed(){
        stage.controls=true;toolbar.setVisibility(View.VISIBLE);unfreeze();
    }
    private void openShelf(){
        if(!ready())return;
        browsing=true;stage.covered=true;freeze();
        bindingBefore=ExtensionShelf.binding(this,activeId);
        shelf.show(activeId,faceName(activeFace));
    }
    void pickPluginFile(){
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),42);
    }
    void usePlugin(String id){
        browsing=false;choosePlugin(id);unfreeze();
    }
    void shelfClosed(){
        browsing=false;
        String next=ExtensionShelf.binding(this,activeId);
        if(!java.util.Objects.equals(bindingBefore,next)||(stage.page==6&&PluginStore.get(this,pluginId)==null))choosePlugin(next);
        else if(stage.page==6)stage.plugin.bind(pluginId,activeId);
        unfreeze();
    }
    private void openLibrary(){
        managing=true;changed=false;
        stopFeed();stage.covered=true;library.show();
    }
    void cardsChanged(){changed=true;}
    void libraryClosed(){
        if(isDestroyed())return;
        managing=false;capturing=false;stage.registering=false;stage.covered=false;stage.invalidate();
        if(preview!=null){
            CardStore.Face original=preview;preview=null;
            for(CardStore.Face f:CardStore.list(this))if(f.id.equals(original.id)){preview=f;break;}
            if(preview==null)preview=CardStore.list(this).get(0);
        }
        if(live){carryId=null;restyle();if(resumed)startFeed();}
        else if(changed||stage.frame==null)previewFace(preview);
        else restyle();
    }
    void takeCardPhoto(){requestCamera(true);}
    void pickCardPhoto(){
        try{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent,41);
        }catch(ActivityNotFoundException e){
            toast("没有可用的相册，请选择拍照录入");library.cancelInput();
        }
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code==42&&browsing)shelf.onPicked(result==RESULT_OK&&data!=null?data.getData():null);
        if(code==41){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null)library.onPicked(data.getData());
            else library.cancelInput();
        }
    }
    private void endCapture(Bitmap pic){
        stopFeed();capturing=false;stage.registering=false;managing=true;stage.covered=true;
        stage.clear(!live);message("");restyle();
        if(pic==null)library.cancelInput();else library.onCaptured(pic);
    }
    private void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
    private void requestCamera(boolean capture){
        captureRequest=capture;
        if(checkSelfPermission(CAMERA)==PackageManager.PERMISSION_GRANTED){
            stopFeed();previewEpoch++;capturing=capture;
            stage.covered=false;
            if(!capture){tracking.retry();live=true;managing=false;carryId=stage.page==6?activeId:null;}
            stage.clear(false);stage.registering=capturing;
            restyle();if(resumed)startFeed();
        }else if(denied && !shouldShowRequestPermissionRationale(CAMERA)){
            if(capture)library.cancelInput();
            else {airEnabled=false;restyle();}
            new AlertDialog.Builder(this).setMessage("请在系统设置中允许相机权限，然后重新开启相机。")
                .setPositiveButton("应用设置",(d,i)->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))))
                .setNegativeButton("取消",null).show();
        }else requestPermissions(new String[]{CAMERA},40);
    }
    public void onRequestPermissionsResult(int request,String[] perm,int[] result){
        super.onRequestPermissionsResult(request,perm,result);
        if(request!=40)return;
        if(result.length>0 && result[0]==PackageManager.PERMISSION_GRANTED)requestCamera(captureRequest);
        else{
            denied=true;toast("实时取景需要相机权限，仍可使用相册录入");
            if(captureRequest)library.cancelInput();else{airEnabled=false;restyle();}
        }
    }
    private void badge(){
        String value=tracking.badge();
        engineButton.setText(value+" ▾");engineButton.setTextColor(tracking.color());
        engineButton.setContentDescription("跟踪引擎，"+value+"，点按切换");
    }
    private void changeTracking(){
        badge();
        if(live&&!capturing&&!managing&&!browsing&&resumed&&!isFinishing()){
            carryId=activeId;stopFeed();startFeed();
        }
    }
    @Override public void spatialReady(CameraFeed src,int registered,int count){
        if(src!=camera)return;
        tracking.ready(registered,count);badge();
        Log.i("Prism","ARCore ready "+registered+"/"+count);
        if(stage.frame==null)message("双引擎已就绪，等待相机画面");
    }
    @Override public void unavailable(CameraFeed src,String reason){
        if(src!=camera)return;
        tracking.failed(reason);toast(reason+"，已切至 OpenCV");changeTracking();
    }
    private void startFeed(){
        if(camera!=null||!resumed||browsing||stage.layout.adjusting||(!capturing&&(!live||managing)))return;
        if(closingFeed){reopen=true;return;}
        if(checkSelfPermission(CAMERA)!=PackageManager.PERMISSION_GRANTED){
            if(capturing)endCapture(null);else previewFace(preview);return;
        }
        current=-1;lockedId="";lastSeen=0;stage.meter.reset();
        mode.setText(capturing?"拍照录入":"开启中");mode.setTextColor(WHITE);
        shutter.setEnabled(false);
        int route=capturing?TrackingMode.CV:tracking.route();
        if(route==TrackingMode.WAIT){message("");return;}
        boolean spatial=route==TrackingMode.BOTH;
        tracking.start(spatial);badge();badgeUpdate=0;
        message(spatial?"正在启动双引擎并载入卡片库":"正在开启后置相机");
        camera=new CameraFeed(this,this,capturing,activeId,spatial);
        if(airEnabled&&!capturing)openPointer();
    }
    // Wait for the previous owner to release the lens, including on rapid
    // pause/resume, editor return and ARCore -> Camera2 fallback.
    private void releaseFeed(){
        reopen=false;
        if(camera==null)return;
        CameraFeed old=camera;camera=null;
        tracking.stop();badge();closingFeed=true;
        old.stop(()->{
            closingFeed=false;
            boolean resume=reopen;reopen=false;
            if(resume&&!isDestroyed()&&!isFinishing())startFeed();
        });
    }
    private void stopFeed(){
        if(camera!=null){stage.frame=null;stage.invalidate();}
        releaseFeed();
        closePointer();
    }
    @Override protected void onResume(){
        super.onResume();resumed=true;tracking.resume();stage.sleeping=false;stage.invalidate();
        if(capturing||(live&&!managing))startFeed();
    }
    @Override protected void onPause(){
        resumed=false;stage.sleeping=true;stopFeed();stage.removeCallbacks(showSource);
        if(held){
            held=false;stage.comparing=false;
            toolbar.setVisibility(stage.controls?View.VISIBLE:View.INVISIBLE);
        }
        super.onPause();
    }
    @Override protected void onDestroy(){
        previewEpoch++;previewLoader.shutdownNow();library.dismiss();shelf.dismiss();stage.widgets.cancel();
        stopFeed();tracking.destroy();super.onDestroy();
    }
    @Override public void onBackPressed(){
        if(capturing){endCapture(null);return;}
        if(shelf.back())return;
        if(stage.layout.adjusting){display.finish(false);return;}
        if(library.back())return;
        if(!stage.controls)toggleBars();
        else if(live)previewFace(preview);else super.onBackPressed();
    }
    @Override public void error(CameraFeed src,String message){
        if(camera!=src)return;
        if(capturing)endCapture(null);else previewFace(preview);toast(message);
    }
    @Override public void show(CameraFeed src,Engine.Frame f){
        if(src!=camera)return;
        Engine.Frame previous=stage.frame;
        long now=Stage.now();
        CardStore.Face face=f.face()>0&&f.face()<=src.faces.size()?src.faces.get(f.face()-1):null;
        if(src.spatial&&now>=badgeUpdate&&tracking.measurement((int)f.stats[2])){
            badgeUpdate=now+160;badge();
        }
        if(!capturing && f.lock()==2){
            String id=face==null?"pair":face.id;
            if(!lockedId.equals(id)||now-lastSeen>1600){
                resetAir();lockedId=id;
                if(id.equals(carryId)&&id.equals(activeId))activeFace=face;
                else bindFace(face);
                carryId=null;stage.reveal=now;
            }
            lastSeen=now;
        }
        stage.set(f);if(previous!=f)src.release(previous);
        if(airEnabled&&pointer!=null&&stage.interactive()&&!managing&&hasWindowFocus())
            pointer.accept(f,stage.sensorRotation(),serial);
        if(f.state==current)return;
        current=f.state;
        if(capturing){
            shutter.setEnabled(true);message("正对卡面，让四个角完整入镜，拍摄后可以调整边框");
            return;
        }
        Log.i("Prism","Live state="+current);
        if(f.lock()>0){
            mode.setText(face!=null?faceName(face):f.lock()==2?"双码已锁定":"跟踪中");
            mode.setTextColor(0xffc3f4ff);message("");
        }else{
            resetAir();mode.setText("实时取景");mode.setTextColor(WHITE);
            message(f.tags()==1?"请露出下方的 03":f.tags()==2?"请露出上方的 02":
                "将已录入的卡片放在画面左侧，保持图案清晰");
        }
    }
    private void resetAir(){
        serial++;dwell.reset();stage.removeCallbacks(stalePointer);
        stage.widgets.pointing=false;stage.widgets.progress=0;stage.widgets.hover=-1;
    }
    private void openPointer(){
        if(pointer==null)pointer=new AirPointer(this,this);
    }
    private void closePointer(){
        if(pointer!=null){pointer.close();pointer=null;}
        resetAir();
    }
    private void chooseSpeed(){
        resetAir();
        String[] items={"快速     0.30 秒","均衡     0.45 秒","稳定     0.65 秒","慢速     0.90 秒"};
        new AlertDialog.Builder(this).setTitle("隔空点击 · 停留时长")
            .setSingleChoiceItems(items,speed,(d,i)->{
                speed=i;dwell.duration(DELAYS[i]);resetAir();
                getPreferences(MODE_PRIVATE).edit().putInt("air.speed",i).apply();
                d.dismiss();
            }).setNegativeButton("取消",null).show();
    }
    private void toggleAir(){
        airEnabled=!airEnabled;
        if(!airEnabled){closePointer();restyle();stage.invalidate();return;}
        toast("只伸食指，停留 "+SECONDS[speed]+" 秒后移开。长按「隔空」可调整时长。");
        if(live){openPointer();restyle();}else requestCamera(false);
    }
    @Override public void error(AirPointer source){
        if(source!=pointer)return;
        airEnabled=false;closePointer();restyle();toast("隔空识别暂不可用，可继续触屏操作");
    }
    @Override public void detected(AirPointer source,long sequence,long t,float[] corners,float[] xy){
        if(source!=pointer||!resumed||serial!=sequence||!stage.interactive()||!hasWindowFocus()||managing)return;
        WidgetState ui=stage.widgets;
        boolean pointing=xy!=null&&Stage.now()-t<450&&stage.toPanel(xy,corners);
        int key=-1;
        if(pointing){
            if(ui.pointing && Math.hypot(xy[0]-ui.cursorX,xy[1]-ui.cursorY)<16){
                ui.cursorX=.45f*ui.cursorX+.55f*xy[0];ui.cursorY=.45f*ui.cursorY+.55f*xy[1];
            }else{ui.cursorX=xy[0];ui.cursorY=xy[1];}
            key=stage.hit(ui.cursorX,ui.cursorY);
        }
        ui.pointing=pointing;ui.hover=key;
        boolean fire=dwell.offer(key,t);
        ui.progress=dwell.progress;
        if(fire)activate(key,true);
        stage.removeCallbacks(stalePointer);if(pointing)stage.postDelayed(stalePointer,430);
        stage.invalidate();
    }
}
