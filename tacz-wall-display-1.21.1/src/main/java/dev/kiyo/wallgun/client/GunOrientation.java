package dev.kiyo.wallgun.client;

import com.google.gson.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.model.BedrockGunModel;
import dev.kiyo.wallgun.WallGuns;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class GunOrientation {
    private static Map<String,Boolean> overrides;
    public static void prepareModel(ResourceLocation displayId, BedrockGunModel model) {
        // This pack authors its aiming ray as a 100-pixel cube rather than BeamRenderer geometry.
        // Hide that exact helper on the detached display only; the PEQ device remains visible.
        if(displayId.toString().equals("ccrp:hk416_sopmod_display")) hideHelper(model.getRootNode(),"laser_illuminated");

    }
    private static void hideHelper(com.tacz.guns.client.model.bedrock.BedrockPart part,String name) {
        if(part==null)return;
        if(name.equals(part.name))part.visible=false;
        for(var child:part.children)hideHelper(child,name);
    }
    static boolean flip(ResourceLocation displayId, BedrockGunModel model, PoseStack pose,float min,float max){
        if(overrides==null) {
            var values=new HashMap<String,Boolean>();
            var resource=Minecraft.getInstance().getResourceManager().getResource(ResourceLocation.fromNamespaceAndPath(WallGuns.ID,"orientation.json"));
            if(resource.isPresent())try(var reader=new InputStreamReader(resource.get().open(),StandardCharsets.UTF_8)) {
                JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(e->values.put(e.getKey(),e.getValue().getAsBoolean()));
            }catch(Exception e){WallGuns.LOG.warn("Could not read decorative gun orientation overrides",e);}
            overrides=Map.copyOf(values);
        }
        Boolean flip=overrides.get(displayId.toString());
        if(flip==null) {
            flip=false;
            var muzzle=model.getMuzzleFlashPosPath();
            if(muzzle!=null&&!muzzle.isEmpty()) {
                pose.pushPose();
                try {
                    for(var part:muzzle)part.translateAndRotateAndScale(pose);
                    float x=pose.last().pose().transformPosition(new Vector3f()).x();
                    flip=Float.isFinite(x) && x<(min+max)*.5F-.0001F;
                } finally {pose.popPose();}
            }
        }
        return flip;
    }
    public static void clear() { overrides=null; }
}
