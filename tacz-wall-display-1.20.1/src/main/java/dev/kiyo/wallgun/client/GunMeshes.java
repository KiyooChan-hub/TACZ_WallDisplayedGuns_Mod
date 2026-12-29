package dev.kiyo.wallgun.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import dev.kiyo.wallgun.WallGuns;
import dev.kiyo.wallgun.GunSnapshot;
import dev.kiyo.wallgun.mixin.*;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.world.item.ItemDisplayContext;
import java.util.*;
import static dev.kiyo.wallgun.client.MeshCapture.Vertex;

public final class GunMeshes {
    public static final float WALL_GAP=.001F;
    private static final SessionCache<GunSnapshot,Mesh> CACHE = new SessionCache<>(mesh->mesh.vertices(),mesh->{});
    private static final Map<GunSnapshot,ModelRetry> RETRIES=new WeakHashMap<>();
    public static int cacheHits, invalidations;
    public static int bakes, failures;
    public record Mesh(Map<RenderType, List<Vertex>> materials, int vertices, boolean missing, boolean canonicalFlipped, float maxDepth, float radius) {
        public Mesh(Map<RenderType,List<Vertex>> materials,int vertices,boolean missing,boolean canonicalFlipped,float maxDepth) {
            this(materials,vertices,missing,canonicalFlipped,maxDepth,radius(materials));
        }
        private static float radius(Map<RenderType,List<Vertex>> materials){
            float r=0;for(var list:materials.values())for(var v:list)
                r=Math.max(r,(float)Math.sqrt((v.x()-.5F)*(v.x()-.5F)+(v.y()-.5F)*(v.y()-.5F)+v.z()*v.z()));
            return r;
        }
        public Mesh(Map<RenderType,List<Vertex>> materials,int vertices,boolean missing,boolean canonicalFlipped) { this(materials,vertices,missing,canonicalFlipped,depth(materials)); }
        private static float depth(Map<RenderType,List<Vertex>> materials) { float depth=WALL_GAP;for(var list:materials.values())for(var vertex:list)depth=Math.max(depth,vertex.z());return depth; }
        public Mesh(Map<RenderType,List<Vertex>> materials,int vertices,boolean missing) { this(materials,vertices,missing,false); }
    }
    public static Mesh get(GunSnapshot snapshot) { if(snapshot==null)return MissingHolder.MESH;
        Mesh mesh=CACHE.get(snapshot);if(mesh!=null){cacheHits++;return mesh;}
        mesh=bake(snapshot);CACHE.put(snapshot,mesh);
        if(mesh.missing())RETRIES.computeIfAbsent(snapshot,k->new ModelRetry()).failed(System.nanoTime());
        else RETRIES.remove(snapshot);
        return mesh; }
    public static boolean needsPreparation(GunSnapshot snapshot,boolean retryAllowed) {
        var mesh=peek(snapshot);var retry=RETRIES.get(snapshot);
        if(retry!=null && (!retryAllowed || !retry.due(System.nanoTime())))return false;
        return mesh==null || mesh.missing();
    }
    public static Mesh prepare(GunSnapshot snapshot,boolean retryAllowed) {
        var previous=peek(snapshot);
        if(previous!=null && previous.missing() && needsPreparation(snapshot,retryAllowed)) {
            CACHE.remove(snapshot);
            var result=get(snapshot);
            if(!result.missing() && net.minecraftforge.fml.ModList.get().isLoaded("create"))CreateMovingGuns.invalidate(snapshot);
            return result;
        }
        return get(snapshot);
    }
    /** Cache lookup only. World rendering must never synchronously capture a missing appearance. */
    public static Mesh peek(GunSnapshot snapshot) { return snapshot == null ? MissingHolder.MESH : CACHE.get(snapshot); }
    public static long cachedVertices() {return CACHE.weight();}
    public static int cachedModels() {return CACHE.size();}
    public static void clear() { ModelPreparation.clear();MeshCapture.clearPages();invalidations++;CACHE.clear();RETRIES.clear(); GunOrientation.clear(); }
    // These two scopes can leave the shared ocular hidden after rendering a held gun.
    private static com.tacz.guns.client.model.bedrock.BedrockPart ocular(net.minecraft.world.item.ItemStack stack) {
        var gun=com.tacz.guns.api.item.IGun.getIGunOrNull(stack);
        var id=gun.getAttachmentId(stack,com.tacz.guns.api.item.attachment.AttachmentType.SCOPE);
        if(id==null || !id.getNamespace().equals("spearhead"))return null;
        if(!id.getPath().equals("sight_exp3_g33_fde") && !id.getPath().equals("sight_exp3_arid_camo"))return null;
        var model=TimelessAPI.getClientAttachmentIndex(id).map(i->i.getAttachmentModel()).orElse(null);
        return model==null?null:model.getNode("ocular");
    }
    private static Mesh bake(GunSnapshot snapshot) {
        long start = System.nanoTime();
        var stack = snapshot.copyGun();
        var id = com.tacz.guns.api.item.IGun.getIGunOrNull(stack).getGunId(stack);
        WallGuns.LOG.info("Wall gun capture begin gun={} appearance={} phase={}",id,Integer.toHexString(snapshot.hashCode()),"on-demand");
        try {
            var original=(GunDisplayAccessor)TimelessAPI.getGunDisplay(stack).orElseThrow();
            var detached=ModelPreparation.take(snapshot);
            if(detached==null)detached=ModelPreparation.load(original);
            var model = detached.getGunModel();
            if (model == null) throw new IllegalStateException("Missing gun model");
            // New detached models have not passed through TACZ's post-frame cleanup.
            // Reset animation state (including the extra reload magazine) before static capture.
            // Keep this before our pack-specific visibility overrides.
            model.cleanAnimationTransform();
            GunOrientation.prepareModel(original.wallgun$displayId(),model);
            PoseStack pose = new PoseStack();
            // ItemFrameRenderer applies these OUTSIDE the FIXED item renderer.
            // A south-facing frame turns the item 180 degrees and halves its size.
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.scale(.5F,.5F,.5F);
            // Public 1.2.0 entry includes the axis flip; do not apply it twice.
            // Its extra translation is removed by MeshCapture, preserving frame scale/orientation.
            com.tacz.guns.client.renderer.item.GunItemTransforms.apply(
                    ItemDisplayContext.FIXED, detached.getTransform().getScale(), model, pose);
            Mesh mesh;
            try(var capture=new MeshCapture()){
                var eye=ocular(stack);
                boolean hidden=eye!=null && !eye.visible;
                MeshCapture.begin(capture);
                try {
                    if(hidden)eye.visible=true;
                    model.render(pose, stack, ItemDisplayContext.FIXED, RenderType.entityCutout(detached.getModelTexture()),
                            0, OverlayTexture.NO_OVERLAY, capture::buffer);
                } finally {
                    if(eye!=null)eye.visible=!hidden;
                    MeshCapture.end();
                }
                mesh=capture.finish((min,max)->GunOrientation.flip(original.wallgun$displayId(),model,pose,min,max));
            }
            bakes++;
            WallGuns.LOG.info("Wall gun baked {}: {} vertices, {} materials, {} ms", id, mesh.vertices, mesh.materials.size(), (System.nanoTime()-start)/1_000_000);
            return mesh;
        } catch (Exception | LinkageError failure) {
            failures++;
            WallGuns.LOG.error("Wall gun snapshot failed for {}; retaining visible missing marker", id, failure);
            return MissingHolder.MESH;
        }
    }
    private static final class MissingHolder { private static final Mesh MESH = missing(); }
    private static Mesh missing() {
        RenderType type=RenderType.entityCutoutNoCull(MissingTextureAtlasSprite.getLocation());
        List<Vertex> vertices=List.of(new Vertex(.1F,.25F,.04F,-1,0,1,0,0,0,1),new Vertex(.9F,.25F,.04F,-1,1,1,0,0,0,1),new Vertex(.9F,.75F,.04F,-1,1,0,0,0,0,1),new Vertex(.1F,.75F,.04F,-1,0,0,0,0,0,1));
        return new Mesh(Map.of(type,vertices),4,true);
    }
}
