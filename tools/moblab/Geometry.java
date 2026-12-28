package moblab;

import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

final class V {
    static final V ZERO=new V(0,0,0), ONE=new V(1,1,1);
    final double x,y,z;
    V(double x,double y,double z) { this.x=x; this.y=y; this.z=z; }
    static V read(JsonElement value) {
        if(value==null) return ZERO;
        if(value.isJsonPrimitive()) return ONE.mul(value.getAsDouble());
        JsonArray a=value.getAsJsonArray();
        return new V(a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.size()>2?a.get(2).getAsDouble():0);
    }
    V add(V p) { return new V(x+p.x,y+p.y,z+p.z); }
    V sub(V p) { return new V(x-p.x,y-p.y,z-p.z); }
    V mul(double f) { return new V(x*f,y*f,z*f); }
    V mul(V p) { return new V(x*p.x,y*p.y,z*p.z); }
    V mix(V p,double t) { return add(p.sub(this).mul(t)); }
    double dot(V p) { return x*p.x+y*p.y+z*p.z; }
    V cross(V p) { return new V(y*p.z-z*p.y,z*p.x-x*p.z,x*p.y-y*p.x); }
    double length() { return sqrt(dot(this)); }
    V unit() { return mul(1/max(1e-12,length())); }
    double axis(int i) { return i==0?x:i==1?y:z; }
}

record Mat(V x,V y,V z,V t) {
    static final Mat I=scale(1);
    static Mat scale(double f) { return new Mat(new V(f,0,0),new V(0,f,0),new V(0,0,f),V.ZERO); }
    V vector(V p) {
        return new V(x.x*p.x+y.x*p.y+z.x*p.z, x.y*p.x+y.y*p.y+z.y*p.z, x.z*p.x+y.z*p.y+z.z*p.z);
    }
    V point(V p) { return vector(p).add(t); }
    Mat move(V p) { return new Mat(x,y,z,point(p)); }
    Mat then(Mat local) { return new Mat(vector(local.x),vector(local.y),vector(local.z),point(local.t)); }
    // GeckoLib's translate, pivot, ZYX, scale, unpivot in the rig's mirrored X coordinates.
    static Mat pose(V pivot,V rot,V offset,V scale) {
        double a=toRadians(-rot.x), b=toRadians(rot.y), c=toRadians(-rot.z);
        double u=cos(a), v=sin(a), w=cos(b), q=sin(b), r=cos(c), s=sin(c);
        return new Mat(new V(r*w,s*w,-q).mul(scale.x),
            new V(r*q*v-s*u,s*q*v+r*u,w*v).mul(scale.y),
            new V(r*q*u+s*v,s*q*u-r*v,w*u).mul(scale.z),pivot.add(offset)).move(pivot.mul(-1));
    }
}

record UV(double u,double v,double w,double h,int turns) {
    UV flip() { return new UV(u+w,v,-w,h,turns); }
    static UV box(double u,double v,double w,double h,double d,int side) {
        return switch(side) {
            case 0 -> new UV(u+d,v+d,w,h,0);
            case 1 -> new UV(u+2*d+w,v+d,w,h,0);
            case 2 -> new UV(u,v+d,d,h,0);
            case 3 -> new UV(u+d+w,v+d,d,h,0);
            case 4 -> new UV(u+d,v,w,d,0);
            default -> new UV(u+d+w,v,w,d,0);
        };
    }
}

final class Cube {
    static final String[] DIR={"north","south","east","west","up","down"};
    static final int[][] CORNERS={{2,3,1,0},{7,6,4,5},{6,2,0,4},{3,7,5,1},{6,7,3,2},{4,5,1,0}};
    final String bone,key;
    final V origin,size;
    final double inflate;
    final Mat local;
    final UV[] faces=new UV[6];
    final boolean missing;
    Cube(JsonObject c,JsonObject b,int i) {
        bone=str(b,"name",""); key=bone+"#"+i;
        size=V.read(c.get("size")); origin=V.read(c.get("origin"));
        inflate=num(c,"inflate",num(b,"inflate",0));
        local=Mat.pose(V.read(c.get("pivot")),V.read(c.get("rotation")),V.ZERO,V.ONE);
        boolean mirror=c.has("mirror")?flag(c,"mirror"):flag(b,"mirror");
        JsonElement uv=c.get("uv");
        missing=uv==null;
        if(missing) return;
        for(int side=0;side<6;side++) {
            int dest=mirror && (side==2 || side==3)?side^1:side;
            UV f;
            if(uv.isJsonArray()) {
                V p=V.read(uv);
                f=UV.box(p.x,p.y,size.x,size.y,size.z,side);
            } else {
                if(!uv.getAsJsonObject().has(DIR[side])) continue;
                JsonObject face=uv.getAsJsonObject().getAsJsonObject(DIR[side]);
                V p=V.read(face.get("uv")), d=V.read(face.get("uv_size"));
                f=new UV(p.x,p.y,d.x,d.y,(int)num(face,"uv_rotation",0)/90);
                if(side>=4 && mirror) dest=side^1;
                if(dest==5) f=new UV(p.x,p.y+d.y,d.x,-d.y,f.turns());
            }
            faces[dest]=mirror?f.flip():f;
        }
    }
    static V[] vertices(Mat m,V lo,V hi) {
        V[] p=new V[8];
        for(int i=0;i<8;i++) p[i]=m.point(new V((i&1)==0?lo.x:hi.x,(i&2)==0?lo.y:hi.y,(i&4)==0?lo.z:hi.z));
        return p;
    }
    V[] vertices(Mat m) {
        return vertices(m.then(local),origin.sub(V.ONE.mul(inflate)),origin.add(size).add(V.ONE.mul(inflate)));
    }
}

record Material(Skin skin,Skin glow,double width,double height,double alpha,boolean blend) {
    Material(Skin skin) { this(skin,null,skin.w,skin.h,1,false); }
}

final class Quad {
    final V a,b,c,d,normal;
    final UV uv;
    final Material mat;
    final String label;
    boolean hurt;
    int tint=-1;
    Quad(V[] points,int side,UV uv,Material mat,String key) {
        this(points,side,uv,mat,key,false);
    }
    Quad(V[] points,int side,UV uv,Material mat,String key,boolean reflected) {
        int[] k=Cube.CORNERS[side];
        int i=(-uv.turns())&3;
        a=points[k[i]]; b=points[k[(i+1)&3]]; c=points[k[(i+2)&3]]; d=points[k[(i+3)&3]];
        normal=b.sub(a).cross(d.sub(a)).unit().mul((side==5)^reflected?-1:1);
        this.uv=uv; this.mat=mat; label=key+" "+Cube.DIR[side];
    }
    static void box(List<Quad> out,Mat m,V origin,V size,Material mat,int u,int v,String label) {
        V[] p=Cube.vertices(m,origin,origin.add(size));
        for(int i=0;i<6;i++) out.add(new Quad(p,i,UV.box(u,v,size.x,size.y,size.z,i),mat,label));
    }
}
