import org.luaj.vm2.*;
import org.luaj.vm2.compiler.LuaC;
import org.luaj.vm2.lib.*;
import org.luaj.vm2.lib.jse.JseMathLib;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Private offline compiler. Model code sees only arithmetic and the visual authoring API. */
public final class StaffLuaWorker {
    public static void main(String[] args) throws Exception {
        Globals vm=new Globals();
        vm.load(new BaseLib()); vm.load(new PackageLib()); vm.load(new JseMathLib());
        LoadState.install(vm); LuaC.install(vm);
        LuaTable env=new LuaTable();
        for(String key:new String[]{"math","pairs","ipairs","tonumber","tostring","type","assert"}) env.set(key,vm.get(key));
        LuaTable api=new LuaTable(); env.set("npc",api);
        var output=new StringBuilder();
        var encoder=Base64.getUrlEncoder().withoutPadding();
        api.set("option",new VarArgFunction(){
            @Override public Varargs invoke(Varargs a){
                if(a.narg()!=5)throw new LuaError("npc.option(group, choice, property, target, value)");
                line("option",a); return NONE;
            }
            private void line(String kind,Varargs a) {
                output.append(kind);
                for(int i=1;i<=a.narg();i++){
                    String s=a.arg(i).tojstring();
                    if(s.length()>200)throw new LuaError("Visual option is too long");
                    output.append('\t').append(encoder.encodeToString(s.getBytes(StandardCharsets.UTF_8)));
                }
                output.append('\n');
                if(output.length()>512000)throw new LuaError("Visual program is too large");
            }
        });
        api.set("keyframe",new VarArgFunction(){
            @Override public Varargs invoke(Varargs a){
                if(a.narg()!=9)throw new LuaError("npc.keyframe(clip, duration, loop, bone, channel, time, x, y, z)");
                output.append("key");
                for(int i=1;i<=9;i++){
                    String s=a.arg(i).tojstring();
                    if(s.length()>200)throw new LuaError("Keyframe is too long");
                    output.append('\t').append(encoder.encodeToString(s.getBytes(StandardCharsets.UTF_8)));
                }
                output.append('\n');
                if(output.length()>512000)throw new LuaError("Visual program is too large");
                return NONE;
            }
        });
        byte[] source=System.in.readNBytes(131073);
        if(source.length>131072)throw new IllegalArgumentException("Program too large");
        vm.load(new java.io.ByteArrayInputStream(source),"personnel.lua","t",env).call();
        System.out.print(output);
    }
}
