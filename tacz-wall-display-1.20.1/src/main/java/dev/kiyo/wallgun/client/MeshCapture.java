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
    // Preserve the list API for CPU readers, but upload without allocating per-vertex records.
    static final class Packed extends AbstractList<Vertex> implements RandomAccess {
        private final float[] xyzuvn;
        private final int[] fields;
        Packed(int n){xyzuvn=new float[8*n];fields=new int[2*n];}
        @Override public int size(){return fields.length/2;}
        @Override public Vertex get(int i){
            Objects.checkIndex(i,size());
            int k=i*8;var a=xyzuvn;
            return new Vertex(a[k],a[k+1],a[k+2],fields[2*i],a[k+3],a[k+4],fields[2*i+1],a[k+5],a[k+6],a[k+7]);
        }
        void upload(com.mojang.blaze3d.vertex.BufferBuilder out,int light){
            var a=xyzuvn;
            for(int j=0,k=0;j<fields.length;j+=2,k+=8){
                out.vertex(a[k],a[k+1],a[k+2]).color(fields[j]).uv(a[k+3],a[k+4])
                    .overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                    .uv2(fields[j+1]==0?light:fields[j+1]).normal(a[k+5],a[k+6],a[k+7]).endVertex();
            }
        }
    }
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
        float radius=0,maxDepth=gap;
        var result=new LinkedHashMap<RenderType,List<Vertex>>();
        for(var e:collectors.entrySet()){
            var s=e.getValue().scratch;if(s.count==0)continue;
            var vs=new Packed(s.count);
            for(int i=0;i<s.count;i++){
                var p=s.pages.get(i>>8);var a=p.data;int j=i&255,k=j*8;
                float x=.5F+a[k]-cx,y=.5F+a[k+1]-cy,z=gap+a[k+2]-minZ;
                if(flip){x=1-x;z=gap+depth-z;}
                int h=i*8;var v=vs.xyzuvn;
                v[h]=x;v[h+1]=y;v[h+2]=z;v[h+3]=a[k+3];v[h+4]=a[k+4];
                v[h+5]=flip?-a[k+5]:a[k+5];v[h+6]=a[k+6];v[h+7]=flip?-a[k+7]:a[k+7];
                vs.fields[i*2]=p.fields[2*j];vs.fields[i*2+1]=p.fields[2*j+1];
                maxDepth=Math.max(maxDepth,z);
                radius=Math.max(radius,(float)Math.sqrt((x-.5F)*(x-.5F)+(y-.5F)*(y-.5F)+z*z));
            }
            result.put(e.getKey(),vs);
        }
        return new GunMeshes.Mesh(Collections.unmodifiableMap(result),total,false,flip,maxDepth,radius);
    }
    private static final class Collector implements VertexConsumer {
        final Scratch scratch = new Scratch();
        boolean pending;
        float x,y,z,u,v,nx,ny,nz;
        int color = -1, light;
        void flush() { if (pending) { scratch.add(this); pending=false; } }
        // Match Forge's float color conversion for the combined and per-field paths.
        @Override public void vertex(float x,float y,float z,float r,float g,float b,float a,float u,float v,int overlay,int light,float nx,float ny,float nz){
            vertex(x,y,z);
            color(r,g,b,a);
            this.u=u;this.v=v;this.light=light;this.nx=nx;this.ny=ny;this.nz=nz;
            endVertex();
        }
        @Override public void endVertex(){flush();}
        @Override public void defaultColor(int r,int g,int b,int a){color(r,g,b,a);}
        @Override public void unsetDefaultColor(){color=-1;}
        @Override public VertexConsumer vertex(double x,double y,double z) { flush(); this.x=(float)x;this.y=(float)y;this.z=(float)z; pending=true;return this; }
        @Override public VertexConsumer color(int r,int g,int b,int a) { color=(a<<24)|(r<<16)|(g<<8)|b;return this; }
        @Override public VertexConsumer uv(float u,float v) {this.u=u;this.v=v;return this;}
        @Override public VertexConsumer overlayCoords(int u,int v) {return this;}
        @Override public VertexConsumer uv2(int u,int v) {light=(v<<16)|u;return this;}
        @Override public VertexConsumer normal(float x,float y,float z) {nx=x;ny=y;nz=z;return this;}
    }
}
