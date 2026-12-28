package moblab;

import java.awt.*;
import java.awt.image.*;
import java.util.List;
import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

final class Camera {
    final V right,up,forward,eye;
    final double fov;
    double left=1e100,bottom=1e100,rightmost=-1e100,top=-1e100;
    Camera(JsonObject o,String view) {
        double yaw=switch(view) {
            case "front","top" -> 0;
            case "side" -> 90;
            case "back" -> 180;
            case "three_quarter","three-quarter" -> 35;
            default -> o.has("vertical_fov")?0:Double.parseDouble(view);
        };
        fov=num(o,"vertical_fov",0);
        eye=V.read(o.get("camera_from_feet")).mul(new V(16,16,-16));
        double y=toRadians(fov==0?yaw:num(o,"yaw",180)-180);
        double p=toRadians(num(o,"pitch",view.equals("top")?90:view.startsWith("three")?12:0));
        right=new V(cos(y),0,-sin(y));
        up=new V(sin(y)*sin(p),cos(p),cos(y)*sin(p));
        forward=right.cross(up);
    }
    V project(V v) {
        if(fov!=0) v=v.sub(eye);
        return new V(right.dot(v),up.dot(v),forward.dot(v));
    }
    void include(V p) {
        double x=p.dot(right),y=p.dot(up);
        left=min(left,x); rightmost=max(rightmost,x); bottom=min(bottom,y); top=max(top,y);
    }
    void fit(List<Quad> q) {
        for(Quad face:q) { include(face.a); include(face.b); include(face.c); include(face.d); }
    }
    double span() { return max(1,max(rightmost-left,top-bottom)); }
}

final class Raster {
    final int w,h;
    final BufferedImage image;
    final int[] pixels;
    final float[] depth;
    final Camera camera;
    final double scale,cx,cy,light;
    final int pick;
    String hit="background";
    static final V L=new V(.2,1,.7).unit();

    static int color(String value) {
        return switch(value) {
            case "transparent" -> 0;
            case "dark" -> 0xff141c29;
            case "light" -> 0xffe8edf2;
            default -> 0xff000000|Integer.parseInt(value.replace("#",""),16);
        };
    }
    Raster(Camera camera,JsonObject o,int w,int h,double span) {
        this.camera=camera;
        this.w=w; this.h=h;
        image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        pixels=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        Arrays.fill(pixels,color(str(o,"background",flag(o,"dark")?"dark":"8394a8")));
        depth=new float[w*h];
        Arrays.fill(depth,Float.POSITIVE_INFINITY);
        light=clamp(num(o,"light",flag(o,"dark")?.18:1),0,1.5);
        if(camera.fov==0) {
            scale=num(o,"zoom",1)*.89*min(w,h)/span;
            cx=w*.5-scale*((camera.left+camera.rightmost)*.5+num(o,"panX",0)*span);
            cy=h*.5+scale*((camera.top+camera.bottom)*.5+num(o,"panY",0)*span);
        } else {
            scale=.5*h/tan(toRadians(camera.fov*.5)); cx=w*.5; cy=h*.5;
        }
        pick=o.has("x") && o.has("y")?count(o,"x",0,0,w-1)+w*count(o,"y",0,0,h-1):-1;
        if(flag(o,"grid")) grid();
    }
    void grid() {
        Graphics2D g=image.createGraphics();
        g.setColor(new Color(0x49223246,true));
        int n=(int)clamp(2+max(w,h)/scale/16,2,64);
        for(int i=-n;i<=n;i++) for(int axis=0;axis<2;axis++) {
            V a=camera.project(axis==0?new V(i*16,0,-n*16):new V(-n*16,0,i*16));
            V b=camera.project(axis==0?new V(i*16,0,n*16):new V(n*16,0,i*16));
            g.drawLine((int)(cx+scale*a.x),(int)(cy-scale*a.y),(int)(cx+scale*b.x),(int)(cy-scale*b.y));
        }
        g.dispose();
    }
    void draw(List<Quad> faces) {
        List<Quad> alpha=new ArrayList<>();
        for(Quad q:faces) {
            if(q.mat.blend()) alpha.add(q);
            else draw(q);
        }
        alpha.sort(Comparator.comparingDouble(q->-camera.forward.dot(q.a.add(q.c))));
        for(Quad face:alpha) draw(face);
    }
    V screen(V v) {
        V p=camera.project(v);
        double factor=camera.fov==0?scale:scale/p.z;
        return new V(cx+factor*p.x,cy-factor*p.y,p.z);
    }
    void draw(Quad q) {
        V a=screen(q.a), b=screen(q.b), c=screen(q.c), d=screen(q.d);
        double shade=min(1,.4+.6*(max(0,q.normal.dot(L))+max(0,-q.normal.x*L.x+q.normal.y*L.y-q.normal.z*L.z)));
        int power=(int)min(256,round(256*light*shade));
        if(camera.fov==0) raster(q,a,b,c,d,power,0);
        else if(min(min(a.z,b.z),min(c.z,d.z))>.01) {
            raster(q,a,b,c,c,power,1);
            raster(q,a,c,d,d,power,2);
        }
    }
    // Parallelograms in orthographic mode. Perspective triangles interpolate 1/z, u/z and v/z.
    void raster(Quad q,V a,V b,V c,V d,int power,int tri) {
        double ex=b.x-a.x,ey=b.y-a.y,fx=d.x-a.x,fy=d.y-a.y,det=ex*fy-ey*fx;
        if(abs(det)<1e-7) return;
        int x0=max(0,(int)floor(min(min(a.x,b.x),min(c.x,d.x))));
        int y0=max(0,(int)floor(min(min(a.y,b.y),min(c.y,d.y))));
        int x1=min(w,(int)ceil(max(max(a.x,b.x),max(c.x,d.x))));
        int y1=min(h,(int)ceil(max(max(a.y,b.y),max(c.y,d.y))));
        if(x0>=x1 || y0>=y1) return;
        double ux=fy/det,uy=-fx/det,vx=-ey/det,vy=ex/det;
        Material m=q.mat;
        Skin s=m.skin(), glow=m.glow();
        boolean emissive=glow!=null && glow.w==s.w && glow.h==s.h;
        double u0=q.uv.u()*s.w/m.width(),du=q.uv.w()*s.w/m.width();
        double v0=q.uv.v()*s.h/m.height(),dv=q.uv.h()*s.h/m.height();
        double za=tri==0?a.z:1/a.z,zb=tri==0?b.z:1/b.z,zd=tri==0?d.z:1/d.z;
        for(int y=y0;y<y1;y++) {
            double u=(x0+.5-a.x)*ux+(y+.5-a.y)*uy,v=(x0+.5-a.x)*vx+(y+.5-a.y)*vy;
            int idx=y*w+x0;
            for(int x=x0;x<x1;x++,idx++,u+=ux,v+=vx) {
                if(u<0 || v<0 || u>=1 || v>=1 || (tri!=0 && u+v>1)) continue;
                double z=za+u*(zb-za)+v*(zd-za),tx=u,ty=v;
                if(tri!=0) {
                    z=1/z;
                    tx=u*zb*z; ty=v*zd*z;
                    if(tri==1) tx+=ty; else ty+=tx;
                }
                if(z>=depth[idx]) continue;
                int px=clamp((int)(u0+du*tx),0,s.w-1),py=clamp((int)(v0+dv*ty),0,s.h-1);
                int index=py*s.w+px, col=s.pixels[index];
                int alpha=col>>>24;
                if(alpha<1 || (!m.blend() && alpha<26)) continue;
                int gain=power;
                if(emissive && (glow.pixels[index]>>>24)>0) {
                    col=glow.pixels[index]; gain=256;
                }
                if(q.tint!=-1) col=tint(col,q.tint);
                if(q.hurt) col=over(0xffff0000,col,77);
                col=lit(col,gain);
                if(m.blend()) col=over(col,pixels[idx],(int)(alpha*m.alpha()));
                pixels[idx]=col;
                depth[idx]=(float)z;
                if(idx==pick) hit=q.label+" texel "+px+","+py;
            }
        }
    }
    static int tint(int c,int tint) {
        int r=(c>>16&255)*(tint>>16&255)/255,g=(c>>8&255)*(tint>>8&255)/255,b=(c&255)*(tint&255)/255;
        return 0xff000000|r<<16|g<<8|b;
    }
    static int lit(int c,int light) {
        return 0xff000000|((((c&0xff00ff)*light+0x800080)>>>8)&0xff00ff)|((((c&0xff00)*light+0x8000)>>>8)&0xff00);
    }
    static int over(int color,int bg,int a) {
        int b=(bg>>>24)*(255-a)/255, sum=max(1,a+b);
        return sum<<24 | (((color>>16&255)*a+(bg>>16&255)*b)/sum)<<16 |
            (((color>>8&255)*a+(bg>>8&255)*b)/sum)<<8 | ((color&255)*a+(bg&255)*b)/sum;
    }
}
