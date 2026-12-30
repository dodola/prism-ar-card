package studio.luma.prism;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Local-only face management, photo acquisition and four-point registration. */
final class CardLibrary {
    private static final int DARK=0xff0b1520,PANEL=0xff112231,BASE=0xff172c3d,LINE=0xff30495d;
    private static final int FG=0xfff2f8ff,SOFT=0xffbbd2e3,GOLD=0xffffc876,ACCENT=0xff98e7df,RED=0xffff9f93;
    private static final int MATCH=ViewGroup.LayoutParams.MATCH_PARENT,WRAP=ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int LIST=0,LOADING=1,CROP=2,REVIEW=3;
    private static final String[] MODES={"时钟","秒表","扫描","倒计时","计数器","便签"};
    private final MainActivity host;
    private final Context app;
    private final Typeface mono;
    private final ExecutorService io=Executors.newSingleThreadExecutor(r->new Thread(r,"prism.cards"));
    private final LruCache<String,Bitmap> thumbs=new LruCache<>(20);
    private Dialog window;
    private LinearLayout shell;
    private List<CardStore.Face> faces;
    private String selectedId="m5-front";
    private CardStore.Face parent;
    private CropView crop;
    private Bitmap original,rectified;
    private String nameDraft;
    private String pluginDraft;
    private String status;
    private int step,revision,quality,assigned;
    private boolean writing,disposed,cameraSource;
    private EditText nameInput;

    CardLibrary(MainActivity host){
        this.host=host;app=host.getApplicationContext();
        mono=Typeface.createFromAsset(host.getAssets(),"ShareTechMono-Regular.ttf");
    }
    private int dp(float v){return Math.round(v*host.getResources().getDisplayMetrics().density);}
    private boolean narrow(){return host.getResources().getConfiguration().screenWidthDp<680;}
    private boolean shortView(){return host.getResources().getConfiguration().screenHeightDp<380;}
    private boolean valid(){return !disposed&&!host.isFinishing()&&!host.isDestroyed();}
    boolean isShowing(){return window!=null&&window.isShowing();}
    private boolean active(int rev){return valid()&&isShowing()&&revision==rev;}
    private void hint(String msg){if(valid())Toast.makeText(host,msg,Toast.LENGTH_LONG).show();}
    private void hideIme(){
        if(window==null||window.getWindow()==null)return;
        InputMethodManager im=(InputMethodManager)host.getSystemService(Context.INPUT_METHOD_SERVICE);
        if(im!=null)im.hideSoftInputFromWindow(window.getWindow().getDecorView().getWindowToken(),0);
    }
    private GradientDrawable fill(int color,int stroke,float r){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(r));
        if(stroke!=0)bg.setStroke(Math.max(1,dp(.85f)),stroke);
        return bg;
    }
    private void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    private LinearLayout group(boolean vertical){
        LinearLayout g=new LinearLayout(host);
        g.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        g.setGravity(vertical?Gravity.START:Gravity.CENTER_VERTICAL);
        return g;
    }
    private <V extends View> V add(LinearLayout g,V v,int w,int h,float weight,int gap){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h,weight);
        if(g.getOrientation()==LinearLayout.VERTICAL)p.topMargin=dp(gap);
        else p.setMarginStart(dp(gap));
        g.addView(v,p);return v;
    }
    private <V extends View> V block(LinearLayout g,V v,int gap){return add(g,v,MATCH,WRAP,0,gap);}
    private void spacer(LinearLayout row){add(row,new Space(host),0,1,1,0);}
    private TextView text(String title,float sp,int color,boolean bold){
        TextView t=new TextView(host);
        t.setText(title);t.setTextColor(color);t.setTextSize(sp);
        t.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        t.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);t.setIncludeFontPadding(false);
        return t;
    }
    private TextView single(String title,float sp,int color,boolean bold){
        TextView t=text(title,sp,color,bold);
        t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    private TextView cap(String title){
        TextView t=single(title,11,GOLD,false);t.setTypeface(mono);t.setLetterSpacing(.065f);return t;
    }
    private TextView button(String label,int tint,Runnable action){
        int color=tint==DARK?DARK:tint;
        TextView t=single(label,narrow()?12:13,color,tint==DARK||tint==GOLD);
        t.setGravity(Gravity.CENTER);pad(t,narrow()?8:13,0);t.setMinHeight(dp(42));
        t.setFocusable(true);t.setClickable(true);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x34ffffff),
                fill(tint==DARK?GOLD:tint==GOLD?0xff393127:BASE,tint==DARK?0:tint==GOLD?0xffac844b:LINE,10),null));
        t.setOnClickListener(v->{if(!writing)action.run();});
        return t;
    }
    private void symbol(TextView t,String key,int tint){
        if(narrow())return;
        t.setCompoundDrawables(new Symbol(key,tint,dp(18)),null,null,null);
        t.setCompoundDrawablePadding(dp(7));
    }
    private LinearLayout scroll(LinearLayout owner,int gap,float weight){
        ScrollView s=add(owner,new ScrollView(host),0,MATCH,weight,gap);
        s.setFillViewport(true);s.setVerticalScrollBarEnabled(true);
        LinearLayout body=group(true);
        s.addView(body,new ScrollView.LayoutParams(MATCH,WRAP));
        return body;
    }
    private ImageView image(){
        ImageView v=new ImageView(host);v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setBackground(fill(0xff08131d,LINE,12));pad(v,7,7);
        return v;
    }
    private void open(){
        if(isShowing())return;
        window=new Dialog(host,android.R.style.Theme_Material_NoActionBar){
            @Override public void onBackPressed(){CardLibrary.this.back();}
            @Override public void onWindowFocusChanged(boolean focus){
                super.onWindowFocusChanged(focus);
                if(focus&&getWindow()!=null)immersive(getWindow());
            }
        };
        Window w=window.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(DARK));
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|
                           WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(Build.VERSION.SDK_INT>=28){
            WindowManager.LayoutParams a=w.getAttributes();
            a.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
            w.setAttributes(a);
        }
        shell=group(true);shell.setBackgroundColor(DARK);
        window.setContentView(shell,new ViewGroup.LayoutParams(MATCH,MATCH));
        window.setCanceledOnTouchOutside(false);
        window.setTitle("棱镜 AR · 卡片库");
        immersive(w);window.show();
        w.setLayout(MATCH,MATCH);
    }
    private void immersive(Window w){
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|
            View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }
    private void close(){
        revision++;
        hideIme();
        if(window!=null)window.dismiss();
        window=null;shell=null;
        crop=null;original=null;rectified=null;nameInput=null;
    }
    void dismiss(){
        disposed=true;
        close();io.shutdown();thumbs.evictAll();
    }
    void show(){
        if(!valid()||writing)return;
        open();
        gallery();
    }
    boolean back(){
        if(!isShowing())return false;
        if(writing)return true;
        if(step==REVIEW){
            if(nameInput!=null)nameDraft=nameInput.getText().toString();
            hideIme();reviewCrop();
        }else if(step==LIST){
            close();host.libraryClosed();
        }else gallery();
        return true;
    }
    private LinearLayout header(int now,String title,String sub){
        ++revision;step=now;
        shell.removeAllViews();
        int margin=narrow()?12:20;
        shell.setPadding(dp(margin),dp(shortView()?5:10),dp(margin),dp(shortView()?7:14));
        LinearLayout top=add(shell,group(false),MATCH,dp(46),0,0);
        TextView back=button(now==LIST?"返回":"上一步",SOFT,this::back);
        symbol(back,"back",SOFT);add(top,back,WRAP,WRAP,0,0);
        add(top,single(title,narrow()?16:19,FG,true),WRAP,WRAP,0,13);
        if(!narrow())add(top,cap(sub),WRAP,WRAP,0,12);
        spacer(top);
        return top;
    }
    private LinearLayout content(){
        return add(shell,group(false),MATCH,0,1,shortView()?5:12);
    }
    private void readThumb(CardStore.Face f,ImageView v){
        v.setContentDescription(f.name+(f.back?"背面":"正面"));
        Bitmap cached=thumbs.get(f.id);
        if(cached!=null){v.setImageBitmap(cached);return;}
        int rev=revision;v.setTag(f.id);
        io.execute(()->{
            Bitmap bmp=thumbs.get(f.id);
            if(bmp==null)bmp=f.load(app,4);
            if(bmp==null)return;
            thumbs.put(f.id,bmp);
            Bitmap loaded=bmp;
            host.runOnUiThread(()->{if(active(rev)&&f.id.equals(v.getTag()))v.setImageBitmap(loaded);});
        });
    }
    private String side(CardStore.Face face){return face.back?"背面":"正面";}
    private void gallery(){
        original=null;rectified=null;crop=null;nameInput=null;parent=null;
        faces=CardStore.list(app);
        int selected=0;
        for(int i=0;i<faces.size();i++)if(faces.get(i).id.equals(selectedId))selected=i;
        CardStore.Face current=faces.get(selected);selectedId=current.id;
        LinearLayout head=header(LIST,"卡片库","LOCAL  /  "+faces.size()+" FACES");
        TextView album=button("相册导入",FG,()->source(null,false));
        add(head,album,WRAP,WRAP,0,6);
        TextView photo=button("拍照录入",DARK,()->source(null,true));
        symbol(photo,"camera",DARK);add(head,photo,WRAP,WRAP,0,8);
        LinearLayout row=content();
        LinearLayout column=add(row,group(true),0,MATCH,.32f,0);
        ListView list=add(column,new ListView(host),MATCH,0,1,0);
        TextView legacy=button(narrow()?"经典双码":"经典双码 · 查看样机",SOFT,()->{close();host.previewFace(null);});
        legacy.setContentDescription("经典双码 · 查看样机");block(column,legacy,8);
        list.setDivider(new ColorDrawable(DARK));list.setDividerHeight(dp(7));
        list.setCacheColorHint(Color.TRANSPARENT);list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setVerticalScrollBarEnabled(true);
        final List<CardStore.Face> entries=faces;
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return entries.size();}
            public CardStore.Face getItem(int n){return entries.get(n);}
            public long getItemId(int n){return n;}
            public View getView(int n,View old,ViewGroup owner){
                CardStore.Face f=getItem(n);
                boolean chosen=selectedId.equals(f.id);
                LinearLayout card=group(false);
                card.setMinimumHeight(dp(66));pad(card,9,7);
                card.setBackground(fill(chosen?0xff233c50:PANEL,chosen?GOLD:LINE,11));
                ImageView v=add(card,image(),dp(narrow()?33:41),dp(53),0,0);
                pad(v,2,2);readThumb(f,v);
                LinearLayout col=add(card,group(true),0,WRAP,1,9);
                block(col,single(f.name,14,chosen?GOLD:FG,true),0);
                String action=actionName(f);
                block(col,single(side(f)+"  ·  "+action,11,SOFT,false),5);
                card.setSelected(chosen);
                card.setContentDescription(f.name+" "+side(f)+" "+action+(chosen?" 已选中":""));
                return card;
            }
        });
        list.setOnItemClickListener((a,v,i,k)->{if(!writing){selectedId=entries.get(i).id;gallery();}});
        if(selected>1)list.setSelection(Math.max(0,selected-1));
        LinearLayout panel=scroll(row,narrow()?9:16,.68f);
        panel.setBackground(fill(PANEL,LINE,14));pad(panel,narrow()?11:17,shortView()?10:16);
        LinearLayout title=block(panel,group(false),0);
        add(title,single(current.name+" · "+side(current),narrow()?15:18,FG,true),0,WRAP,1,0);
        if(current.builtIn)add(title,cap("M5  /  DEMO"),WRAP,dp(32),0,6);
        else{
            add(title,button("改名",SOFT,()->rename(current)),WRAP,WRAP,0,5);
            add(title,button("删除",RED,()->remove(current)),WRAP,WRAP,0,6);
        }
        assigned=current.page;
        pluginDraft=ExtensionShelf.binding(app,current.id);
        modeButtons(panel,current);
        LinearLayout actions=block(panel,group(false),shortView()?8:14);
        boolean hasBack=false;
        for(CardStore.Face f:faces)if(f.group.equals(current.group)&&f.back)hasBack=true;
        if(!current.back&&!hasBack)
            add(actions,button("录入背面",GOLD,()->chooseBack(current)),0,WRAP,1,0);
        else{
            TextView flip=button(current.back?"切到正面":"切到背面",SOFT,()->{
                selectedId=current.group+(current.back?"-front":"-back");gallery();
            });
            add(actions,flip,0,WRAP,1,0);
        }
        TextView peek=button("预览卡面",DARK,()->{close();host.previewFace(current);});
        symbol(peek,"eye",DARK);add(actions,peek,0,WRAP,1,8);
        block(panel,text("所有卡面自动识别。照片只保存在本机。",11,SOFT,false),11);
    }
    private String actionName(CardStore.Face face){
        String id=ExtensionShelf.binding(app,face.id);
        PluginPack installed=id==null?null:PluginStore.get(app,id);
        return installed==null?MODES[face.page]:installed.name;
    }
    private void styleChoice(TextView choice){
        PluginPack pack=pluginDraft==null?null:PluginStore.get(app,pluginDraft);
        boolean on=pack!=null;
        String caption=on?"插件 · "+pack.name:"选择插件";
        choice.setSelected(on);choice.setText(caption+"  ▾");
        choice.setContentDescription(caption+"，打开插件选择");
        choice.setTextColor(on?GOLD:SOFT);
        choice.setBackground(new RippleDrawable(ColorStateList.valueOf(0x36ffffff),
                fill(on?0xff3b3124:BASE,on?GOLD:LINE,9),null));
    }
    private void choosePlugin(CardStore.Face current,TextView[] modes,TextView dropdown){
        hideIme();
        List<PluginStore.Info> packs=PluginStore.list(app);
        if(packs.isEmpty()){
            hint("还没有插件。请在主画面打开「插件」，导入 JSON 文件。");
            return;
        }
        String[] items=new String[packs.size()+1];
        items[0]="内置功能 · "+MODES[assigned];
        int checked=0;
        for(int i=0;i<packs.size();i++){
            PluginStore.Info p=packs.get(i);
            items[i+1]=p.name+"   v"+p.version;
            if(p.id.equals(pluginDraft))checked=i+1;
        }
        new AlertDialog.Builder(host).setTitle("识别此面后打开")
            .setSingleChoiceItems(items,checked,(d,which)->{
                d.dismiss();
                String id=which==0?null:packs.get(which-1).id;
                if(TextUtils.equals(pluginDraft,id))return;
                pluginDraft=id;
                if(current==null){
                    styleChoice(dropdown);styleModes(modes);
                }else{
                    ExtensionShelf.bind(app,current.id,id);
                    host.cardsChanged();gallery();
                }
            }).setNegativeButton("取消",null).show();
    }
    private void modeButtons(LinearLayout root,CardStore.Face current){
        TextView[] buttons=new TextView[MODES.length];
        LinearLayout header=block(root,group(false),shortView()?4:8);
        add(header,single("识别后打开",12,SOFT,false),WRAP,WRAP,0,0);
        TextView dropdown=add(header,button("选择插件",SOFT,()->{}),0,WRAP,1,10);
        dropdown.setMinHeight(dp(39));pad(dropdown,6,0);
        dropdown.setOnClickListener(v->{if(!writing)choosePlugin(current,buttons,dropdown);});
        styleChoice(dropdown);
        if(current!=null){
            float mm=CardStore.widthMm(host,current);
            String label=mm>0?formatWidth(mm)+" mm":"图宽 · 自动";
            TextView width=add(header,button(label,mm>0?ACCENT:SOFT,()->measure(current)),WRAP,WRAP,0,7);
            width.setContentDescription("设置图案实宽，"+(mm>0?formatWidth(mm)+" 毫米":"自动估算"));
            width.setMinHeight(dp(39));pad(width,9,0);
        }
        for(int j=0;j<2;j++){
            LinearLayout line=block(root,group(false),7);
            for(int k=0;k<3;k++){
                int i=j*3+k;
                buttons[i]=add(line,button(MODES[i],SOFT,()->{
                    if(assigned==i&&pluginDraft==null)return;
                    assigned=i;pluginDraft=null;
                    styleChoice(dropdown);styleModes(buttons);
                    if(current!=null)write(()->{
                        CardStore.Face next=current.page==i?current:CardStore.edit(app,current,current.name,i);
                        ExtensionShelf.bind(app,current.id,null);
                        return next;
                    },false);
                }),0,WRAP,1,k==0?0:7);
            }
        }
        styleModes(buttons);
    }
    private void styleModes(TextView[] buttons){
        for(int j=0;j<buttons.length;j++){
            boolean on=pluginDraft==null&&assigned==j;TextView t=buttons[j];
            t.setSelected(on);t.setTextColor(on?GOLD:SOFT);t.setText(MODES[j]);
            pad(t,2,0);
            t.setTypeface(on?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
            t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x38ffffff),
                    fill(on?0xff3b3124:BASE,on?GOLD:LINE,9),null));
        }
    }
    private EditText nameField(String initial){
        EditText field=new EditText(host);
        field.setSingleLine(true);field.setTextSize(15);field.setTextColor(FG);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(22)});
        field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_ACTION_DONE);
        field.setBackground(fill(0xff091623,LINE,10));field.setMinHeight(dp(44));pad(field,12,6);
        field.setHint("输入卡片名称");field.setHintTextColor(SOFT);
        field.setText(initial);field.setSelectAllOnFocus(true);field.setContentDescription("卡片名称");
        return field;
    }
    private String formatWidth(float mm){
        return new java.math.BigDecimal(Float.toString(mm)).stripTrailingZeros().toPlainString();
    }
    private void measure(CardStore.Face f){
        float mm=CardStore.widthMm(host,f);
        EditText field=nameField(mm>0?formatWidth(mm):"");
        field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setHint("留空自动估算");field.setContentDescription("左右裁切边之间的实际宽度，毫米");
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(9)});
        LinearLayout body=group(true);
        body.setPadding(dp(20),dp(8),dp(20),dp(4));
        block(body,text("量取录入图案从左到右的实际宽度。只录入了标志时，量标志本身即可。此值供 ARCore 定位使用。",13,SOFT,false),0);
        block(body,field,10);
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle("图案实宽（毫米）")
                .setView(body).setNegativeButton("取消",null)
                .setNeutralButton("自动估算",(d,w)->saveWidth(f,0))
                .setPositiveButton("保存",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=field.getText().toString().trim().replace(',','.');
            float width=0;
            if(!value.isEmpty()){
                try{width=Float.parseFloat(value);}catch(NumberFormatException ignored){}
                if(!(width>0&&Float.isFinite(width))){field.setError("请填写大于零的宽度，或留空");return;}
            }
            dialog.dismiss();saveWidth(f,width);
        }));
        dialog.show();
    }
    private void saveWidth(CardStore.Face f,float width){
        CardStore.widthMm(host,f,width);
        host.cardsChanged();gallery();
    }
    private void rename(CardStore.Face f){
        EditText field=nameField(f.name);
        LinearLayout body=group(true);
        body.setPadding(dp(20),dp(10),dp(20),dp(4));
        block(body,field,0);
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle("更改卡片名称")
                .setView(body).setNegativeButton("取消",null)
                .setPositiveButton("保存",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String name=field.getText().toString().trim();
            if(name.isEmpty()){field.setError("请填写卡片名称");return;}
            dialog.dismiss();edit(f,name,f.page);
        }));
        dialog.show();
    }
    private void chooseBack(CardStore.Face f){
        new AlertDialog.Builder(host).setTitle("录入背面 · "+f.name)
                .setItems(new String[]{"拍摄背面","从相册选择"},(d,i)->source(f,i==0))
                .setNegativeButton("取消",null).show();
    }
    private void remove(CardStore.Face f){
        String scope=f.back?"只删除背面，保留正面。":"正面和已录入的背面都会删除。";
        new AlertDialog.Builder(host).setTitle("删除「"+f.name+"」"+(f.back?"背面":"")+"？")
            .setMessage(scope+"对应的便签、计数、倒计时、显示设置和插件记录也会清除。")
            .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->write(()->{
                CardStore.delete(app,f);

                return null;
            },false)).show();
    }
    private void edit(CardStore.Face f,String name,int page){
        write(()->CardStore.edit(app,f,name,page),false);
    }
    private interface Update {CardStore.Face apply() throws IOException;}
    private void write(Update update,boolean preview){
        if(writing)return;
        writing=true;
        io.execute(()->{
            try{
                CardStore.Face value=update.apply();
                host.runOnUiThread(()->{
                    writing=false;if(!valid())return;
                    if(value!=null)selectedId=value.id;else thumbs.evictAll();
                    host.cardsChanged();
                    if(preview&&value!=null){
                        close();host.previewFace(value);hint("已保存到卡片库，开启相机即可识别");
                    }else if(isShowing())gallery();
                });
            }catch(IOException|RuntimeException e){
                host.runOnUiThread(()->{
                    writing=false;
                    if(valid()){
                        if(step==LIST&&isShowing())gallery();
                        hint("没有保存成功，请检查可用空间后重试");
                    }
                });
            }
        });
    }
    private void source(CardStore.Face owner,boolean photo){
        parent=owner;cameraSource=photo;
        close();
        try{
            if(photo)host.takeCardPhoto();else host.pickCardPhoto();
        }catch(RuntimeException e){cancelInput();hint("无法打开，请换一种录入方式");}
    }
    void cancelInput(){
        if(valid()&&!isShowing())show();
    }
    void onCaptured(Bitmap oriented){
        if(oriented==null){cancelInput();return;}
        prepare(oriented,null);
    }
    void onPicked(Uri uri){
        if(uri==null){cancelInput();return;}
        prepare(null,uri);
    }
    private Bitmap fromUri(Uri uri)throws IOException{
        if(!"content".equals(uri.getScheme()))throw new IOException();
        int orient=1;
        try(InputStream stream=app.getContentResolver().openInputStream(uri)){
            if(stream!=null)orient=new ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
        }catch(IOException|RuntimeException ignored){}
        BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;
        try(InputStream stream=app.getContentResolver().openInputStream(uri)){
            BitmapFactory.decodeStream(stream,null,opt);
        }
        if(opt.outWidth<1||opt.outHeight<1)throw new IOException();
        opt.inJustDecodeBounds=false;opt.inSampleSize=1;
        while(Math.max(opt.outWidth,opt.outHeight)/opt.inSampleSize>2200)opt.inSampleSize*=2;
        opt.inMutable=true;opt.inPreferredConfig=Bitmap.Config.ARGB_8888;opt.inScaled=false;
        Bitmap src;
        try(InputStream stream=app.getContentResolver().openInputStream(uri)){
            src=BitmapFactory.decodeStream(stream,null,opt);
        }
        if(src==null)throw new IOException();
        Matrix m=new Matrix();
        switch(orient){
            case 2:m.setScale(-1,1);break;
            case 3:m.setRotate(180);break;
            case 4:m.setScale(1,-1);break;
            case 5:m.setRotate(90);m.postScale(-1,1);break;
            case 6:m.setRotate(90);break;
            case 7:m.setRotate(-90);m.postScale(-1,1);break;
            case 8:m.setRotate(-90);break;
        }
        return m.isIdentity()?src:Bitmap.createBitmap(src,0,0,src.getWidth(),src.getHeight(),m,true);
    }
    private int waitFor(String message){
        header(LOADING,"录入卡片","LOCAL  /  PROCESSING");
        LinearLayout c=add(shell,group(true),MATCH,0,1,0);c.setGravity(Gravity.CENTER);
        ProgressBar p=add(c,new ProgressBar(host),dp(36),dp(36),0,0);
        p.setIndeterminateTintList(ColorStateList.valueOf(GOLD));
        add(c,text(message,14,SOFT,false),WRAP,WRAP,0,12);
        return revision;
    }
    private void prepare(Bitmap captured,Uri uri){
        if(!valid())return;
        open();
        int rev=waitFor("正在查找卡片边缘…");
        io.execute(()->{
            try{
                Bitmap input=captured!=null?captured:fromUri(uri);
                if(Math.min(input.getWidth(),input.getHeight())<74||Math.max(input.getWidth(),input.getHeight())<136)
                    throw new IOException();
                Bitmap bmp=input.getConfig()==Bitmap.Config.ARGB_8888?input:input.copy(Bitmap.Config.ARGB_8888,true);
                float[] quad=new float[8];
                boolean detected=Engine.corners(bmp,quad)&&CropView.valid(quad);
                host.runOnUiThread(()->{
                    if(!active(rev))return;
                    original=bmp;
                    crop=new CropView(host,bmp,detected?quad:null);
                    if(uri!=null){
                        crop.reset(true);
                        status="默认使用整张图。照片含背景时，请对齐卡角。";
                    }else status=detected?"已找到边缘，拖动圆点微调":"拖动四个圆点，分别对齐卡角";
                    nameDraft=parent==null?"我的卡片 "+nextIndex():parent.name;
                    assigned=parent==null?0:2;
                    pluginDraft=null;
                    reviewCrop();
                });
            }catch(IOException|RuntimeException|OutOfMemoryError e){
                host.runOnUiThread(()->{
                    if(active(rev)){gallery();hint("无法读取清晰的卡面，请换一张照片");}
                });
            }
        });
    }
    private int nextIndex(){
        List<CardStore.Face> all=CardStore.list(app);
        int n=1;boolean found=true;
        while(found){
            found=false;
            for(CardStore.Face f:all)if(f.name.equals("我的卡片 "+n)){found=true;n++;break;}
        }
        return n;
    }
    private void reviewCrop(){
        LinearLayout top=header(CROP,parent==null?"对齐正面":"对齐背面","01  /  02");
        add(top,button(cameraSource?"重新拍摄":"重新选图",SOFT,()->source(parent,cameraSource)),WRAP,WRAP,0,5);
        add(top,button("下一步",DARK,this::rectify),WRAP,WRAP,0,8);
        LinearLayout row=content();
        if(crop.getParent() instanceof ViewGroup)((ViewGroup)crop.getParent()).removeView(crop);
        add(row,crop,0,MATCH,.64f,0);crop.setBackground(fill(PANEL,LINE,13));
        LinearLayout tools=scroll(row,narrow()?10:18,.36f);
        tools.setGravity(Gravity.CENTER_VERTICAL);pad(tools,3,5);
        block(tools,text(status,15,GOLD,true),0);
        block(tools,text("只框住同一平面上的固定图案，正向朝上。透明包装尽量只选印刷区，避开反光、盒盖和背景。",12,SOFT,false),8);
        LinearLayout buttons=block(tools,group(false),18);
        add(buttons,button("旋转 90°",FG,crop::rotate),0,WRAP,1,0);
        add(buttons,button("整张图",FG,()->crop.reset(true)),0,WRAP,1,7);
        block(tools,button(crop.hasProposal()?"使用检测到的边框":"向内缩一圈",SOFT,()->crop.reset(false)),8);
    }
    private void rectify(){
        Bitmap bitmap=original;
        float[] pts=crop.vertices();
        int rev=waitFor("正在校正透视并检查图案…");
        io.execute(()->{
            try{
                Bitmap card=CropView.rectify(bitmap,pts);
                int score=card==null?0:Engine.quality(card);
                host.runOnUiThread(()->{
                    if(!active(rev))return;
                    if(score<25){
                        status=card==null?"选区太小或太窄，请靠近拍摄":"图案特征不足，请选更多细节或重新拍摄";
                        reviewCrop();return;
                    }
                    rectified=card;quality=score;reviewCard();
                });
            }catch(RuntimeException|OutOfMemoryError e){
                host.runOnUiThread(()->{
                    if(active(rev)){status="校正失败，请调整选区";reviewCrop();}
                });
            }
        });
    }
    private void reviewCard(){
        LinearLayout top=header(REVIEW,parent==null?"保存正面":"保存背面","02  /  02");
        add(top,button("保存并预览",DARK,this::save),WRAP,WRAP,0,8);
        LinearLayout row=content();
        LinearLayout picture=add(row,group(true),0,MATCH,.39f,0);
        ImageView thumb=add(picture,image(),MATCH,0,1,0);
        thumb.setImageBitmap(rectified);thumb.setContentDescription("校正后的卡面");
        TextView score=text(quality>=55?"图案清晰  ·  适合识别":"特征较少  ·  建议靠近取景",12,quality>=55?ACCENT:GOLD,true);
        score.setGravity(Gravity.CENTER);block(picture,score,9);
        LinearLayout detail=scroll(row,narrow()?9:18,.61f);
        detail.setBackground(fill(PANEL,LINE,14));pad(detail,narrow()?11:17,shortView()?10:16);
        block(detail,text("卡片名称",12,SOFT,false),0);
        if(parent==null)nameInput=block(detail,nameField(nameDraft),6);
        else block(detail,single(nameDraft+" · 背面",17,FG,true),9);
        modeButtons(detail,null);
        block(detail,text("不同卡面请用不同图案。仅保存校正后的卡面，可在卡片库删除。",11,SOFT,false),12);
    }
    private void save(){
        String name=parent==null?nameInput.getText().toString().trim():parent.name;
        if(name.isEmpty()){nameInput.setError("请填写卡片名称");nameInput.requestFocus();return;}
        hideIme();
        CardStore.Face owner=parent;int mode=assigned;Bitmap saved=rectified;
        String plugin=pluginDraft;
        write(()->{
            CardStore.Face added=CardStore.add(app,owner,name,mode,saved);
            if(plugin!=null)ExtensionShelf.bind(app,added.id,plugin);
            return added;
        },true);
    }
}
