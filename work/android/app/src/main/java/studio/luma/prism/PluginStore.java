package studio.luma.prism;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.util.*;

/** Single atomic local catalog. Pack ids never become file names or URI arguments. */
final class PluginStore {
    static final class Info {
        final String id,name,description;
        final int version;
        Info(PluginPack p){id=p.id;name=p.name;version=p.version;description=p.description;}
    }
    static final int LIMIT=32768;
    private static final int MAX_PACKS=64, MAGIC=0x50534d31;
    private static final LinkedHashMap<String,PluginPack> installed=new LinkedHashMap<>();
    private static File catalog;
    private static boolean corrupt;
    static volatile int generation;
    private PluginStore(){}
    private static void load(Context context){
        if(catalog!=null)return;
        catalog=new File(context.getNoBackupFilesDir(),"prism_extensions_1");
        try(DataInputStream src=new DataInputStream(new BufferedInputStream(new AtomicFile(catalog).openRead()))){
            if(src.readInt()!=MAGIC)throw new IOException();
            int count=src.readInt();
            if(count<0||count>MAX_PACKS)throw new IOException();
            for(int n=0;n<count;n++){
                int length=src.readInt();
                if(length<1||length>LIMIT)throw new IOException();
                byte[] data=new byte[length];
                src.readFully(data);
                PluginPack p=PluginPack.parse(data);
                installed.put(p.id,p);
            }
        }catch(FileNotFoundException e){
            // First launch.
        }catch(IOException|RuntimeException e){
            installed.clear();corrupt=true;
        }
    }
    private static void save(Map<String,PluginPack> next)throws IOException{
        if(corrupt)throw new IOException("本机插件目录无法读取，已停止写入");
        AtomicFile file=new AtomicFile(catalog);
        FileOutputStream stream=file.startWrite();
        try{
            DataOutputStream dst=new DataOutputStream(new BufferedOutputStream(stream));
            dst.writeInt(MAGIC);dst.writeInt(next.size());
            for(PluginPack p:next.values()){
                dst.writeInt(p.data.length);dst.write(p.data);
            }
            dst.flush();
            file.finishWrite(stream);
        }catch(IOException|RuntimeException e){
            file.failWrite(stream);throw new IOException("插件未能保存，请检查剩余空间",e);
        }
        installed.clear();installed.putAll(next);
        generation++;
    }
    static synchronized List<Info> list(Context ctx){
        load(ctx);
        List<Info> result=new ArrayList<>(installed.size());
        for(PluginPack p:installed.values())result.add(new Info(p));
        return result;
    }
    static synchronized PluginPack get(Context ctx,String id){
        load(ctx);return installed.get(id);
    }
    static synchronized void clearFace(Context ctx,String faceId){
        if(faceId==null || faceId.isEmpty())return;
        load(ctx);
        String prefix=faceId+"/";
        for(String id:installed.keySet()){
            android.content.SharedPreferences state=ctx.getSharedPreferences("prism.plugin."+id,Context.MODE_PRIVATE);
            android.content.SharedPreferences.Editor edit=null;
            for(String key:state.getAll().keySet())if(key.startsWith(prefix)){
                if(edit==null)edit=state.edit();
                edit.remove(key);
            }
            if(edit!=null)edit.apply();
        }
    }
    private static PluginPack read(InputStream input)throws IOException{
        if(input==null)throw new IOException("无法打开插件文件");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] bytes=new byte[4096];
        for(;;){
            int n=input.read(bytes);
            if(n<0)break;
            if(n==0)throw new IOException("插件文件读取中断");
            if(out.size()+n>LIMIT)throw new IOException("插件过大，请使用 32 KB 以内的 JSON 文件");
            out.write(bytes,0,n);
        }
        return PluginPack.parse(out.toByteArray());
    }
    static Info inspect(InputStream input)throws IOException{return new Info(read(input));}
    static Info importPack(Context ctx,InputStream input)throws IOException{
        PluginPack p=read(input);
        synchronized(PluginStore.class){
            load(ctx);
            PluginPack old=installed.get(p.id);
            if(old!=null && old.version>=p.version)
                throw new IOException("已安装版本 "+old.version+"，请导入更新版本");
            if(old==null&&installed.size()>=MAX_PACKS)
                throw new IOException("最多保存 64 个插件，请先移除不用的插件");
            LinkedHashMap<String,PluginPack> next=new LinkedHashMap<>(installed);
            next.put(p.id,p);save(next);return new Info(p);
        }
    }
    static synchronized boolean remove(Context ctx,String id){
        load(ctx);if(!installed.containsKey(id))return false;
        LinkedHashMap<String,PluginPack> next=new LinkedHashMap<>(installed);
        next.remove(id);
        try{save(next);}catch(IOException e){return false;}
        ctx.getSharedPreferences("prism.plugin."+id,Context.MODE_PRIVATE).edit().clear().apply();
        return true;
    }
}
