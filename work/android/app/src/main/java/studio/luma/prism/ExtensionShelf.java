package studio.luma.prism;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** An app-private, versioned JSON library. Launching a pack and binding it are separate actions. */
final class ExtensionShelf {
    private static final String PREF="prism.face_plugins.v1";
    private static final int DARK=0xff0b1520,PANEL=0xff112231,BASE=0xff172c3d,LINE=0xff30495d;
    private static final int FG=0xfff2f8ff,SOFT=0xffb5cde0,GOLD=0xffffc876,MINT=0xff9fe8d7,RED=0xffffa69b;
    private static final int MATCH=ViewGroup.LayoutParams.MATCH_PARENT,WRAP=ViewGroup.LayoutParams.WRAP_CONTENT;

    private static SharedPreferences prefs(Context c){
        return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);
    }
    static String binding(Context c,String faceId){
        if(faceId==null)return null;
        String id=prefs(c).getString(faceId,null);
        if(id!=null&&PluginStore.get(c,id)==null){
            bind(c,faceId,null);
            return null;
        }
        return id;
    }
    static void bind(Context c,String faceId,String id){
        if(faceId==null||faceId.isEmpty())return;
        SharedPreferences.Editor edit=prefs(c).edit();
        if(id==null||id.isEmpty())edit.remove(faceId);
        else edit.putString(faceId,id);
        edit.apply();
    }
    private static int boundCount(Context c,String id){
        int n=0;
        for(Object value:prefs(c).getAll().values())if(id.equals(value))n++;
        return n;
    }
    private static void removeBindings(Context c,String id){
        SharedPreferences p=prefs(c);
        SharedPreferences.Editor e=p.edit();
        for(Map.Entry<String,?> it:p.getAll().entrySet())if(id.equals(it.getValue()))e.remove(it.getKey());
        e.apply();
    }

    private final MainActivity host;
    private final Context app;
    private final Typeface mono;
    private Dialog dialog;
    private AlertDialog prompt;
    private LinearLayout shell;
    private TextView notice,importButton;
    private List<PluginStore.Info> installed;
    private String faceId,faceName,selected;
    private boolean busy,picking,reading;
    private int generation;
    ExtensionShelf(MainActivity host){
        this.host=host;
        app=host.getApplicationContext();
        mono=Typeface.createFromAsset(host.getAssets(),"ShareTechMono-Regular.ttf");
    }
    private int dp(float x){return Math.round(x*host.getResources().getDisplayMetrics().density);}
    private boolean compact(){return host.getResources().getConfiguration().screenWidthDp<680;}
    private boolean shallow(){return host.getResources().getConfiguration().screenHeightDp<380;}
    private int gap(){return compact()?9:15;}
    private boolean valid(){return !host.isDestroyed()&&!host.isFinishing();}
    boolean isShowing(){return dialog!=null&&dialog.isShowing();}
    void dismiss(){
        generation++;busy=false;picking=false;reading=false;
        if(prompt!=null)prompt.dismiss();
        if(dialog!=null)dialog.dismiss();
        dialog=null;prompt=null;shell=null;notice=null;importButton=null;
    }
    boolean back(){
        if(!isShowing())return false;
        if(prompt!=null&&prompt.isShowing()){prompt.dismiss();return true;}
        if(!busy||reading){dismiss();host.shelfClosed();}
        return true;
    }
    private void launch(String id){
        dismiss();host.usePlugin(id);
    }
    private void immersive(Window w){
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|
            View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }
    void show(String id,String name){
        if(!valid()||isShowing())return;
        faceId=id==null?"pair":id;
        faceName=TextUtils.isEmpty(name)?"当前卡面":name;
        selected=binding(app,faceId);
        dialog=new Dialog(host,android.R.style.Theme_Material_NoActionBar){
            @Override public void onBackPressed(){ExtensionShelf.this.back();}
            @Override public void onWindowFocusChanged(boolean focus){
                super.onWindowFocusChanged(focus);
                if(focus&&getWindow()!=null)immersive(getWindow());
            }
        };
        Window w=dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(DARK));
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(Build.VERSION.SDK_INT>=28){
            WindowManager.LayoutParams a=w.getAttributes();
            a.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
            w.setAttributes(a);
        }
        shell=group(true);shell.setBackgroundColor(DARK);
        shell.setPadding(dp(compact()?12:20),dp(shallow()?5:10),dp(compact()?12:20),dp(shallow()?7:14));
        dialog.setTitle("棱镜 AR · 插件库");
        dialog.setContentView(shell,new ViewGroup.LayoutParams(MATCH,MATCH));
        dialog.setCanceledOnTouchOutside(false);
        immersive(w);dialog.show();w.setLayout(MATCH,MATCH);
        reload(null);
    }
    private GradientDrawable bg(int color,int stroke,int radius){
        GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(radius));
        if(stroke!=0)b.setStroke(Math.max(1,dp(.85f)),stroke);
        return b;
    }
    private void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    private LinearLayout group(boolean vertical){
        LinearLayout g=new LinearLayout(host);
        g.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        g.setGravity(vertical?Gravity.START:Gravity.CENTER_VERTICAL);return g;
    }
    private <V extends View> V add(LinearLayout g,V v,int width,int height,float weight,int gap){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(width,height,weight);
        if(g.getOrientation()==LinearLayout.VERTICAL)p.topMargin=dp(gap);else p.setMarginStart(dp(gap));
        g.addView(v,p);return v;
    }
    private <V extends View> V block(LinearLayout g,V v,int offset){return add(g,v,MATCH,WRAP,0,offset);}
    private TextView label(String value,float sp,int color,boolean bold){
        TextView v=new TextView(host);v.setText(value);v.setTextSize(sp);v.setTextColor(color);
        v.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);v.setIncludeFontPadding(false);
        v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);v.setSingleLine();
        v.setEllipsize(TextUtils.TruncateAt.END);return v;
    }
    private TextView small(String value,int color){
        TextView v=label(value,11,color,false);v.setTypeface(mono);v.setLetterSpacing(.05f);return v;
    }
    private TextView button(String value,int color,Runnable action){
        TextView t=label(value,compact()?12:13,color,color==DARK||color==GOLD);
        t.setGravity(Gravity.CENTER);t.setMinHeight(dp(43));pad(t,compact()?8:13,0);
        t.setFocusable(true);
        GradientDrawable shape=bg(color==DARK?GOLD:color==GOLD?0xff393127:BASE,
                color==DARK?0:color==GOLD?0xffac844b:LINE,10);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x36ffffff),shape,null));
        t.setOnClickListener(v->{if(!busy&&!picking)action.run();});
        return t;
    }
    private void icon(TextView t,String type,int tint){
        if(!compact()){
            t.setCompoundDrawables(new Symbol(type,tint,dp(17)),null,null,null);
            t.setCompoundDrawablePadding(dp(7));
        }
    }
    private PluginStore.Info find(String id){
        if(id!=null)for(PluginStore.Info f:installed)if(id.equals(f.id))return f;
        return null;
    }
    private void reload(String feedback){
        installed=PluginStore.list(app);
        String bound=binding(app,faceId);
        if(bound!=null&&find(bound)==null)bind(app,faceId,null);
        if(find(selected)==null)selected=installed.isEmpty()?null:installed.get(0).id;
        draw(0,0);
        if(feedback!=null)status(feedback,MINT);
    }
    private void draw(int first,int y){
        shell.removeAllViews();
        LinearLayout header=add(shell,group(false),MATCH,dp(46),0,0);
        TextView exit=button("返回",SOFT,this::back);icon(exit,"back",SOFT);
        exit.setOnClickListener(v->back());
        add(header,exit,WRAP,WRAP,0,0);
        add(header,label("插件库",compact()?16:19,FG,true),WRAP,WRAP,0,13);
        if(!compact())add(header,small("LOCAL  /  "+installed.size()+" PACKS",GOLD),WRAP,WRAP,0,12);
        add(header,new Space(host),0,1,1,0);
        importButton=button("导入 / 更新",DARK,this::pick);
        add(header,importButton,WRAP,WRAP,0,8);
        LinearLayout body=add(shell,group(false),MATCH,0,1,shallow()?5:10);
        if(installed.isEmpty()){
            LinearLayout empty=add(body,group(true),MATCH,MATCH,0,0);
            empty.setBackground(bg(PANEL,LINE,14));empty.setGravity(Gravity.CENTER);
            TextView mark=small("LOCAL  /  JSON",GOLD);
            pad(mark,12,5);mark.setBackground(bg(0xff382e21,0xff90723f,8));
            add(empty,mark,WRAP,WRAP,0,0);
            add(empty,label("还没有安装插件",18,FG,true),WRAP,WRAP,0,11);
            add(empty,label("选择本机上的 JSON 文件，安装后即可绑定到卡面。",12,SOFT,false),WRAP,WRAP,0,7);
            LinearLayout buttons=add(empty,group(false),WRAP,WRAP,0,15);
            add(buttons,button("返回内置功能",SOFT,()->launch(null)),WRAP,WRAP,0,0);
            add(buttons,button("选择插件文件",DARK,this::pick),WRAP,WRAP,0,8);
            footer();return;
        }
        LinearLayout left=add(body,group(true),0,MATCH,.34f,0);
        ListView list=add(left,new ListView(host),MATCH,0,1,0);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setDivider(new ColorDrawable(DARK));list.setDividerHeight(dp(7));
        list.setCacheColorHint(Color.TRANSPARENT);
        final String linked=binding(app,faceId);
        final List<PluginStore.Info> snapshot=installed;
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return snapshot.size();}
            public PluginStore.Info getItem(int index){return snapshot.get(index);}
            public long getItemId(int index){return index;}
            public View getView(int index,View reusable,ViewGroup owner){
                PluginStore.Info info=getItem(index);boolean chosen=info.id.equals(selected);
                boolean attached=info.id.equals(linked);
                LinearLayout row=group(false);row.setMinimumHeight(dp(66));pad(row,compact()?8:12,8);
                row.setBackground(bg(chosen?0xff213a50:PANEL,chosen?GOLD:LINE,12));
                if(!compact()){
                    TextView n=small(String.format(Locale.ROOT,"%02d",index+1),chosen?DARK:SOFT);
                    n.setTextSize(15);n.setGravity(Gravity.CENTER);
                    n.setBackground(bg(chosen?GOLD:BASE,chosen?0:LINE,10));
                    add(row,n,dp(36),dp(41),0,0);
                }
                LinearLayout names=add(row,group(true),0,WRAP,1,compact()?2:11);
                block(names,label(info.name,14,chosen?GOLD:FG,true),0);
                block(names,label("v"+info.version+(attached?"  ·  此面默认":""),11,attached?MINT:SOFT,false),5);
                row.setSelected(chosen);
                row.setContentDescription(info.name+" 版本 "+info.version+(attached?" 此面默认":"")+(chosen?" 已选中":""));
                return row;
            }
        });
        list.setOnItemClickListener((p,v,i,itemId)->{
            if(busy||picking)return;
            selected=snapshot.get(i).id;
            View item=list.getChildAt(0);
            draw(list.getFirstVisiblePosition(),item==null?0:item.getTop());
        });
        int selectedAt=0;
        for(int i=0;i<installed.size();i++)if(installed.get(i).id.equals(selected))selectedAt=i;
        if(selectedAt>1&&first==0&&y==0)first=selectedAt-1;
        list.setSelectionFromTop(first,y);
        block(left,button("返回内置功能",SOFT,()->launch(null)),8);
        LinearLayout right=add(body,group(true),0,MATCH,.66f,gap());
        right.setBackground(bg(PANEL,LINE,14));pad(right,compact()?12:18,shallow()?10:16);
        PluginStore.Info f=find(selected);
        if(f!=null){
            LinearLayout title=block(right,group(false),0);
            add(title,label(f.name,compact()?17:20,FG,true),0,WRAP,1,0);
            TextView version=small("v"+f.version,GOLD);pad(version,8,4);
            version.setBackground(bg(0xff382e21,0xff90723f,8));
            add(title,version,WRAP,WRAP,0,6);
            add(title,button("卸载",RED,()->confirmRemove(f)),WRAP,WRAP,0,8);
            ScrollView scroll=add(right,new ScrollView(host),MATCH,0,1,shallow()?4:10);
            LinearLayout detail=group(true);scroll.addView(detail);
            TextView desc=label(TextUtils.isEmpty(f.description)?"这个插件没有填写说明。":f.description,
                    compact()?13:14,FG,false);
            desc.setSingleLine(false);desc.setEllipsize(null);desc.setLineSpacing(dp(2),1.05f);
            block(detail,desc,0);
            TextView slug=small(f.id,SOFT);slug.setTextIsSelectable(true);
            block(detail,slug,8);
            View rule=new View(host);rule.setBackgroundColor(LINE);
            add(right,rule,MATCH,Math.max(1,dp(.75f)),0,5);
            PluginStore.Info def=find(linked);boolean pinned=f.id.equals(linked);
            String message=faceName+"  ·  默认打开"+(def!=null?"「"+def.name+"」":"内置功能");
            block(right,label(message,12,def==null?SOFT:MINT,false),shallow()?7:12);
            LinearLayout actions=block(right,group(false),shallow()?7:10);
            TextView setDefault=button(pinned?"解除绑定":"设为此面默认",pinned?SOFT:GOLD,()->{
                bind(app,faceId,pinned?null:f.id);
                draw(list.getFirstVisiblePosition(),list.getChildAt(0)==null?0:list.getChildAt(0).getTop());
                status(pinned?"已恢复此面的内置功能":"已绑定。下次识别此面会自动打开「"+f.name+"」",MINT);
            });
            add(actions,setDefault,0,WRAP,.56f,0);
            TextView run=button("启用",DARK,()->launch(f.id));icon(run,"play",DARK);
            add(actions,run,0,WRAP,.44f,8);
        }
        footer();
    }
    private void footer(){
        notice=block(shell,label("支持 32 KB 以内的 .json 文件。导入同一插件的更高版本即可更新。",12,SOFT,false),shallow()?5:9);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }
    private void status(String value,int color){
        if(notice!=null){notice.setText(value);notice.setTextColor(color);}
    }
    private void pick(){
        picking=true;
        try{host.pickPluginFile();}
        catch(RuntimeException e){status("无法打开文件选择器，请检查系统文件应用",RED);}
        finally{picking=false;}
    }
    private void fail(String why){
        if(!valid()||!isShowing())return;
        String message=TextUtils.isEmpty(why)?"无法读取插件，请检查文件后重试":why;
        status(message,RED);
        prompt=new AlertDialog.Builder(host).setTitle("操作未完成").setMessage(message)
                .setPositiveButton("知道了",null).show();
    }
    private interface Work {Runnable run()throws IOException;}
    private void async(String message,Work work){
        if(!valid()||!isShowing()||busy)return;
        busy=true;int token=generation;
        importButton.setEnabled(false);importButton.setAlpha(.55f);status(message,GOLD);
        new Thread(()->{
            Runnable result;
            try{result=work.run();}
            catch(IOException error){result=()->fail(error.getMessage());}
            catch(RuntimeException error){result=()->fail("插件处理失败，请检查文件或重试");}
            Runnable done=result;
            host.runOnUiThread(()->{
                if(!valid()||!isShowing()||generation!=token)return;
                busy=false;reading=false;importButton.setEnabled(true);importButton.setAlpha(1);
                done.run();
            });
        },"prism.plugin.file").start();
    }
    private byte[] read(Uri uri)throws IOException{
        if(!"content".equals(uri.getScheme()))throw new IOException("请从系统文件选择器导入插件");
        try(InputStream in=app.getContentResolver().openInputStream(uri)){
            if(in==null)throw new IOException();
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            byte[] buf=new byte[4096];
            while(true){
                int n=in.read(buf);
                if(n<0)break;
                if(n==0)throw new IOException();
                data.write(buf,0,n);
                if(data.size()>PluginStore.LIMIT)break;
            }
            return data.toByteArray();
        }catch(IOException|SecurityException e){
            throw new IOException("未能读取文件，请确认文件可用后重新选择");
        }
    }
    void onPicked(Uri uri){
        if(!isShowing()||uri==null||busy)return;
        reading=true;
        async("正在检查插件文件…",()->{
            // Install exactly the inspected bytes, without retaining access to the selected URI.
            byte[] bytes=read(uri);
            PluginStore.Info info=PluginStore.inspect(new ByteArrayInputStream(bytes));
            return ()->confirmPack(bytes,info);
        });
    }
    private void confirmPack(byte[] bytes,PluginStore.Info info){
        PluginStore.Info old=find(info.id);
        if(old!=null&&info.version<=old.version){
            fail("已安装「"+old.name+"」v"+old.version+"，所选文件为 v"+info.version+"。请导入更高版本。");
            return;
        }
        String version=old==null?"v"+info.version:"v"+old.version+"  →  v"+info.version;
        String body=info.name+"   "+version+"\n"+info.id;
        if(!TextUtils.isEmpty(info.description))body+="\n\n"+info.description;
        body+=old==null?"\n\n插件保存在本机，安装后可直接启用。":"\n\n同一插件将更新到新版本。已有的卡面绑定会保留。";
        status("已检查「"+info.name+"」"+version,SOFT);
        prompt=new AlertDialog.Builder(host).setTitle(old==null?"安装插件":"更新插件")
            .setMessage(body).setNegativeButton("取消",null)
            .setPositiveButton(old==null?"安装":"更新",(d,w)->async("正在保存插件…",()->{
                PluginStore.Info saved=PluginStore.importPack(app,new ByteArrayInputStream(bytes));
                return ()->{
                    selected=saved.id;
                    reload((old==null?"已安装":"已更新")+"「"+saved.name+"」"+version+"，可立即启用");
                };
            })).show();
    }
    private void confirmRemove(PluginStore.Info f){
        int count=boundCount(app,f.id);
        String body="将删除本机上的插件和已保存的数据。";
        if(count>0)body+="绑定此插件的 "+count+" 个卡面将恢复各自的内置功能。";
        prompt=new AlertDialog.Builder(host).setTitle("卸载「"+f.name+"」？").setMessage(body)
            .setNegativeButton("取消",null)
            .setPositiveButton("卸载",(d,w)->async("正在卸载…",()->{
                if(!PluginStore.remove(app,f.id))throw new IOException("未能卸载，请稍后重试");
                removeBindings(app,f.id);
                return ()->reload("已卸载「"+f.name+"」v"+f.version);
            })).show();
    }
}
