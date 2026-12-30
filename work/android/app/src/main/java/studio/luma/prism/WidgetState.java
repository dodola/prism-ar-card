package studio.luma.prism;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Locale;

/** Interaction geometry is shared by optical pointing, touch and the projected HUD. */
final class WidgetState {
    static final int FORMAT=0, WATCH=1, ZERO=2, FREEZE=3, RUN=4, RESET=5, SET=6,
        THREE=7, FIVE=8, TWENTY_FIVE=9, MINUS=10, CLEAR=11, PLUS=12, EDIT=13, PREV=14, NEXT=15;
    static final RectF[] BOX={
        new RectF(77,14.5f,119,38),
        new RectF(19,14.5f,68,39.5f), new RectF(73,14.5f,119,39.5f),
        new RectF(137,32,191,58),
        new RectF(19,34,78,59),new RectF(83,34,134,59),new RectF(139,34,191,59),
        new RectF(19,7,73,29),new RectF(78,7,132,29),new RectF(137,7,191,29),
        new RectF(19,23,65,58),new RectF(70,23,115,58),new RectF(120,23,191,58),
        new RectF(120,32,191,58),new RectF(19,32,65,58),new RectF(70,32,115,58)
    };
    private static final int[][] ACTIONS={{FORMAT},{WATCH,ZERO},{FREEZE},
            {RUN,RESET,SET,THREE,FIVE,TWENTY_FIVE},{MINUS,CLEAR,PLUS},{EDIT,PREV,NEXT}};
    private static final int[] PRESETS={3,5,25};
    private static final String STORE="prism.widgets";
    private static final int ICE=0xffe3f4ff, SKY=0xffa7c5dc, GOLD=0xffffca70, DARK=0xff102131;
    private final Context ctx;
    private final SharedPreferences prefs;
    private final HashMap<String,Timer> timers=new HashMap<>();
    private String face;
    private Dialog dialog;
    private int beforeClear=0;
    private long undoUntil=0;
    int count,notePage,notePages=1,pressed=-1;
    long pressTime,freezeTime;
    String note="";
    boolean military;
    Timer timer;
    public float cursorX,cursorY,progress;
    public int hover=-1;
    public boolean pointing;
    static final class Timer {
        long duration,remaining,deadline;
        Timer(long ms){set(ms);}
        void set(long ms){duration=remaining=ms;deadline=0;}
        long left(long now){
            if(deadline!=0){
                remaining=Math.max(0,deadline-now);
                if(remaining==0)deadline=0;
            }
            return remaining;
        }
        void toggle(long now){
            left(now);
            if(deadline!=0)deadline=0;
            else{
                if(remaining==0)remaining=duration;
                deadline=now+remaining;
            }
        }
    }
    WidgetState(Context c){
        ctx=c;prefs=c.getSharedPreferences(STORE,Context.MODE_PRIVATE);
        military=prefs.getBoolean("military",DateFormat.is24HourFormat(c));
        bind("preview");
    }
    void bind(String id){
        if(id==null || id.length()==0)id="preview";
        if(id.equals(face))return;
        face=id;freezeTime=0;undoUntil=0;pressed=hover=-1;pointing=false;progress=0;
        count=prefs.getInt("count."+face,0);note=prefs.getString("note."+face,"");
        notePage=0;notePages=1;
        timer=timers.get(face);
        if(timer==null){
            timer=new Timer(prefs.getLong("duration."+face,5*60000L));
            timers.put(face,timer);
        }
    }
    static void remove(Context ctx,String id){
        ctx.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit()
                .remove("count."+id).remove("note."+id).remove("duration."+id).apply();
    }
    boolean dialogOpen(){return dialog!=null && dialog.isShowing();}
    boolean undo(long t){return t<undoUntil;}
    int hit(int page,float x,float y){
        if(page<0||page>=ACTIONS.length||dialogOpen())return -1;
        if(page==0){
            float dx=x-159.5f,dy=y-26;
            if(dx*dx+dy*dy<34*34)return FORMAT;
        }
        for(int id:ACTIONS[page]){
            if(!BOX[id].contains(x,y))continue;
            if(id==PREV && notePage<=0 || id==NEXT && notePage>=notePages-1)return -1;
            if(id==MINUS && count==0 || id==PLUS && count>=9999)return -1;
            if(id==CLEAR && count==0 && !undo(SystemClock.elapsedRealtime()))return -1;
            return id;
        }
        return -1;
    }
    void activate(Stage stage,int button){
        if(dialogOpen() || stage.page<0 || stage.page>=ACTIONS.length)return;
        boolean valid=false;
        for(int action:ACTIONS[stage.page])if(button==action){valid=true;break;}
        if(!valid)return;
        long now=SystemClock.elapsedRealtime();
        pressed=button;pressTime=now;
        switch(button){
            case FORMAT:
                military=!military;
                prefs.edit().putBoolean("military",military).apply();break;
            case WATCH:stage.toggle();break;
            case ZERO:stage.zero();break;
            case FREEZE:freezeTime=freezeTime==0?now:0;break;
            case RUN:timer.toggle(now);break;
            case RESET:timer.set(timer.duration);break;
            case SET:edit(stage,false);break;
            case THREE:case FIVE:case TWENTY_FIVE:
                duration(face,PRESETS[button-THREE]*60000L);break;
            case MINUS:case CLEAR:case PLUS:
                if(button==CLEAR){
                    if(undo(now)){count=beforeClear;undoUntil=0;}
                    else if(count>0){beforeClear=count;count=0;undoUntil=now+4500;}
                }else{
                    count=Math.max(0,Math.min(9999,count+(button==PLUS?1:-1)));
                    undoUntil=0;
                }
                prefs.edit().putInt("count."+face,count).apply();break;
            case EDIT:edit(stage,true);break;
            case PREV:notePage=Math.max(0,notePage-1);break;
            case NEXT:notePage=Math.min(notePages-1,notePage+1);break;
        }
        stage.invalidate();
    }
    private void duration(String id,long ms){
        Timer target=timers.get(id);
        if(target!=null)target.set(ms);
        prefs.edit().putLong("duration."+id,ms).apply();
    }
    void cancel(){
        if(dialog!=null)dialog.dismiss();
        dialog=null;
    }
    private int dp(float n){return Math.round(n*ctx.getResources().getDisplayMetrics().density);}
    private GradientDrawable panel(int fill,int stroke,int radius){
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(radius));d.setColor(fill);
        if(stroke!=0)d.setStroke(Math.max(1,dp(.6f)),stroke);
        return d;
    }
    private TextView title(String text,int size,int color){
        TextView v=new TextView(ctx);
        v.setTextSize(size);v.setTextColor(color);v.setText(text);v.setIncludeFontPadding(false);
        return v;
    }
    private EditText field(String text,boolean memo){
        EditText e=new EditText(ctx);
        e.setBackground(panel(0xff0b1824,0x557faed3,9));e.setTextColor(ICE);
        e.setHintTextColor(SKY);e.setPadding(dp(14),dp(9),dp(14),dp(9));
        e.setTextSize(memo?15:21);
        e.setInputType(memo?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE:
                InputType.TYPE_CLASS_NUMBER);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(memo?240:2)});
        e.setGravity(memo?Gravity.START|Gravity.TOP:Gravity.CENTER);
        e.setSingleLine(!memo);
        e.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setText(text);e.setSelection(e.length());
        if(!memo){e.setSelectAllOnFocus(true);e.setTypeface(Typeface.MONOSPACE);}
        return e;
    }
    private static int number(EditText field){
        String value=field.getText().toString();
        if(value.isEmpty())return 0;
        try{return Integer.parseInt(value);}catch(NumberFormatException ex){return -1;}
    }
    private void edit(Stage stage,boolean memo){
        if(ctx instanceof Activity && ((Activity)ctx).isFinishing())return;
        // The target may leave the camera while typing. Commit to the original face only.
        final String owner=face;
        Dialog d=new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box=new LinearLayout(ctx);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(17),dp(9),dp(17),dp(15));box.setBackground(panel(DARK,0x558bbfdc,15));
        LinearLayout top=new LinearLayout(ctx);top.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading=title(memo?"卡片便签":"倒计时长",17,ICE);heading.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        TextView close=title("取消",14,SKY);close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v->d.dismiss());top.addView(close,dp(62),dp(44));
        TextView save=title(memo?"保存":"设定",14,DARK);
        save.setTypeface(Typeface.DEFAULT_BOLD);save.setGravity(Gravity.CENTER);
        save.setBackground(panel(GOLD,0,9));top.addView(save,dp(68),dp(36));
        box.addView(top,-1,dp(46));
        TextView caption=title(memo?"仅保存在当前卡面，最多 240 字":"可设置 1 秒至 99 分 59 秒",12,SKY);
        box.addView(caption,-1,dp(25));
        EditText first=field(memo?note:String.format(Locale.US,"%02d",timer.duration/60000),memo);
        EditText second=memo?null:field(String.format(Locale.US,"%02d",timer.duration/1000%60),false);
        if(memo){
            first.setHint("写下要随卡片显示的内容");first.setContentDescription("便签正文");
            box.addView(first,-1,dp(86));
        }else{
            LinearLayout fields=new LinearLayout(ctx);fields.setGravity(Gravity.CENTER);
            first.setContentDescription("分钟");second.setContentDescription("秒");
            first.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_ACTION_NEXT);
            second.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_ACTION_DONE);
            fields.addView(first,new LinearLayout.LayoutParams(0,dp(51),1));
            fields.addView(title("   分",15,ICE),dp(49),-2);
            fields.addView(second,new LinearLayout.LayoutParams(0,dp(51),1));
            fields.addView(title("   秒",15,ICE),dp(38),-2);box.addView(fields,-1,dp(58));
            second.setOnEditorActionListener((v,action,event)->{
                if(action==EditorInfo.IME_ACTION_DONE){save.performClick();return true;}
                return false;
            });
        }
        save.setOnClickListener(v->{
            if(memo){
                String value=first.getText().toString().trim();
                prefs.edit().putString("note."+owner,value).apply();
                if(face.equals(owner)){note=value;notePage=0;}
            }else{
                int m=number(first),s=number(second);
                if(m<0||m>99||s<0||s>59||m+s==0){
                    caption.setText("请输入有效时间，秒数为 0 至 59，总时长至少 1 秒");
                    caption.setTextColor(GOLD);return;
                }
                duration(owner,(m*60L+s)*1000);
            }
            d.dismiss();
        });
        android.widget.ScrollView scroll=new android.widget.ScrollView(ctx);
        scroll.addView(box);d.setContentView(scroll);
        Window win=d.getWindow();
        win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        win.setDimAmount(.64f);
        d.setOnDismissListener(ignored->{if(dialog==d)dialog=null;stage.invalidate();});
        dialog=d;d.show();
        win.setLayout(Math.min(dp(460),Math.round(ctx.getResources().getDisplayMetrics().widthPixels*.87f)),
            WindowManager.LayoutParams.WRAP_CONTENT);
    }
}
