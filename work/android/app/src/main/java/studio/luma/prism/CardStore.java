package studio.luma.prism;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Index by a stable, generated identifier. User-entered names never become paths.
 * Store only the rectified faces, in the app's private no-backup directory.
 */
final class CardStore {
    private CardStore(){}
    private static final String PREF="card_library_v1", KEY="index";
    private static SharedPreferences prefs(Context ctx){
        return ctx.getSharedPreferences(PREF,Context.MODE_PRIVATE);
    }
    // Each crop may cover a different physical area, even on the same card.
    static float widthMm(Context ctx,Face face){
        return prefs(ctx).getFloat("width."+face.id,0);
    }
    static void widthMm(Context ctx,Face face,float mm){
        SharedPreferences.Editor edit=prefs(ctx).edit();
        if(mm>0&&Float.isFinite(mm))edit.putFloat("width."+face.id,mm);
        else edit.remove("width."+face.id);
        edit.apply();
    }
    private static File file(Context ctx,String id){
        return new File(new File(ctx.getNoBackupFilesDir(),"faces"),id+".png");
    }
    static final class Face {
        final String id,name,group;
        final boolean back,builtIn;
        final int page;
        Face(String group,String name,boolean back,int page){
            this.group=group;
            this.back=back;
            this.builtIn="m5".equals(group);
            this.id=group+(back?"-back":"-front");
            this.name=name;
            this.page=page;
        }
        Bitmap load(Context ctx){return load(ctx,1);}
        Bitmap load(Context ctx,int sample){
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inSampleSize=sample;
            opts.inMutable=true;
            opts.inScaled=false;
            opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
            try(InputStream in=builtIn ? ctx.getAssets().open(id+".webp")
                    : new FileInputStream(file(ctx,id))){
                Bitmap bmp=BitmapFactory.decodeStream(in,null,opts);
                if(bmp!=null && bmp.getConfig()!=Bitmap.Config.ARGB_8888)
                    return bmp.copy(Bitmap.Config.ARGB_8888,true);
                return bmp;
            }catch(IOException|RuntimeException e){return null;}
        }
    }
    private static int page(int p,int fallback){return (p>=0 && p<6)?p:fallback;}
    static synchronized List<Face> list(Context ctx){
        ArrayList<Face> entries=new ArrayList<>();
        JSONObject index;
        try{index=new JSONObject(prefs(ctx).getString(KEY,"{}"));}
        catch(JSONException e){index=new JSONObject();}
        entries.add(new Face("m5","M5Stack",false,page(index.optInt("front",0),0)));
        entries.add(new Face("m5","M5Stack",true,page(index.optInt("back",2),2)));
        JSONArray rows=index.optJSONArray("items");
        if(rows==null)return entries;
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            if(row==null)continue;
            String group=row.optString("id","");
            if(!group.matches("[a-f0-9]{32}"))continue;
            String name=row.optString("name","我的卡片");
            entries.add(new Face(group,name,false,page(row.optInt("front",0),0)));
            if(row.has("back"))entries.add(new Face(group,name,true,page(row.optInt("back",2),2)));
        }
        return entries;
    }
    private static void write(Context ctx,List<Face> faces)throws IOException{
        try{
            JSONObject index=new JSONObject();
            JSONArray rows=new JSONArray();
            JSONObject row=null;
            for(Face f:faces){
                if(f.builtIn){
                    index.put(f.back?"back":"front",f.page);
                }else if(!f.back){
                    row=new JSONObject().put("id",f.group).put("name",f.name).put("front",f.page);
                    rows.put(row);
                }else{
                    if(row==null || !row.getString("id").equals(f.group))throw new IOException();
                    row.put("back",f.page);
                }
            }
            index.put("items",rows);
            SharedPreferences p=prefs(ctx);
            String previous=p.getString(KEY,"{}");
            if(!p.edit().putString(KEY,index.toString()).commit()){
                p.edit().putString(KEY,previous).apply();
                throw new IOException();
            }
        }catch(JSONException e){throw new IOException(e);}
    }
    /** A non-null parent adds the back of an existing custom card. */
    static synchronized Face add(Context ctx,Face parent,String name,int page,Bitmap bitmap)throws IOException{
        List<Face> faces=list(ctx);
        int at=2;
        String group=UUID.randomUUID().toString().replace("-","");
        if(parent!=null){
            if(parent.back || parent.builtIn)throw new IOException();
            at=-1;
            for(int i=2;i<faces.size();i++){
                Face f=faces.get(i);
                if(f.group.equals(parent.group)){
                    if(f.back)throw new IOException();
                    at=i+1;
                    name=f.name;
                    group=f.group;
                }
            }
            if(at<0)throw new IOException();
        }
        Face entry=new Face(group,name,parent!=null,page);
        File dest=file(ctx,entry.id);
        if(!dest.getParentFile().isDirectory()&&!dest.getParentFile().mkdirs())throw new IOException();
        AtomicFile target=new AtomicFile(dest);
        FileOutputStream stream=target.startWrite();
        try{
            if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,stream))throw new IOException();
            target.finishWrite(stream);
        }catch(Exception e){
            target.failWrite(stream);throw new IOException(e);
        }
        faces.add(at,entry);
        try{write(ctx,faces);}catch(IOException e){target.delete();throw e;}
        return entry;
    }
    static synchronized Face edit(Context ctx,Face target,String name,int page)throws IOException{
        List<Face> faces=list(ctx);
        Face result=null;
        for(int i=0;i<faces.size();i++){
            Face f=faces.get(i);
            if(!target.group.equals(f.group))continue;
            Face value=new Face(f.group,f.builtIn?f.name:name,f.back,f.id.equals(target.id)?page:f.page);
            faces.set(i,value);
            if(value.id.equals(target.id))result=value;
        }
        if(result==null)throw new IOException();
        write(ctx,faces);
        return result;
    }
    static synchronized void delete(Context ctx,Face target)throws IOException{
        if(target.builtIn)throw new IOException();
        List<Face> faces=list(ctx);
        ArrayList<Face> removed=new ArrayList<>();
        for(Face f:faces)if(f.group.equals(target.group) && (!target.back||f.back))removed.add(f);
        faces.removeAll(removed);
        write(ctx,faces);
        for(Face f:removed){
            new AtomicFile(file(ctx,f.id)).delete();
            widthMm(ctx,f,0);
            WidgetState.remove(ctx,f.id);
            Projection.remove(ctx,f.id);
            ExtensionShelf.bind(ctx,f.id,null);
            PluginStore.clearFace(ctx,f.id);
        }
    }
}
