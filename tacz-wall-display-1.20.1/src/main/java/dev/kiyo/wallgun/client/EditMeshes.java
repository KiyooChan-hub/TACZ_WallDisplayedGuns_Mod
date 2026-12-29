package dev.kiyo.wallgun.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import dev.kiyo.wallgun.*;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import com.mojang.blaze3d.platform.GlStateManager;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE0;
import java.util.*;

/** Reusable local-space geometry. Editing changes the draw matrix, never the vertex data. */
public final class EditMeshes {
    private record Key(GunMeshes.Mesh mesh,int light) {
        @Override public int hashCode(){return 31*System.identityHashCode(mesh)+light;}
        @Override public boolean equals(Object value){return value instanceof Key k && k.mesh==mesh && k.light==light;}
    }
    private static final Map<Key,Bundle> CACHE=new LinkedHashMap<>();
    private static final Set<Key> REQUESTED=new HashSet<>();
    private static final BufferBuilder BUILDER=new BufferBuilder(65536);
    private record Part(VertexBuffer buffer,boolean cutout) {}
    private static final class Bundle {
        final Map<RenderType,Part> buffers=new LinkedHashMap<>();
        void close(){buffers.values().forEach(part->part.buffer().close());}
    }
    public static int uploads,draws,uploadedVertices;
    public static int cachedBundles(){return CACHE.size();}
    public static long cachedVertices(){return CACHE.keySet().stream().mapToLong(k->k.mesh.vertices()).sum();}
    public static void begin(){REQUESTED.clear();draws=0;uploadedVertices=0;}
    public static void request(GunMeshes.Mesh mesh,int light){
        var key=new Key(mesh,light);
        var bundle=CACHE.computeIfAbsent(key,k->new Bundle());
        if(bundle.buffers.size()!=mesh.materials().size())REQUESTED.add(key);
    }
    public static boolean ready(GunMeshes.Mesh mesh,int light){
        var b=CACHE.get(new Key(mesh,light));return b!=null && b.buffers.size()==mesh.materials().size();
    }
    public static void prepare(WorkBudget budget) {
        int count=0;
        for(var key:REQUESTED){
            var bundle=CACHE.get(key);
            for(var material:key.mesh.materials().entrySet()){
                if(bundle.buffers.containsKey(material.getKey()))continue;
                if(count>=6 || !budget.start())return;
                {
                    var out=BUILDER;out.discard();out.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.NEW_ENTITY);
                    if(material.getValue() instanceof MeshCapture.Packed packed)packed.upload(out,key.light);
                    else for(var v:material.getValue())out.vertex(v.x(),v.y(),v.z()).color(v.color())
                        .uv(v.u(),v.v()).overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(v.light()==0?key.light:v.light()).normal(v.nx(),v.ny(),v.nz()).endVertex();
                    var data=out.end();
                    if(data!=null){
                        var buffer=new VertexBuffer(VertexBuffer.Usage.STATIC);
                        try {
                            buffer.bind();
                            buffer.upload(data);
                            var type=material.getKey();
                            bundle.buffers.put(type,new Part(buffer,!key.mesh.missing() && isCutout(type)));
                        }
                        catch(RuntimeException ex){buffer.close();throw ex;}
                        finally {VertexBuffer.unbind();}
                        uploads++;count++;uploadedVertices+=material.getValue().size();
                    }
                }
            }
        }
    }
    static boolean render(GunMeshes.Mesh mesh,int light,DisplayPose pose,
                              net.minecraft.core.BlockPos pos,Pass pass){
        var bundle=CACHE.get(new Key(mesh,light));if(bundle==null || bundle.buffers.size()!=mesh.materials().size())return false;
        var event=pass.event;
        var camera=event.getCamera().getPosition();
        var basis=pose.matrix();
        var matrix=pass.view.set(event.getPoseStack().last().pose()).translate((float)(pos.getX()-camera.x),
            (float)(pos.getY()-camera.y),(float)(pos.getZ()-camera.z)).mul(basis);
        // Vanilla entity shaders light local normals before applying ModelViewMat.
        // Inverse-rotate their light vectors so lighting matches the CPU-transformed static batches.
        var lights=dev.kiyo.wallgun.mixin.RenderLightsAccessor.wallgun$lights();
        var first=lights[0];var second=lights[1];
        var inverse=pass.inverse.set(basis).transpose();
        RenderSystem.setShaderLights(inverse.transform(pass.firstLight.set(first)),inverse.transform(pass.secondLight.set(second)));
        try {pass.draw(bundle,matrix,inverse);draws+=bundle.buffers.size();return true;}
        finally {RenderSystem.setShaderLights(first,second);}
    }
    // The composite texture is not public. Use the description only to find a candidate,
    // then require the exact vanilla factory instance. Unknown materials stay native.
    private static boolean isCutout(RenderType type){
        var id=cutoutTexture(type.toString());
        return id!=null && RenderType.entityCutout(id)==type;
    }
    static ResourceLocation cutoutTexture(String text){
        String prefix="RenderType[entity_cutout:CompositeState[[texture[Optional[";
        if(!text.startsWith(prefix))return null;
        int end=text.indexOf(']',prefix.length());
        return end<0 ? null : ResourceLocation.tryParse(text.substring(prefix.length(),end));
    }
    /** One ordered wall pass. Never retain a shader or GPU binding across events. */
    static final class Pass implements AutoCloseable {
        private final RenderLevelStageEvent event;
        private final int activeTexture=GlStateManager._getActiveTexture();
        private ShaderInstance bound;
        // Reuse scratch values within this event only. Preserve the previous orientation separately.
        private final Matrix4f view=new Matrix4f();
        private final Matrix3f inverse=new Matrix3f(),rotation=new Matrix3f();
        private final org.joml.Vector3f firstLight=new org.joml.Vector3f(),secondLight=new org.joml.Vector3f();
        private static final String[] SAMPLERS={"Sampler0","Sampler1","Sampler2","Sampler3","Sampler4","Sampler5",
                "Sampler6","Sampler7","Sampler8","Sampler9","Sampler10","Sampler11"};

        Pass(RenderLevelStageEvent event){this.event=event;}

        private void release(){
            if(bound==null)return;
            var previous=bound;
            bound=null;
            previous.clear();
        }
        @Override public void close(){
            try {release();}
            finally {RenderSystem.activeTexture(activeTexture);}
        }
        private void draw(Bundle bundle,Matrix4f matrix,Matrix3f inverse){
            // Rotation changes both local-space lighting and shader-derived normals.
            if(!inverse.equals(rotation)){release();rotation.set(inverse);}
            boolean first=true;
            for(var entry:bundle.buffers.entrySet()){
                var type=entry.getKey();
                var part=entry.getValue();
                if(!part.cutout())release();
                type.setupRenderState();
                try {
                    part.buffer().bind();
                    submit(part,matrix,first);
                    first=false;
                } finally {VertexBuffer.unbind();type.clearRenderState();}
            }
        }
        private void submit(Part part,Matrix4f matrix,boolean first){
            var shader=RenderSystem.getShader();
            if(!part.cutout() || shader==null || shader.MODEL_VIEW_MATRIX==null){
                release();
                part.buffer().drawWithShader(matrix,event.getProjectionMatrix(),shader);
                return;
            }
            if(bound!=shader || (first && shader.getUniform("ModelViewMatInverse")!=null)){
                release();
                bound=shader;
                setupQuads(shader,matrix,event.getProjectionMatrix());
                shader.apply();
            } else {
                // Vanilla's overlay and lightmap can be rebound by material setup.
                if(shader.getClass()==ShaderInstance.class){
                    bind(2);
                    bind(1);
                }
                bind(0);
                if(first){
                    shader.MODEL_VIEW_MATRIX.set(matrix);
                    shader.MODEL_VIEW_MATRIX.upload();
                }
            }
            part.buffer().draw();
        }
        // Forge 1.20.1 sets these inside VertexBuffer._drawWithShader. This pass only submits QUADS.
        private static void setupQuads(ShaderInstance shader,Matrix4f view,Matrix4f projection){
            for(int i=0;i<SAMPLERS.length;i++)shader.setSampler(SAMPLERS[i],RenderSystem.getShaderTexture(i));
            shader.MODEL_VIEW_MATRIX.set(view);
            if(shader.PROJECTION_MATRIX!=null)shader.PROJECTION_MATRIX.set(projection);
            if(shader.INVERSE_VIEW_ROTATION_MATRIX!=null)shader.INVERSE_VIEW_ROTATION_MATRIX.set(RenderSystem.getInverseViewRotationMatrix());
            if(shader.COLOR_MODULATOR!=null)shader.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
            if(shader.GLINT_ALPHA!=null)shader.GLINT_ALPHA.set(RenderSystem.getShaderGlintAlpha());
            if(shader.FOG_START!=null)shader.FOG_START.set(RenderSystem.getShaderFogStart());
            if(shader.FOG_END!=null)shader.FOG_END.set(RenderSystem.getShaderFogEnd());
            if(shader.FOG_COLOR!=null)shader.FOG_COLOR.set(RenderSystem.getShaderFogColor());
            if(shader.FOG_SHAPE!=null)shader.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
            if(shader.TEXTURE_MATRIX!=null)shader.TEXTURE_MATRIX.set(RenderSystem.getTextureMatrix());
            if(shader.GAME_TIME!=null)shader.GAME_TIME.set(RenderSystem.getShaderGameTime());
            if(shader.SCREEN_SIZE!=null){
                var window=Minecraft.getInstance().getWindow();
                shader.SCREEN_SIZE.set((float)window.getWidth(),(float)window.getHeight());
            }
            RenderSystem.setupShaderLights(shader);
        }
        private static void bind(int unit){
            RenderSystem.activeTexture(GL_TEXTURE0+unit);
            RenderSystem.bindTexture(RenderSystem.getShaderTexture(unit));
        }
    }
    public static void clear(){CACHE.values().forEach(Bundle::close);CACHE.clear();REQUESTED.clear();}
}
