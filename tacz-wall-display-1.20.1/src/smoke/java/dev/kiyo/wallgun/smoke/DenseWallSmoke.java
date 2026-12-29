package dev.kiyo.wallgun.smoke;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.*;
import dev.kiyo.wallgun.*;
import dev.kiyo.wallgun.client.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import java.nio.file.*;
import java.util.*;

/** Fixed, isolated scene. No player worlds or input needed. */
final class DenseWallSmoke {
    private static final int COUNT=91;
    private static final String[] IDS={"scar_l","ak47","m4a1","glock_17","deagle","m700","mp5","aug","m249","m870","akm","hk416d"};
    private final Minecraft mc=Minecraft.getInstance();
    private final Path output=Path.of(System.getProperty("wallgun.output","verification/dense"));
    private final StringBuilder timing=new StringBuilder("phase,frame,ns,guns,draws,bakes,uploads,stageNanos,stageBytes\n");
    private volatile Throwable failure;
    private volatile boolean ready;
    private int phase,ticks,frames;
    private long start,last;
    private static BlockPos pos(int i){return new BlockPos(2+i%13,-58+i/13,0);}

    private final com.sun.management.ThreadMXBean bean=(com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
    private long stageStart,bytesStart,stageNanos,stageBytes;
    private void before(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS)return;
        bytesStart=bean.getCurrentThreadAllocatedBytes();stageStart=System.nanoTime();
    }
    private void after(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS)return;
        stageNanos=System.nanoTime()-stageStart;stageBytes=bean.getCurrentThreadAllocatedBytes()-bytesStart;
    }
    DenseWallSmoke(){
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST,this::before);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST,this::after);
        MinecraftForge.EVENT_BUS.addListener(this::tick);
        MinecraftForge.EVENT_BUS.addListener(this::frame);
    }
    private void stop(Throwable error){
        phase=-1;
        error.printStackTrace();
        try{Files.writeString(output.resolve("failed.txt"),error.toString());}
        catch(java.io.IOException e){error.addSuppressed(e);}
        mc.stop();
    }
    private void tick(TickEvent.ClientTickEvent e){
        if(e.phase!=TickEvent.Phase.END || phase<0)return;
        try{
            if(++ticks>3600)throw new AssertionError("Timed out "+phase+" "+WallBatches.stats());
            if(phase==0 && mc.screen instanceof TitleScreen && mc.getOverlay()==null){
                Files.createDirectories(output);
                phase=1;
                var settings=new LevelSettings("Dense wall",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT);
                mc.createWorldOpenFlows().createFreshLevel("dense-"+System.currentTimeMillis(),settings,new WorldOptions(42,false,false),
                    r->r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
            }
            if(failure!=null)throw new AssertionError(failure);
            if(phase==1 && mc.player!=null && mc.level!=null && mc.getOverlay()==null && mc.screen==null){
                phase=2;mc.options.hideGui=true;
                var server=mc.getSingleplayerServer();
                server.execute(()->{
                    try{setup(server.getPlayerList().getPlayers().get(0));ready=true;}
                    catch(Throwable ex){failure=ex;}
                });
            }
        }catch(Throwable ex){stop(ex);}
    }
    private void setup(ServerPlayer player){
        var level=player.serverLevel();
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,player.server);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,player.server);
        level.setDayTime(6000);
        for(int x=-2;x<=18;x++)for(int y=-60;y<=-49;y++)
            level.setBlockAndUpdate(new BlockPos(x,y,-1),Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
        level.setBlockAndUpdate(new BlockPos(8,-58,9),Blocks.STONE.defaultBlockState());
        player.teleportTo(level,8.5,-57,9.5,180,0);
        var guns=new ArrayList<ItemStack>();
        guns.add(ConversionChecks.equipped(level.registryAccess()));
        for(String id:IDS){
            var key=new ResourceLocation("tacz",id);
            if(com.tacz.guns.api.TimelessAPI.getCommonGunIndex(key).isEmpty())continue;
            guns.add(GunItemBuilder.create().setId(key).setAmmoCount(7).setAmmoInBarrel(true).build());
        }
        for(String id:List.of("sight_exp3_arid_camo","sight_exp3_g33_fde")){
            var key=new ResourceLocation("spearhead",id);
            if(com.tacz.guns.api.TimelessAPI.getCommonAttachmentIndex(key).isEmpty())continue;
            var stack=guns.get(1).copy();
            IGun.getIGunOrNull(stack).installAttachment(stack,AttachmentItemBuilder.create().setId(key).build());
            guns.add(stack);
        }
        if(guns.size()<6)throw new AssertionError("Missing fixtures");
        for(int i=0;i<COUNT;i++){
            var p=pos(i);
            level.setBlockAndUpdate(p,WallGuns.BLOCK.get().defaultBlockState().setValue(WallGunBlock.FACING,Direction.SOUTH));
            var gun=(WallGunEntity)level.getBlockEntity(p);
            gun.setSnapshot(new GunSnapshot(guns.get(i%guns.size())));
        }
    }
    private void next(){
        phase++;frames=0;last=0;
    }
    private void frame(TickEvent.RenderTickEvent e){
        if(e.phase!=TickEvent.Phase.END || !ready || phase<2 || mc.level==null || mc.getOverlay()!=null)return;
        try{
            long now=System.nanoTime();
            if(phase==2){
                if(mc.player==null || mc.player.distanceToSqr(8.5,-57,9.5)>.05)return;
                start=now;next();
            }
            if(last!=0)timing.append(phase).append(',').append(frames).append(',').append(now-last)
                .append(',').append(WallBatches.lastGuns).append(',').append(WallBatches.lastDraws)
                .append(',').append(RenderQueue.frameBakes).append(',').append(RenderQueue.frameUploads).append(',').append(stageNanos).append(',').append(stageBytes).append('\n');
            last=now;frames++;
            if(GunMeshes.failures!=0)throw new AssertionError(WallBatches.stats());
            boolean full=WallBatches.lastGuns==COUNT && RenderQueue.pendingModels()==0 && WallBatches.pendingBatches()==0;
            switch(phase){
                case 3 -> {
                    if(full){
                        Files.writeString(output.resolve("first.txt"),(now-start)/1e6+" ms "+WallBatches.stats());
                        next();
                    }
                }
                case 4 -> {
                    if(now-start>3_000_000_000L && full){capture("front");next();}
                }
                case 5 -> {
                    if(frames>=3600){
                        if(!full)throw new AssertionError("Incomplete static wall");
                        next();
                    }
                }
                case 6 -> {
                    float yaw=180+(float)(28*Math.sin(frames*Math.PI/90));
                    mc.player.setYRot(yaw);mc.player.yRotO=yaw;
                    if(frames>=3600){
                        mc.getSingleplayerServer().execute(()->{
                            try{
                                var level=mc.getSingleplayerServer().overworld();
                                for(int i=0;i<COUNT;i++){
                                    var gun=(WallGunEntity)level.getBlockEntity(pos(i));
                                    gun.setPose(i%16,(i&1)!=0);
                                    var copy=new WallGunEntity(pos(i),gun.getBlockState());
                                    copy.load(gun.saveWithoutMetadata());
                                    if(!gun.snapshot().equals(copy.snapshot())||gun.roll()!=copy.roll()||gun.flipped()!=copy.flipped())
                                        throw new AssertionError("Reload "+i);
                                }
                            }catch(Throwable ex){failure=ex;}
                        });
                        next();
                    }
                }
                case 7 -> {
                    if(frames>=120 && full){
                        for(int i=0;i<COUNT;i++){
                            var gun=(WallGunEntity)mc.level.getBlockEntity(pos(i));
                            if(!Objects.equals(WallBatches.drawnPose(pos(i)),i%16)||gun.flipped()!=((i&1)!=0))
                                throw new AssertionError("Pose "+i);
                        }
                        capture("mixed");next();
                    }
                }
                case 8 -> {
                    if(frames>=3600){
                        next();
                        mc.reloadResourcePacks().whenComplete((ok,error)->{if(error!=null)failure=error;else reloaded=true;});
                    }
                }
                case 9 -> {
                    if(reloaded && full && frames>400){
                        capture("reload");
                        next();
                        var server=mc.getSingleplayerServer();
                        server.execute(()->{
                            var player=server.getPlayerList().getPlayers().get(0);
                            for(int i=0;i<3;i++)player.getInventory().setItem(i,((WallGunEntity)server.overworld().getBlockEntity(pos(COUNT-1-i))).snapshot().copyGun());
                        });
                    }
                }
                case 10 -> {
                    if(frames%30==0)mc.player.getInventory().selected=(frames/30)%3;
                    if(frames>=3600){
                        if(!full || mc.player.getMainHandItem().isEmpty())throw new AssertionError("Switching did not complete");
                        next();
                        replace(false);
                    }
                }
                case 11 -> {
                    if(WallBatches.lastGuns==COUNT-1 && mc.level.getBlockEntity(pos(0))==null){
                        next();replace(true);
                    }
                }
                case 12 -> {
                    if(full && frames>=120){
                        var gun=(WallGunEntity)mc.level.getBlockEntity(pos(0));
                        if(gun==null || !gun.snapshot().equals(((WallGunEntity)mc.level.getBlockEntity(pos(1))).snapshot()))
                            throw new AssertionError("Stale appearance");
                        Files.writeString(output.resolve("frames.csv"),timing);
                        Files.writeString(output.resolve("pass.txt"),WallBatches.stats());
                        phase=-1;mc.stop();
                    }
                }
            }
        }catch(Throwable ex){stop(ex);}
    }
    private void replace(boolean restore){
        var server=mc.getSingleplayerServer();
        server.execute(()->{
            var level=server.overworld();
            if(!restore)level.destroyBlock(pos(0),false);
            else{
                level.setBlockAndUpdate(pos(0),level.getBlockState(pos(1)));
                ((WallGunEntity)level.getBlockEntity(pos(0))).setSnapshot(((WallGunEntity)level.getBlockEntity(pos(1))).snapshot());
            }
        });
    }
    private volatile boolean reloaded;
    private void capture(String name)throws Exception{
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())){
            image.writeToFile(output.resolve(name+".png"));
        }
        var result=new StringBuilder();
        for(int i=0;i<COUNT;i++){
            var gun=(WallGunEntity)mc.level.getBlockEntity(pos(i));
            var mesh=GunMeshes.peek(gun.snapshot());
            if(mesh==null || mesh.missing())throw new AssertionError("Missing "+i);
            result.append(i).append(' ').append(mesh.vertices()).append(' ').append(mesh.canonicalFlipped());
            mesh.materials().forEach((type,list)->result.append(' ').append(type.toString().replaceAll("Lambda[^\\]]+","Lambda")).append(':').append(list.hashCode()));
            result.append('\n');
        }
        Files.writeString(output.resolve(name+".txt"),result);
    }
}
