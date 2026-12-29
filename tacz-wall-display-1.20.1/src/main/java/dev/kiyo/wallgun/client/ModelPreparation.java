package dev.kiyo.wallgun.client;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.resource.*;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import dev.kiyo.wallgun.*;
import dev.kiyo.wallgun.mixin.*;
import java.util.*;
import java.util.concurrent.*;

final class ModelPreparation {
    // A single worker resolves the cold FIXED path once, without GL or class initialization.
    private static boolean linked;
    private static void linkCapture(){
        if(linked)return;
        linked=true;
        var loader=ModelPreparation.class.getClassLoader();
        for(String name:List.of("client.renderer.item.GunItemTransforms","client.model.functional.AttachmentRender",
            "client.model.functional.BeamRenderer","client.model.functional.LeftHandRender",
            "client.model.functional.RightHandRender","util.VariantHelper","util.RenderDistance")){
            try{Class.forName("com.tacz.guns."+name,false,loader);}
            catch(ClassNotFoundException | LinkageError unavailable){
                WallGuns.LOG.debug("Lazy resolution retained for {}",name);
            }
        }
        MeshCapture.resolveTypes();
    }
    // Ownership changes only on the render thread. A discarded worker drains before the next one starts.
    private static volatile long epoch;
    private static GunSnapshot owner;
    private static CompletableFuture<GunDisplayInstance> task;

    static void clear() {
        if(owner==null)return;
        epoch++;
        owner=null;
        if(task!=null&&!task.isDone())task=task.handle((value,failure)->null);
        else task=null;
    }
    static boolean ready(GunSnapshot key) {
        request(key);
        return key!=null && key.equals(owner) && task.isDone();
    }

    static GunDisplayInstance load(GunDisplayAccessor source) {
        var spec=source.wallgun$display();
        var manager=((ClientAssetsAccessor)(Object)ClientAssetsManager.INSTANCE).wallgun$models();
        // TaCZ removes a lazy supplier before publishing its model. Join the same manager lock.
        var location=spec.getModelLocation();
        if(ModelLoadBarrier.load(manager,()->manager.getData(location))==null)
            throw new IllegalStateException("Missing gun resource: "+location);
        return GunDisplayInstance.create(source.wallgun$displayId(),spec);
    }

    static void request(GunSnapshot key) {
        if(Objects.equals(owner,key))return;
        clear();
        if(key==null || (task!=null && !task.isDone()))return;
        owner=key;
        try{
            var stack=key.copyGun();
            var source=(GunDisplayAccessor)TimelessAPI.getGunDisplay(stack).orElseThrow();
            var spec=source.wallgun$display();
            // Only the detached display is warmed. Never animate or render the held model here.
            var display=GunDisplayInstance.create(source.wallgun$displayId(),spec);
            var manager=((ClientAssetsAccessor)(Object)ClientAssetsManager.INSTANCE).wallgun$models();
            var location=spec.getModelLocation();
            var parts=new ArrayList<ClientAttachmentIndex>();
            var gun=IGun.getIGunOrNull(stack);
            for(var slot:AttachmentType.values()){
                var id=gun.getAttachmentId(stack,slot);
                if(id!=null)TimelessAPI.getClientAttachmentIndex(id).ifPresent(parts::add);
            }
            var texture=spec.getModelTexture();
            var preload=texture==null?CompletableFuture.<Void>completedFuture(null)
                :net.minecraft.client.Minecraft.getInstance().getTextureManager().preload(texture,net.minecraft.Util.backgroundExecutor());
            long token=epoch;
            task=CompletableFuture.supplyAsync(()->{
                if(epoch!=token)return null;
                linkCapture();
                if(epoch!=token)return null;
                if(ModelLoadBarrier.load(manager,()->manager.getData(location))==null||token!=epoch)return null;
                if(display.getGunModel()==null||token!=epoch)return null;
                for(var part:parts){
                    if(epoch!=token)return null;
                    part.getAttachmentModel();
                }
                return token==epoch?display:null;
            },ClientAssetLoadDispatcher.executor()).thenCombine(preload,(m,ignored)->m);
        }catch(RuntimeException|LinkageError ex){
            task=CompletableFuture.failedFuture(ex);
        }
    }
    static GunDisplayInstance take(GunSnapshot key){
        if(!key.equals(owner) || !task.isDone())return null;
        var job=task;
        owner=null;task=null;
        try{return job.join();}
        catch(CompletionException|CancellationException ex){
            WallGuns.LOG.warn("Wall model preparation failed, retry synchronously",ex);
            return null;
        }
    }
}