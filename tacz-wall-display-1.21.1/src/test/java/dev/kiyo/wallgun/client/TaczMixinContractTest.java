package dev.kiyo.wallgun.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Checks the actual dependency bytecode without starting Minecraft or initializing its registries. */
class TaczMixinContractTest {
    private static ClassNode read(String name) throws IOException {
        try (var stream = TaczMixinContractTest.class.getResourceAsStream("/" + name + ".class")) {
            assertNotNull(stream, name);
            var node = new ClassNode();
            new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }
    }
    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values != null) for (int i=0;i<annotation.values.size();i+=2)
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i+1);
        return null;
    }
    private static List<AnnotationNode> annotations(List<AnnotationNode> a, List<AnnotationNode> b) {
        var all=new ArrayList<AnnotationNode>();
        if(a!=null)all.addAll(a);if(b!=null)all.addAll(b);return all;
    }
    @Test void allTaczInjectionTargetsAndHandlersMatchOfficial120() throws Exception {
        try (var stream=getClass().getResourceAsStream("/tacz_wall_display.mixins.json")) {
            assertNotNull(stream);
            var config=JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            int checked=0;
            for(String group:List.of("mixins","client")) for(var name:config.getAsJsonArray(group)) {
                var mixin=read("dev/kiyo/wallgun/mixin/"+name.getAsString());
                var annotation=annotations(mixin.visibleAnnotations,mixin.invisibleAnnotations).stream()
                        .filter(a->a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")).findFirst().orElseThrow();
                var targets=(List<?>)value(annotation,"value");
                if(targets==null)continue; // Optional Mesh Loader targets have a separate ABI test.
                for(var entry:targets) {
                    String targetName=((Type)entry).getInternalName();
                    if(!targetName.startsWith("com/tacz/"))continue;
                    var target=read(targetName);
                    for(var field:mixin.fields) for(var a:annotations(field.visibleAnnotations,field.invisibleAnnotations))
                        if(a.desc.endsWith("/Shadow;")) assertTrue(target.fields.stream().anyMatch(f->f.name.equals(field.name)&&f.desc.equals(field.desc)),targetName+"."+field.name);
                    for(var method:mixin.methods) for(var a:annotations(method.visibleAnnotations,method.invisibleAnnotations)) {
                        if(a.desc.endsWith("/Accessor;")) {
                            String field=(String)value(a,"value");
                            assertTrue(target.fields.stream().anyMatch(f->f.name.equals(field)&&Type.getReturnType(method.desc).getDescriptor().equals(f.desc)),targetName+"."+field);
                        }
                        if(a.desc.endsWith("/Shadow;")) assertTrue(target.methods.stream().anyMatch(m->m.name.equals(method.name)&&m.desc.equals(method.desc)),targetName+"."+method.name);
                        if(!a.desc.endsWith("/Inject;")&&!a.desc.endsWith("/Redirect;"))continue;
                        for(var selector:(List<?>)value(a,"method")) {
                            String s=selector.toString();int split=s.indexOf('(');
                            String targetMethod=split<0?s:s.substring(0,split);
                            var candidates=target.methods.stream().filter(m->m.name.equals(targetMethod)&&(split<0||m.desc.equals(s.substring(split)))).toList();
                            assertEquals(1,candidates.size(),targetName+"."+s+" must be unambiguous");
                            var actual=candidates.getFirst();
                            if(a.desc.endsWith("/Inject;")) {
                                Type[] args=Type.getArgumentTypes(method.desc);
                                // Mixin supports a callback-only handler or all target arguments followed by callback.
                                assertTrue(args.length==1||Arrays.equals(Arrays.copyOf(args,args.length-1),Type.getArgumentTypes(actual.desc)),targetName+"."+s+" handler arguments");
                                assertEquals(actual.access&Opcodes.ACC_STATIC,method.access&Opcodes.ACC_STATIC,targetName+"."+s+" static");
                            } else {
                                var at=(AnnotationNode)value(a,"at");String invoke=(String)value(at,"target");
                                int semi=invoke.indexOf(';'),paren=invoke.indexOf('(');
                                assertTrue(Arrays.stream(actual.instructions.toArray()).anyMatch(i->i instanceof MethodInsnNode call&&call.owner.equals(invoke.substring(1,semi))&&call.name.equals(invoke.substring(semi+1,paren))&&call.desc.equals(invoke.substring(paren))),targetName+" redirect invocation");
                            }
                            checked++;
                        }
                    }
                }
            }
            assertTrue(checked>=10,"Core input and rendering hooks must be covered");
        }
    }
}
