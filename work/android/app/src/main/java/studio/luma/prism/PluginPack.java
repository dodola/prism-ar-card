package studio.luma.prism;

import android.util.JsonReader;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Parse and compile a bounded, non-recursive program. No source evaluation or dynamic class loading. */
final class PluginPack {
    static final int LIMIT=999999;
    static final int GOLD=0xffffc461, ICE=0xff97d8ff, MINT=0xff62efd6, ROSE=0xffffa6b9, VIOLET=0xffc7aeff;
    static final int LOCAL=-1,UTC=-2;
    final String id,name,description,tag;
    final int version,accent;
    final Var[] vars;
    final Field[] fields;
    final Button[] buttons;
    final byte[] data;
    static final class Var {
        final String name;
        final int min,max,initial;
        Var(Map<String,Object> def)throws Invalid{
            only(def,"id","min","max","initial");
            name=string(def,"id",null,24);
            if(!name.matches("[a-z][a-z0-9_]*"))throw bad("变量名需以小写字母开头，只能使用字母、数字和下划线");
            min=num(def,"min",0,-LIMIT,LIMIT);
            max=num(def,"max",9999,-LIMIT,LIMIT);
            if(max<=min)throw bad("变量上限必须大于下限");
            initial=num(def,"initial",min,min,max);
        }
        int clamp(long candidate){return (int)Math.max(min,Math.min(max,candidate));}
    }
    static final class Field {
        final String title,unit;
        final int var,goal,digits,color;
        final boolean time;
        final String[] choices;
        Field(Map<String,Object> def,PluginPack p)throws Invalid{
            only(def,"title","source","unit","color","digits","format","goal","choices");
            title=string(def,"title",null,16);unit=string(def,"unit","",6);
            String source=string(def,"source",null,24);
            var=source.equals("$clock")?LOCAL:source.equals("$utc")?UTC:p.index(source);
            String fmt=string(def,"format","number",8);
            if(!fmt.equals("number")&&!fmt.equals("time"))throw bad("显示格式需为 number 或 time");
            time=fmt.equals("time")||var<0;
            digits=num(def,"digits",1,1,6);
            goal=num(def,"goal",0,0,LIMIT);
            color=color(def,p.accent);
            if(goal>0&&(var<0||goal<=p.vars[var].min||goal>p.vars[var].max))throw bad("进度目标超出变量范围");
            if(time&&var>=0&&p.vars[var].min<0)throw bad("计时变量不可为负数");
            if(def.containsKey("choices")){
                List<?> items=list(def.get("choices"),2,64,"choices");
                if(time||var<0||p.vars[var].min!=0||p.vars[var].max!=items.size()-1)
                    throw bad("选项变量范围应从 0 到选项总数减 1");
                choices=new String[items.size()];
                for(int i=0;i<choices.length;i++)choices[i]=valueString(items.get(i),"choices",24);
            }else choices=null;
        }
    }
    enum Op {SET,ADD,SUB,MUL,DIV,MOD,MIN,MAX,SWAP,RESET,ROLL,PICK,NEXT,PREV,WATCH}
    static final class Action {
        final Op op;
        final int var,operand,from;
        Action(Map<String,Object> def,PluginPack p)throws Invalid{
            only(def,"op","var","value");
            var=p.index(string(def,"var",null,24));
            try{op=Op.valueOf(string(def,"op",null,9).toUpperCase(Locale.ROOT));}
            catch(IllegalArgumentException ex){throw bad("插件包含不支持的按钮指令");}
            boolean arg=op.ordinal()<=Op.SWAP.ordinal();
            if(arg!=def.containsKey("value"))throw bad(arg?"指令缺少 value":"此指令无需 value");
            Object v=def.get("value");
            from=v instanceof String?p.index((String)v):-1;
            if(op==Op.SWAP&&from<0)throw bad("swap 需要另一个变量名");
            operand=(arg&&from<0)?num(def,"value",0,-LIMIT,LIMIT):0;
            if((op==Op.DIV||op==Op.MOD)&&operand==0&&from<0)throw bad("除数不能为零");
            if(op==Op.WATCH&&p.vars[var].min<0)throw bad("秒表不能为负");
        }
    }
    static final class Button {
        final String title;
        final int color;
        final Action[] actions;
        Button(Map<String,Object> def,PluginPack p)throws Invalid{
            only(def,"title","color","actions");
            title=string(def,"title",null,12);
            color=color(def,0);
            List<?> a=list(def.get("actions"),1,12,"actions");
            actions=new Action[a.size()];
            for(int i=0;i<a.size();i++)actions[i]=new Action(object(a.get(i)),p);
        }
    }
    private int index(String k)throws Invalid{
        for(int i=0;i<vars.length;i++)if(vars[i].name.equals(k))return i;
        throw bad("引用了未定义的变量");
    }
    private PluginPack(Map<String,Object> def,byte[] source)throws Invalid{
        only(def,"format","id","version","name","description","tag","accent","variables","fields","buttons");
        if(num(def,"format",0,1,1)!=1)throw bad("需要 format 1 插件");
        id=string(def,"id",null,48);
        if(!id.matches("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*"))
            throw bad("id 需使用小写字母、数字和单个分隔符");
        version=num(def,"version",0,1,999999);
        name=string(def,"name",null,24);description=string(def,"description","",90);
        tag=string(def,"tag","PLUGIN",16);
        accent=color(def,"accent",GOLD);
        List<?> defs=list(def.get("variables"),1,16,"variables");
        vars=new Var[defs.size()];
        HashSet<String> ids=new HashSet<>();
        for(int i=0;i<vars.length;i++){
            vars[i]=new Var(object(defs.get(i)));
            if(!ids.add(vars[i].name))throw bad("变量名重复");
        }
        List<?> panels=list(def.get("fields"),1,3,"fields");
        fields=new Field[panels.size()];
        for(int i=0;i<fields.length;i++)fields[i]=new Field(object(panels.get(i)),this);
        List<?> controls=list(def.get("buttons"),1,4,"buttons");
        buttons=new Button[controls.size()];
        for(int i=0;i<buttons.length;i++)buttons[i]=new Button(object(controls.get(i)),this);
        data=source;
    }

    /** State is keyed by face and variable id outside the program. Only the visible clock runs. */
    static final class Machine {
        final PluginPack pack;
        final int[] values;
        final long[] starts;
        Machine(PluginPack p){
            pack=p;values=new int[p.vars.length];starts=new long[p.vars.length];
            for(int i=0;i<values.length;i++)values[i]=p.vars[i].initial;
            Arrays.fill(starts,-1);
        }
        boolean tick(long now){
            boolean changed=false;
            for(int n=0;n<starts.length;n++){
                if(starts[n]<0||now<starts[n]+1000)continue;
                long seconds=(now-starts[n])/1000;
                values[n]=pack.vars[n].clamp(values[n]+seconds);
                starts[n]=values[n]>=pack.vars[n].max?-1:starts[n]+seconds*1000;
                changed=true;
            }
            return changed;
        }
        void press(int index,long now){
            if(index<0||index>=pack.buttons.length)return;
            tick(now);
            for(Action a:pack.buttons[index].actions){
                int i=a.var;
                Var v=pack.vars[i];
                int x=values[i],y=a.from<0?a.operand:values[a.from];
                long z=x;
                switch(a.op){
                    case ADD:z=x+y;break;
                    case SUB:z=x-y;break;
                    case MUL:z=(long)x*y;break;
                    case DIV:if(y!=0)z=x/y;break;
                    case MOD:if(y!=0)z=x%y;break;
                    case MIN:z=Math.min(x,y);break;
                    case MAX:z=Math.max(x,y);break;
                    case SET:z=y;break;
                    case RESET:starts[i]=-1;z=v.initial;break;
                    case ROLL:z=ThreadLocalRandom.current().nextInt(v.min,v.max+1);break;
                    case PICK:
                        z=ThreadLocalRandom.current().nextInt(v.min,v.max);
                        if(z>=x)z++;
                        break;
                    case NEXT:z=x<v.max?x+1:v.min;break;
                    case PREV:z=x>v.min?x-1:v.max;break;
                    case SWAP:values[a.from]=pack.vars[a.from].clamp(x);z=y;break;
                    case WATCH:starts[i]=starts[i]>=0?-1:now;break;
                }
                values[i]=v.clamp(z);
            }
        }
    }

    private static final class Invalid extends IOException {Invalid(String text){super(text);}}
    private static Invalid bad(String msg){return new Invalid(msg);}
    private static int color(Map<String,Object> d,int fallback)throws Invalid{return color(d,"color",fallback);}
    private static int color(Map<String,Object> d,String key,int fallback)throws Invalid{
        if(!d.containsKey(key))return fallback;
        switch(string(d,key,null,8)){
            case "amber":return GOLD;case "mint":return MINT;case "ice":return ICE;
            case "rose":return ROSE;case "violet":return VIOLET;
            default:throw bad("未知插件配色");
        }
    }
    private static void only(Map<String,Object>d,String...names)throws Invalid{
        List<String> allowed=Arrays.asList(names);
        for(String key:d.keySet())if(!allowed.contains(key))throw bad("插件包含未支持的字段");
    }
    private static String valueString(Object v,String key,int length)throws Invalid{
        if(!(v instanceof String))throw bad(key+" 应为文字");
        String s=((String)v).trim();
        if(s.isEmpty()||s.length()>length)throw bad(key+" 应为 1 至 "+length+" 个字符");
        if(!StandardCharsets.UTF_8.newEncoder().canEncode(s))throw bad("文字编码异常");
        for(int i=0;i<s.length();i++){
            char ch=s.charAt(i);
            if(Character.isISOControl(ch)||Character.getType(ch)==Character.FORMAT||ch=='\u2028'||ch=='\u2029')
                throw bad("文字包含控制字符");
        }
        return s;
    }
    private static String string(Map<String,Object>o,String k,String def,int max)throws Invalid{
        return o.containsKey(k)?valueString(o.get(k),k,max):def!=null?def:required(k);
    }
    private static String required(String key)throws Invalid{throw bad("缺少 "+key);}
    private static int num(Map<String,Object>o,String k,int def,int min,int max)throws Invalid{
        Object v=o.containsKey(k)?o.get(k):Integer.valueOf(def);
        if(!(v instanceof Integer)||(int)v<min||(int)v>max)throw bad(k+" 应为 "+min+" 至 "+max+" 的整数");
        return (int)v;
    }
    private static List<?> list(Object v,int lo,int hi,String name)throws Invalid{
        if(!(v instanceof List)||((List<?>)v).size()<lo||((List<?>)v).size()>hi)
            throw bad(name+" 需要 "+lo+" 至 "+hi+" 项");
        return (List<?>)v;
    }
    @SuppressWarnings("unchecked")
    private static Map<String,Object> object(Object v)throws Invalid{
        if(!(v instanceof Map))throw bad("插件需要 JSON 对象");
        return (Map<String,Object>)v;
    }
    private static Object decode(JsonReader r,int depth,int[] remaining)throws IOException{
        if(depth>8||--remaining[0]<0)throw bad("插件结构过于复杂");
        switch(r.peek()){
            case BEGIN_OBJECT:{
                Map<String,Object> o=new LinkedHashMap<>();
                r.beginObject();
                while(r.hasNext()){
                    String k=r.nextName();
                    if(k.length()>32||o.containsKey(k))throw bad("字段名重复或过长");
                    o.put(k,decode(r,depth+1,remaining));
                }
                r.endObject();return o;
            }
            case BEGIN_ARRAY:{
                List<Object> a=new ArrayList<>();
                r.beginArray();
                while(r.hasNext())a.add(decode(r,depth+1,remaining));
                r.endArray();return a;
            }
            case STRING:return r.nextString();
            case NUMBER:{
                String n=r.nextString();
                if(!n.matches("-?(0|[1-9][0-9]{0,5})"))throw bad("插件数值必须是六位以内的整数");
                return Integer.valueOf(n);
            }
            default:throw bad("只可使用对象、数组、整数和文字");
        }
    }
    static PluginPack parse(byte[] data)throws IOException{
        try{
            if(data.length>PluginStore.LIMIT)throw bad("插件过大");
            String src=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
            if(src.startsWith("\ufeff"))src=src.substring(1);
            try(JsonReader r=new JsonReader(new StringReader(src))){
                r.setLenient(false);
                Map<String,Object> d=object(decode(r,0,new int[]{512}));
                if(r.peek()!=android.util.JsonToken.END_DOCUMENT)throw bad("文件只能包含一个插件");
                return new PluginPack(d,data);
            }
        }catch(Invalid e){throw e;}
        catch(IOException|RuntimeException e){throw new IOException("插件不是有效的 UTF-8 JSON，请检查文件",e);}
    }
}
