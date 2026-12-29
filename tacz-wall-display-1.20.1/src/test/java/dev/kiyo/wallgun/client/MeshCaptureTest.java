package dev.kiyo.wallgun.client;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MeshCaptureTest {
    @Test void packedBoundsMatchListScanAcrossPagesAndFlips() {
        for(boolean flip:new boolean[]{false,true})try(var capture=new MeshCapture()){
            var out=capture.buffer(null);
            for(int i=0;i<260;i++){
                out.vertex(i%4==1||i%4==2?1:0,i%4>=2?1:0,i/4*.01F).normal(0,0,1).endVertex();
            }
            var mesh=capture.finish((min,max)->flip);
            assertEquals(260,mesh.vertices());
            var scan=new GunMeshes.Mesh(mesh.materials(),mesh.vertices(),false,mesh.canonicalFlipped());
            assertEquals(scan.radius(),mesh.radius());
            assertEquals(scan.maxDepth(),mesh.maxDepth());
            var vertices=mesh.materials().get(null);
            assertThrows(UnsupportedOperationException.class,()->vertices.remove(256));
        }
    }
    @Test void packedAndIncrementalCaptureAgreeAcrossPages() {
        try(var packed=new MeshCapture();var fields=new MeshCapture()){
            var a=packed.buffer(null);var b=fields.buffer(null);
            for(int i=0;i<260;i++){
                float x=i%4==1||i%4==2?1:0,y=i%4>=2?1:0;
                int color=0x8A012375+i,light=0x00F00060+i;
                a.vertex(x,y,.25F,((color>>16)&255)/255F,((color>>8)&255)/255F,(color&255)/255F,(color>>>24)/255F,.75F,.125F,0x000A0002,light,.3F,-.4F,.866F);
                b.vertex(x,y,.25F).color(color).uv(.75F,.125F).overlayCoords(0x000A0002).uv2(light).normal(.3F,-.4F,.866F).endVertex();
            }
            assertEquals(fields.finish((l,h)->false).materials(),packed.finish((l,h)->false).materials());
        }
    }
    @Test void onlyStandardCutoutDescriptionsYieldTextureCandidates() {
        String type="RenderType[entity_cutout:CompositeState[[texture[Optional[test:textures/gun.png](blur=false, mipmap=false)]";
        assertEquals("test:textures/gun.png",EditMeshes.cutoutTexture(type).toString());
        for(String other:java.util.List.of("entity_solid","entity_translucent","entity_cutout_no_cull"))
            assertNull(EditMeshes.cutoutTexture(type.replace("entity_cutout",other)));
        assertNull(EditMeshes.cutoutTexture(type.replace("test:","invalid space:")));
        assertNull(EditMeshes.cutoutTexture(type.substring(0,type.indexOf(']'))));
    }
    @Test void publicTransformTranslationDoesNotChangeNormalizedDisplayGeometry() {
        // TaCZ 1.2.0's public transform adds a translation before the old positioning/scale.
        // Compare captures after arbitrary frame/pack rotations and non-uniform pack scale.
        var base=new org.joml.Matrix4f().rotateY((float)Math.PI).scale(.5F)
                .scale(-1,-1,1).rotateXYZ(.3F,.7F,-.4F).scale(1.3F,.8F,2F);
        var translated=new org.joml.Matrix4f().rotateY((float)Math.PI).scale(.5F)
                .translate(.5F,2F,.5F).scale(-1,-1,1).rotateXYZ(.3F,.7F,-.4F).scale(1.3F,.8F,2F);
        java.util.List<GunMeshes.Mesh> results=new java.util.ArrayList<>();
        for(var matrix:java.util.List.of(base,translated)) {
            var capture=new MeshCapture();var out=capture.buffer(null);
            for(int i=0;i<4;i++) {
                var point=matrix.transformPosition(new org.joml.Vector3f(i==1||i==2?2:0,i>=2?1:0,.2F));
                out.vertex(point.x,point.y,point.z).normal(0,0,1).endVertex();
            }
            results.add(capture.finish((min,max)->false));
        }
        var a=results.get(0).materials().get(null);var b=results.get(1).materials().get(null);
        for(int i=0;i<4;i++) {
            assertEquals(a.get(i).x(),b.get(i).x(),.000001F);
            assertEquals(a.get(i).y(),b.get(i).y(),.000001F);
            assertEquals(a.get(i).z(),b.get(i).z(),.000001F);
        }
    }
    @Test void preservesArbitraryRotationUvNormalAndEmissiveLight() {
        MeshCapture capture=new MeshCapture();var out=capture.buffer(null);
        float angle=(float)Math.toRadians(13.7),x=(float)Math.cos(angle),y=(float)Math.sin(angle);
        for(int i=0;i<4;i++) out.vertex(x+(i==1||i==2?1:0),y+(i>=2?1:0),-.8F).color(11,22,33,255).uv(.123F,.987F).uv2(240,240).normal(x,y,0).endVertex();
        var vertices=capture.finish((min,max)->false).materials().get(null);
        assertEquals(4,vertices.size());var v=vertices.get(0);
        assertEquals(0F,v.x(),.000001F);assertEquals(0F,v.y(),.000001F);assertEquals(x,v.nx());assertEquals(.123F,v.u());assertEquals(0x00F000F0,v.light());assertEquals(0xFF0B1621,v.color());
    }
    @Test void normalizesWallGapWithoutQuantizingAnglesOrUv() {
        MeshCapture capture=new MeshCapture();var out=capture.buffer(null);
        for(int i=0;i<4;i++) {int x=i==1||i==2?1:0,y=i>=2?1:0;out.vertex(-.63F+x*.31F,-.42F+y*.21F,-.25F+x*.015F).color(-1).uv(.12F,.78F).uv2(0,0).normal(.3F,.4F,.866F).endVertex();}
        var mesh=capture.finish((min,max)->false);var vertices=mesh.materials().get(null);
        assertEquals(GunMeshes.WALL_GAP,vertices.get(0).z(),.00001);
        assertEquals(.31F,vertices.get(1).x()-vertices.get(0).x(),.00001);
        assertEquals(.12F,vertices.get(0).u());assertEquals(.866F,vertices.get(0).nz());
    }
    @Test void rejectsIncompleteQuadsAndUnwindsCaptureScope() {
        MeshCapture capture=new MeshCapture();MeshCapture.begin(capture);
        try { assertSame(capture,MeshCapture.active());capture.buffer(null).vertex(1,2,3);assertThrows(IllegalStateException.class,()->capture.finish((min,max)->false)); }
        finally {MeshCapture.end();}
        assertNull(MeshCapture.active());
    }
    @Test void retainsGunPackScaleForOversizedFrameModels() {
        MeshCapture capture=new MeshCapture();var out=capture.buffer(null);
        for(int i=0;i<4;i++)out.vertex(i==1||i==2?6:0,i>=2?3:0,0).normal(0,0,1).endVertex();
        var vertices=capture.finish((min,max)->false).materials().get(null);
        assertEquals(6F,vertices.get(1).x()-vertices.get(0).x(),.00001);
        assertEquals(3F,vertices.get(vertices.size()-1).y()-vertices.get(0).y(),.00001);
    }
    @Test void zeroScaleHiddenPartsCannotPushTheVisibleGunAwayFromTheWall() {
        MeshCapture capture=new MeshCapture();var out=capture.buffer(null);
        for(int i=0;i<4;i++)out.vertex(100,-50,-20).uv(0,0).normal(0,0,1).endVertex();
        for(int i=0;i<4;i++)out.vertex(i==1||i==2?2:0,i>=2?1:0,.25F).uv(.2F,.3F).normal(0,0,1).endVertex();
        var mesh=capture.finish((min,max)->false);var v=mesh.materials().get(null);
        assertEquals(4,mesh.vertices());
        assertEquals(-.5F,v.get(0).x(),.00001);assertEquals(0F,v.get(0).y(),.00001);
        for(var vertex:v)assertEquals(.001F,vertex.z(),.00001);
        assertEquals(.2F,v.get(0).u());
    }
    @Test void triangularQuadRetainsItsNonzeroSecondTriangle() {
        MeshCapture capture=new MeshCapture();var out=capture.buffer(null);
        out.vertex(0,0,0);out.vertex(0,0,0);out.vertex(1,0,0);out.vertex(0,1,0);
        assertEquals(4,capture.finish((min,max)->false).vertices());
    }
    @Test void pageBoundaryKeepsAttributesAndOnlyOriginalBoundsDetermineOrientation() {
        for(int run=0;run<2;run++)try(var capture=new MeshCapture()){
            var out=capture.buffer(null);
            for(int q=0;q<66;q++){
                for(int i=0;i<4;i++){
                    float x=q==64?-100F:q+(i==1||i==2?1:0);
                    out.vertex(x,i>=2?1:0,q==64?-10:0).color(q,i,run,255)
                        .uv(q,run).uv2(240,240).normal(.5F,.6F,.7F).endVertex();
                }
            }
            var mesh=capture.finish((min,max)->{
                assertEquals(-100F,min);assertEquals(66F,max);
                return true;
            });
            assertEquals(260,mesh.vertices());
            var tail=mesh.materials().get(null).get(mesh.vertices()-1);
            assertEquals(-31.5F,tail.x());assertEquals(1F,tail.y());
            assertEquals(GunMeshes.WALL_GAP,tail.z(),.000001F);
            assertEquals(65F,tail.u());assertEquals((float)run,tail.v());
            assertEquals(0xFF410300|run,tail.color());assertEquals(0xF000F0,tail.light());
            assertEquals(-.5F,tail.nx());assertEquals(.6F,tail.ny());assertEquals(-.7F,tail.nz());
        }
        MeshCapture.clearPages();
    }
    @Test void invalidOrEmptyGeometryCannotBePublished(){
        try(var c=new MeshCapture()){
            var v=c.buffer(null);
            v.vertex(Float.NaN,0,0);
            assertThrows(IllegalStateException.class,()->c.finish((a,b)->false));
        }
        try(var c=new MeshCapture()){
            var v=c.buffer(null);
            for(int i=0;i<4;i++)v.vertex(0,0,0);
            assertThrows(IllegalStateException.class,()->c.finish((a,b)->false));
        }
    }
}
