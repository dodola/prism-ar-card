package studio.luma.prism;

import android.app.Activity;
import android.app.Dialog;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import android.util.Log;

import com.google.ar.core.ArCoreApk;
import com.google.ar.core.ArCoreApk.Availability;
import com.google.ar.core.ArCoreApk.InstallStatus;
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException;

/** UI-thread policy for the optional AR service. Camera ownership stays in CameraFeed. */
final class TrackingMode {
    static final int WAIT=-1, CV=0, BOTH=1;
    private static final String AUTO="tracking.auto", NOTICE="tracking.notice";
    private static final String SERVICE="com.google.ar.core";
    private static final String STORE="https://play.google.com/store/apps/details?id="+SERVICE;
    private static final int WHITE=0xfff4faff,GOLD=0xffffcb78,BLUE=0xff99dfff,LIGHT=0xffb8cddd,INK=0xff102130;
    private final Activity activity;
    private final SharedPreferences prefs;
    private final Runnable changed;
    private boolean auto,requesting,firstUse;
    private String failure;
    private Dialog dialog;
    private int session=-1,registered=-1,total,source;
    private TextView detail,install;
    private Availability availability;

    TrackingMode(Activity activity,Runnable changed){
        this.activity=activity;this.changed=changed;
        prefs=activity.getPreferences(Context.MODE_PRIVATE);
        auto=prefs.getBoolean(AUTO,true);
    }
    private boolean present(){
        try{return activity.getPackageManager().getApplicationInfo(SERVICE,0).enabled;}
        catch(android.content.pm.PackageManager.NameNotFoundException|SecurityException absent){return false;}
    }
    private Availability check(){
        try{return ArCoreApk.getInstance().checkAvailability(activity);}
        catch(RuntimeException|LinkageError e){Log.w("Prism","ARCore availability",e);return Availability.UNKNOWN_ERROR;}
    }

    // No install prompt when entering the camera without a usable service.
    int route(){
        if(firstUse||requesting)return WAIT;
        if(!auto||failure!=null||!present())return CV;
        availability=check();
        if(availability!=Availability.SUPPORTED_INSTALLED)return CV;
        if(!prefs.getBoolean(NOTICE,false)){
            show(true);return WAIT;
        }
        return request(true);
    }
    private int request(boolean user){
        try{
            InstallStatus status=ArCoreApk.getInstance().requestInstall(activity,user,
                    ArCoreApk.InstallBehavior.OPTIONAL,ArCoreApk.UserMessageType.FEATURE);
            requesting=status==InstallStatus.INSTALL_REQUESTED;
            if(requesting)return WAIT;
            failure=null;
            return BOTH;
        }catch(UnavailableUserDeclinedInstallationException declined){
            failure="已取消安装 AR 服务";
        }catch(Exception|LinkageError e){
            Log.w("Prism","ARCore install check",e);
            failure="AR 服务暂不可用";
        }
        requesting=false;
        return CV;
    }
    void resume(){
        if(requesting){
            if(request(false)==CV)Toast.makeText(activity,failure+"，可继续使用 OpenCV",Toast.LENGTH_SHORT).show();
        }
    }
    void retry(){failure=null;}
    void failed(String reason){failure=reason;refresh();}
    void start(boolean spatial){
        session=spatial?BOTH:CV;registered=-1;source=0;refresh();
    }
    void ready(int count,int all){registered=count;total=all;refresh();}
    boolean measurement(int value){
        if(source==value)return false;
        source=value;refresh();return true;
    }
    void stop(){session=-1;registered=-1;source=0;refresh();}
    String badge(){
        if(session<0)return auto?"自动":"OpenCV";
        if(session==CV)return "OpenCV";
        if(source==HybridTracker.FUSED)return "融合";
        if(source==HybridTracker.SPATIAL)return "ARCore";
        if(source==HybridTracker.VISION)return "视觉";
        return registered<0?"启动中":"双引擎";
    }
    int color(){
        if(session==BOTH)return source==HybridTracker.FUSED?GOLD:BLUE;
        return WHITE;
    }
    private String status(){
        if(!auto)return "仅使用 OpenCV 取景和识别，适用于所有已录入的卡面。";
        if(failure!=null)return failure+"。已切至 OpenCV，点「自动融合」可重试。";
        if(session==BOTH){
            if(registered<0)return "正在为 ARCore 准备卡片库…";
            String pose=source==HybridTracker.FUSED?"正在融合两路定位":
                    source==HybridTracker.VISION?"当前由 OpenCV 定位":
                    source==HybridTracker.SPATIAL?"当前由 ARCore 定位":"等待卡面入镜";
            return "ARCore 已载入 "+registered+" / "+total+" 面，"+pose+"。";
        }
        String reason;
        if(availability==Availability.SUPPORTED_INSTALLED)
            return session==CV?"AR 服务已就绪，点「自动融合」可重新取景。":"AR 服务已就绪，开启相机后会同时运行两个引擎。";
        if(availability==Availability.SUPPORTED_APK_TOO_OLD)reason="AR 服务需要更新";
        else if(availability==Availability.SUPPORTED_NOT_INSTALLED)reason="尚未安装 AR 服务";
        else if(availability==Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE)reason="此设备不支持 ARCore";
        else if(availability==Availability.UNKNOWN_CHECKING)reason="正在检查 AR 服务";
        else reason=present()?"无法确认 AR 服务状态":"未检测到可用的 AR 服务";
        return reason+"，"+(session==CV?"当前使用":"取景将使用")+" OpenCV。";
    }

    private int dp(int n){return Math.round(activity.getResources().getDisplayMetrics().density*n);}
    private GradientDrawable box(int fill,int edge,int radius){
        GradientDrawable b=new GradientDrawable();b.setCornerRadius(dp(radius));b.setColor(fill);
        if(edge!=0)b.setStroke(Math.max(1,dp(1)),edge);return b;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(activity);
        t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private void press(View v,View.OnClickListener listener){
        v.setFocusable(true);v.setOnClickListener(listener);
        v.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x36ffffff),null,box(Color.WHITE,0,10)));
    }
    private LinearLayout option(boolean spatial,String title,String note){
        boolean chosen=spatial==auto;
        LinearLayout v=new LinearLayout(activity);
        v.setOrientation(LinearLayout.VERTICAL);v.setPadding(dp(14),dp(11),dp(14),dp(11));
        v.setBackground(box(chosen?0xff362e23:0xff14293b,chosen?GOLD:0xff2a4256,11));
        v.addView(text(title,15,chosen?GOLD:WHITE,true));
        TextView sub=text(note,12,chosen?0xffffe4bb:LIGHT,false);sub.setPadding(0,dp(4),0,0);v.addView(sub);
        press(v,b->choose(spatial,false));return v;
    }
    private TextView link(String label,String url){
        TextView t=text(label,12,BLUE,false);t.setMinHeight(dp(38));t.setGravity(Gravity.CENTER);
        press(t,v->{
            try{activity.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
            catch(ActivityNotFoundException|SecurityException ex){Toast.makeText(activity,"没有可打开此链接的应用",Toast.LENGTH_SHORT).show();}
        });
        return t;
    }
    private void refresh(){
        if(dialog==null)return;
        detail.setText(status());
        boolean update=availability==Availability.SUPPORTED_APK_TOO_OLD;
        install.setText(update?"更新 AR 服务":"安装 AR 服务");
        install.setVisibility(update||availability==Availability.SUPPORTED_NOT_INSTALLED?View.VISIBLE:View.GONE);
    }
    private void choose(boolean spatial,boolean startInstall){
        auto=spatial;failure=null;firstUse=false;
        prefs.edit().putBoolean(AUTO,auto).putBoolean(NOTICE,true).apply();
        dialog.dismiss();
        if(startInstall&&request(true)==CV)Toast.makeText(activity,failure,Toast.LENGTH_SHORT).show();
        changed.run();
    }
    void show(boolean first){
        if(dialog!=null||activity.isFinishing()||activity.isDestroyed())return;
        firstUse=first;
        availability=check();
        Dialog d=dialog=new Dialog(activity,android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(21),dp(15),dp(21),dp(8));
        body.setBackground(box(0xff0b1825,0xff2b465a,17));
        LinearLayout head=new LinearLayout(activity);head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(first?"选择跟踪方式":"跟踪引擎",19,WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
        TextView close=text(first?"使用 OpenCV":"关闭",13,LIGHT,false);
        close.setMinHeight(dp(38));close.setMinWidth(dp(54));close.setGravity(Gravity.CENTER);
        press(close,v->d.cancel());head.addView(close);body.addView(head);
        detail=text("",13,BLUE,false);detail.setPadding(0,dp(3),0,dp(13));body.addView(detail);
        LinearLayout choices=new LinearLayout(activity);
        choices.addView(option(true,"自动融合","ARCore + OpenCV"),new LinearLayout.LayoutParams(0,-1,1));
        LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-1,1);right.setMarginStart(dp(10));
        choices.addView(option(false,"仅 OpenCV","不调用 AR 服务"),right);body.addView(choices);
        TextView note=text("两路定位一致时融合。ARCore 看不到卡片时，由 OpenCV 继续识别。",12,LIGHT,false);
        note.setPadding(0,dp(12),0,dp(8));body.addView(note);
        install=text("",13,INK,true);install.setMinHeight(dp(40));install.setGravity(Gravity.CENTER);
        install.setBackground(box(GOLD,0,10));press(install,v->choose(true,true));body.addView(install);
        TextView policy=text("融合模式使用 Google 提供的 Google Play AR 服务（ARCore）。该服务按 Google 隐私政策收集和处理数据。",12,LIGHT,false);
        policy.setPadding(0,dp(7),0,0);body.addView(policy);
        LinearLayout links=new LinearLayout(activity);
        links.addView(link("Google Play AR 服务",STORE),new LinearLayout.LayoutParams(0,-2,1));
        links.addView(link("Google 隐私政策","https://policies.google.com/privacy"),new LinearLayout.LayoutParams(0,-2,1));
        body.addView(links);
        ScrollView scroll=new ScrollView(activity);scroll.addView(body);d.setContentView(scroll);
        Window w=d.getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setDimAmount(.67f);
        w.getDecorView().setSystemUiVisibility(activity.getWindow().getDecorView().getSystemUiVisibility());
        d.setOnCancelListener(v->{if(firstUse)choose(false,false);});
        d.setOnDismissListener(v->{if(dialog==d){dialog=null;detail=null;install=null;}});
        refresh();d.show();
        w.setLayout(Math.min(dp(504),activity.getResources().getDisplayMetrics().widthPixels-dp(36)),-2);
        if(availability.isTransient())try{
            ArCoreApk.getInstance().checkAvailabilityAsync(activity,value->activity.runOnUiThread(()->{
                if(dialog==d){availability=value;refresh();}
            }));
        }catch(RuntimeException|LinkageError ignored){availability=Availability.UNKNOWN_ERROR;refresh();}
    }
    void destroy(){
        firstUse=false;
        if(dialog!=null){dialog.dismiss();dialog=null;}
    }
}
