package studio.luma.prism;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Live preview of the face's display profile; camera pose is held until editing ends. */
final class DisplayEditor extends FrameLayout {
    static final int INK=0xff081522,BRIGHT=0xfff0f7fd,ACCENT=0xffffca70,SOFT=0xffb4cde0;
    final Stage stage;
    final Projection spec;
    final MainActivity host;
    final LinearLayout panel;
    final LinearLayout tabs;
    final TextView[] selectors=new TextView[3];
    final TextView title;
    TextView wide,tall;
    private float[] p0={0,0},p1={0,0},here={0,0};
    private float sx,sy,sw,sh,span,centerX,centerY;
    int tab,handle;
    boolean moving;
    private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    DisplayEditor(MainActivity host,Stage s){
        super(host);this.host=host;stage=s;spec=s.layout;
        setVisibility(GONE);
        LinearLayout head=row();
        TextView cancel=action("取消",false,v->finish(false));
        TextView save=action("保存",true,v->finish(true));
        TextView reset=action("重置",false,v->{spec.reset();stage.updateLayout();select(tab);});
        title=caption("",12,BRIGHT);title.setShadowLayer(5,0,2,0xff06121a);
        head.addView(cancel,dp(65),dp(40));
        head.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        head.addView(reset,dp(65),dp(40));gap(head,6);head.addView(save,dp(70),dp(40));
        LayoutParams t=new LayoutParams(-1,dp(42),Gravity.TOP);t.setMargins(dp(16),dp(10),dp(16),0);addView(head,t);
        LinearLayout bottom=row();
        bottom.setBackground(bg(0xf0091726,0x598bbcd3,13));
        bottom.setPadding(dp(6),dp(5),dp(6),dp(5));
        tabs=row();
        String[] names={"尺寸","材质","闪卡"};
        for(int i=0;i<3;i++){
            final int idx=i;
            selectors[i]=action(names[i],false,v->select(idx));
            tabs.addView(selectors[i],new LinearLayout.LayoutParams(0,-1,1));
        }
        bottom.addView(tabs,new LinearLayout.LayoutParams(0,-1,.295f));gap(bottom,7);
        View line=new View(host);line.setBackgroundColor(0x55bbd9ed);bottom.addView(line,dp(1),dp(19));gap(bottom,6);
        panel=row();bottom.addView(panel,new LinearLayout.LayoutParams(0,-1,.705f));
        LayoutParams lower=new LayoutParams(-1,dp(52),Gravity.BOTTOM);lower.setMargins(dp(16),0,dp(16),dp(10));addView(bottom,lower);
    }
    private void gap(LinearLayout r,int amt){r.addView(new View(host),dp(amt),dp(1));}
    private LinearLayout row(){
        LinearLayout r=new LinearLayout(host);r.setOrientation(LinearLayout.HORIZONTAL);r.setGravity(Gravity.CENTER_VERTICAL);return r;
    }
    private GradientDrawable bg(int color,int border,int radius){
        GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(radius));
        if(border!=0)b.setStroke(Math.max(1,dp(.7f)),border);return b;
    }
    private TextView caption(String text,float size,int col){
        TextView v=new TextView(host);v.setText(text);v.setTextSize(size);v.setTextColor(col);
        v.setGravity(Gravity.CENTER);v.setSingleLine(true);v.setIncludeFontPadding(false);v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setAutoSizeTextTypeUniformWithConfiguration(8,(int)size,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        return v;
    }
    private void paintButton(TextView v,boolean picked,boolean subtle){
        v.setTextColor(picked?(subtle?ACCENT:INK):BRIGHT);
        v.setBackground(bg(picked?(subtle?0xff3c3325:ACCENT):0xd4142739,picked&&subtle?0x66ffcd79:0x256ca5ce,9));
    }
    private TextView action(String label,boolean picked,OnClickListener click){
        TextView v=caption(label,14,BRIGHT);paintButton(v,picked,false);v.setOnClickListener(click);v.setFocusable(true);
        return v;
    }
    private void item(View v,float weight){
        if(panel.getChildCount()>0)gap(panel,4);
        panel.addView(v,new LinearLayout.LayoutParams(0,-1,weight));
    }
    private TextView step(String text,boolean horizontal,float value){
        TextView v=action(text,false,z->{
            if(horizontal)spec.width+=value;else spec.height+=value;
            stage.updateLayout();values();
        });
        v.setContentDescription((value>0?"增大":"缩小")+(horizontal?"宽度":"高度"));return v;
    }
    private void values(){
        if(tab==0){
            wide.setText("宽 "+Math.round(spec.width*100)+"%");
            tall.setText("高 "+Math.round(spec.height*100)+"%");
        }
    }
    void open(int left,int top,int right,int bottom){
        setPadding(left,top,right,bottom);
        spec.adjusting=true;
        setVisibility(VISIBLE);select(0);stage.invalidate();
    }
    void finish(boolean commit){
        if(!spec.adjusting)return;
        if(commit)spec.save();else spec.load();
        spec.adjusting=false;moving=false;
        stage.updateLayout();setVisibility(GONE);
        host.displayClosed();
    }
    void select(int which){
        tab=which;panel.removeAllViews();
        for(int i=0;i<3;i++)paintButton(selectors[i],i==tab,false);
        if(tab==0){
            title.setText("拖动屏幕移动  ·  双指缩放  ·  拉动四角调宽高");
            wide=caption("",14,ACCENT);tall=caption("",14,ACCENT);
            item(step("−",true,-.05f),1);item(wide,1.6f);item(step("＋",true,.05f),1);
            item(step("−",false,-.05f),1);item(tall,1.6f);item(step("＋",false,.05f),1);
            values();return;
        }
        boolean panelStyle=tab==1;
        String[] names=panelStyle?new String[]{"原版","极光","琥珀","冰晶"}:new String[]{"关闭","彩虹","碎钻","星轨","鎏金"};
        title.setText(panelStyle?"屏幕材质  ·  仅应用于当前卡面":"卡面闪光  ·  右侧滑动调节强度");
        for(int i=0;i<names.length;i++){
            int index=i;
            TextView v=action(names[i],false,z->{
                if(panelStyle)spec.look=index;else spec.foil=index;
                stage.updateLayout();select(which);
            });
            paintButton(v,(panelStyle?spec.look:spec.foil)==i,true);
            item(v,1f);
        }
        if(!panelStyle){
            SeekBar strength=new SeekBar(host);strength.setMax(100);strength.setProgress(Math.round(spec.gloss*100));
            strength.setContentDescription("闪光强度");
            strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar s,int v,boolean user){
                    spec.gloss=v*.01f;title.setText("闪光强度  "+v+"%");stage.invalidate();
                }
                public void onStartTrackingTouch(SeekBar s){}
                public void onStopTrackingTouch(SeekBar s){}
            });item(strength,2.25f);
        }
    }
    private boolean at(float[] p,float x,float y){
        p[0]=x;p[1]=y;return spec.local(stage.sensorToView,p);
    }
    private void begin(MotionEvent e,int i){
        moving=at(p0,e.getX(i),e.getY(i));span=0;
        handle=spec.handleAt(e.getX(i),e.getY(i));
        sx=spec.dx;sy=spec.dy;sw=spec.width;sh=spec.height;
    }
    boolean touch(MotionEvent e){
        int a=e.getActionMasked();
        if(a==MotionEvent.ACTION_DOWN){begin(e,0);return true;}
        if(a==MotionEvent.ACTION_POINTER_DOWN&&e.getPointerCount()==2){
            begin(e,0);handle=-1;
            if(at(p1,e.getX(1),e.getY(1))){
                span=Math.max(1,(float)Math.hypot(p1[0]-p0[0],p1[1]-p0[1]));
                centerX=(p0[0]+p1[0])*.5f;centerY=(p0[1]+p1[1])*.5f;
            }
        }else if(a==MotionEvent.ACTION_POINTER_UP){
            if(e.getPointerCount()==2){begin(e,1-e.getActionIndex());handle=-1;}
            else moving=false;
        }else if(a==MotionEvent.ACTION_MOVE&&moving&&at(here,e.getX(),e.getY())){
            if(span>0&&e.getPointerCount()==2&&at(p1,e.getX(1),e.getY(1))){
                float r=(float)Math.hypot(p1[0]-here[0],p1[1]-here[1])/span;
                r=Projection.clamp(r,.4f/Math.min(sw,sh),1.8f/Math.max(sw,sh));
                spec.width=sw*r;spec.height=sh*r;
                spec.dx=sx+(here[0]+p1[0])*.5f-centerX+(1-r)*(centerX+17.6f-sx);
                spec.dy=sy+(here[1]+p1[1])*.5f-centerY+(1-r)*(centerY-sy);
            }else if(e.getPointerCount()==1){
                float dx=here[0]-p0[0],dy=here[1]-p0[1];
                if(handle<0){spec.dx=sx+dx;spec.dy=sy+dy;}
                else{
                    boolean left=handle==0||handle==3,top=handle<2;
                    spec.width=Projection.clamp(sw+(left?-dx:dx)/219.6f,.4f,1.8f);
                    spec.height=Projection.clamp(sh+(top?-dy:dy)/137,.4f,1.8f);
                    spec.dx=sx+(left?(sw-spec.width)*219.6f:0);
                    spec.dy=sy+(top?-1:1)*(spec.height-sh)*68.5f;
                }
            }
            stage.updateLayout();values();
        }else if(a==MotionEvent.ACTION_CANCEL||a==MotionEvent.ACTION_UP)moving=false;
        return true;
    }
}
