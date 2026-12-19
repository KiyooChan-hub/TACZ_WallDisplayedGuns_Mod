package dev.kiyo.wallgun.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import java.util.*;

public final class MeshCapture implements AutoCloseable {
    private static final ThreadLocal<MeshCapture> ACTIVE = new ThreadLocal<>();
    private final Map<RenderType, Collector> collectors = new LinkedHashMap<>();
    static void resolveTypes(){
        List.of(Collector.class,Page.class,Scratch.class,Vertex.class);
    }
    public static MeshCapture active() { return ACTIVE.get(); }
    public static void begin(MeshCapture capture) { if (active() != null) throw new IllegalStateException("Nested snapshot"); ACTIVE.set(capture); }
    public static void end() { ACTIVE.remove(); }
    public VertexConsumer buffer(RenderType type) { return collectors.computeIfAbsent(type, ignored -> new Collector()); }
    public record Vertex(float x, float y, float z, int color, float u, float v, int light, float nx, float ny, float nz) {}
    // Pages contain complete quads. Only drop quads for which both triangles are degenerate.
    private static final class Page {
        final float[] data=new float[256*8];
        final int[] fields=new int[256*2];
        double area(int a,int b,int c){
            double ux=(double)data[b]-data[a],uy=(double)data[b+1]-data[a+1],uz=(double)data[b+2]-data[a+2];
            double vx=(double)data[c]-data[a],vy=(double)data[c+1]-data[a+1],vz=(double)data[c+2]-data[a+2];
            double x=uy*vz-uz*vy,y=uz*vx-ux*vz,z=ux*vy-uy*vx;
            return x*x+y*y+z*z;
        }
    }
    private static final class Scratch {
        // Only used by FIXED captures on the render thread, never the worker.
        // 128 pages of 256 vertices at 40 bytes each (1.25 MiB of reusable arrays).
        static final int MAX_SPARE_PAGES=128;
        static final ArrayDeque<Page> pool=new ArrayDeque<>();
        final ArrayList<Page> pages=new ArrayList<>();
        int count;
        float low=Float.POSITIVE_INFINITY,high=Float.NEGATIVE_INFINITY;
        void add(Collector v){
            int pg=count>>8,i=count&255,k=i*8;
            if(pages.size()==pg)pages.add(pool.isEmpty()?new Page():pool.removeLast());
            Page page=pages.get(pg);var a=page.data;
            a[k]=v.x;a[k+1]=v.y;a[k+2]=v.z;a[k+3]=v.u;a[k+4]=v.v;a[k+5]=v.nx;a[k+6]=v.ny;a[k+7]=v.nz;
            page.fields[2*i]=v.color;page.fields[2*i+1]=v.light;
            if(!Float.isFinite(v.x+v.y+v.z))throw new IllegalStateException("Non-finite model position");
            low=Math.min(low,v.x);high=Math.max(high,v.x);
            count++;
            if((count&3)==0&&!(page.area(k-24,k-16,k-8)>1e-20||page.area(k-24,k-8,k)>1e-20))count-=4;
        }
    }
    @Override public void close(){
        for(var c:collectors.values()){
            for(var page:c.scratch.pages)if(Scratch.pool.size()<Scratch.MAX_SPARE_PAGES)Scratch.pool.addLast(page);
        }
        collectors.clear();
    }
    static void clearPages(){Scratch.pool.clear();}
    // Orientation uses the original horizontal extent. Centering uses only valid quads.
    @FunctionalInterface interface Orientation { boolean flip(float min, float max); }
    GunMeshes.Mesh finish(Orientation orientation){
        float low=Float.POSITIVE_INFINITY,high=Float.NEGATIVE_INFINITY;
        float minX=low,minY=low,minZ=low,maxX=high,maxY=high,maxZ=high;
        int total=0;
        for(var collector:collectors.values()){
            collector.flush();
            var s=collector.scratch;
            if(s.count%4!=0)throw new IllegalStateException("Incomplete quad");
            low=Math.min(low,s.low);high=Math.max(high,s.high);total+=s.count;
            for(int i=0;i<s.count;i++){
                var a=s.pages.get(i>>8).data;int k=(i&255)*8;
                minX=Math.min(minX,a[k]);maxX=Math.max(maxX,a[k]);minY=Math.min(minY,a[k+1]);maxY=Math.max(maxY,a[k+1]);
                minZ=Math.min(minZ,a[k+2]);maxZ=Math.max(maxZ,a[k+2]);
            }
        }
        if(total==0||total>2000000)throw new IllegalStateException("Invalid vertex count: "+total);
        float cx=(minX+maxX)/2,cy=(minY+maxY)/2,gap=GunMeshes.WALL_GAP,depth=gap+maxZ-minZ;
        boolean flip=orientation.flip(low,high);
        var result=new LinkedHashMap<RenderType,List<Vertex>>();
        for(var e:collectors.entrySet()){
            var s=e.getValue().scratch;if(s.count==0)continue;
            var vs=new ArrayList<Vertex>(s.count);
            for(int i=0;i<s.count;i++){
                var p=s.pages.get(i>>8);var a=p.data;int j=i&255,k=j*8;
                float x=.5F+a[k]-cx,y=.5F+a[k+1]-cy,z=gap+a[k+2]-minZ;
                vs.add(new Vertex(flip?1-x:x,y,flip?gap+depth-z:z,p.fields[2*j],a[k+3],a[k+4],p.fields[2*j+1],flip?-a[k+5]:a[k+5],a[k+6],flip?-a[k+7]:a[k+7]));
            }
            result.put(e.getKey(),Collections.unmodifiableList(vs));
        }
        return new GunMeshes.Mesh(Collections.unmodifiableMap(result),total,false,flip);
    }
    private static final class Collector implements VertexConsumer {
        final Scratch scratch = new Scratch();
        boolean pending;
        float x,y,z,u,v,nx,ny,nz;
        int color = -1, light;
        void flush() { if (pending) { scratch.add(this); pending=false; } }
        // TaCZ supplies packed vertices. Keep its capture path separate from the default consumer's per-field calls.
        @Override public void addVertex(float x,float y,float z,int color,float u,float v,int overlay,int light,float nx,float ny,float nz){
            addVertex(x,y,z);
            this.color=color;this.u=u;this.v=v;this.light=light;this.nx=nx;this.ny=ny;this.nz=nz;
        }
        @Override public VertexConsumer addVertex(float x,float y,float z) { flush(); this.x=x;this.y=y;this.z=z; pending=true;return this; }
        @Override public VertexConsumer setColor(int r,int g,int b,int a) { color=(a<<24)|(r<<16)|(g<<8)|b;return this; }
        @Override public VertexConsumer setUv(float u,float v) {this.u=u;this.v=v;return this;}
        @Override public VertexConsumer setUv1(int u,int v) {return this;}
        @Override public VertexConsumer setUv2(int u,int v) {light=(v<<16)|u;return this;}
        @Override public VertexConsumer setNormal(float x,float y,float z) {nx=x;ny=y;nz=z;return this;}
    }
}
