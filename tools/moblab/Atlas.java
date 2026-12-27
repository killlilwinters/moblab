package moblab;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;
import static java.lang.Math.*;
import static moblab.Assets.*;

final class Atlas {
    record Patch(int cube,int side,int x,int y,int w,int h) {}
    final Rig rig;
    final Skin skin;
    final List<Patch> patches=new ArrayList<>();
    final BitSet used=new BitSet();
    int holes;
    Atlas(Rig rig,Check check) {
        this.rig=rig;
        skin=rig.skin;
        if(rig.missing) { check.warn("missing","entity/"+rig.name+".png"); return; }
        if(skin.w*rig.height!=skin.h*rig.width) check.warn("aspect",skin.w+"x"+skin.h+" vs "+rig.width+"x"+rig.height);
        Skin mask=rig.glow;
        if(mask!=null) {
            if(mask.w!=skin.w || mask.h!=skin.h) check.warn("glow","size "+mask.w+"x"+mask.h+" vs "+skin.w+"x"+skin.h);
            else {
                int n=0,first=0;
                for(int i=0;i<skin.pixels.length;i++) if((mask.pixels[i]>>>24)>0 && (skin.pixels[i]>>>24)==0) {
                    if(n++==0) first=i;
                }
                if(n>0) check.warn("glow",n+" pixels over clear base from "+first%skin.w+","+first/skin.w);
            }
        }
        Map<Rectangle,String> owner=new HashMap<>();
        for(int index=0;index<rig.cubes.size();index++) {
            Cube c=rig.cubes.get(index);
            if(c.missing) check.warn("no UV",c.key);
            for(int side=0;side<6;side++) {
                UV uv=c.faces[side];
                if(uv==null) continue;
                String at=c.key+" "+Cube.DIR[side];
                double u=min(uv.u(),uv.u()+uv.w()),v=min(uv.v(),uv.v()+uv.h());
                double right=u+abs(uv.w()),bottom=v+abs(uv.h());
                if(u<0 || v<0 || right>rig.width || bottom>rig.height) {
                    check.warn("UV outside",fmt("%s (%.1f,%.1f)..(%.1f,%.1f)",at,u,v,right,bottom)); continue;
                }
                int x=(int)floor(u*skin.w/rig.width),y=(int)floor(v*skin.h/rig.height);
                int w=(int)ceil(right*skin.w/rig.width)-x,h=(int)ceil(bottom*skin.h/rig.height)-y;
                if(w*h==0) continue;
                patches.add(new Patch(index,side,x,y,w,h));
                var rect=new Rectangle(x,y,w,h);
                if(owner.putIfAbsent(rect,at)!=null) continue; // Shared and mirrored UVs.
                int overlap=0,paint=0;
                for(int row=y;row<y+h;row++) for(int col=x;col<x+w;col++) {
                    int k=row*skin.w+col;
                    if(used.get(k)) overlap++;
                    used.set(k);
                    if((skin.pixels[k]>>>24)>=26) paint++;
                }
                if(overlap>0) {
                    for(var entry:owner.entrySet()) if(!entry.getKey().equals(rect) && entry.getKey().intersects(rect)) {
                        check.warn("UV overlap",at+" with "+entry.getValue()+" at "+x+","+y+" ("+overlap+" px)"); break;
                    }
                }
                boolean solid=c.size.x*c.size.y*c.size.z>0;
                if(paint==0 && solid && w*h>=4) check.note("clear face",at+" "+x+","+y+" ("+w*h+" px)");
            }
        }
        for(int i=used.nextSetBit(0);i>=0;i=used.nextSetBit(i+1)) if((skin.pixels[i]>>>24)<26) holes++;
    }
    String summary() {
        return fmt("%dx%d | %d unused, %d clear in UVs | gray = unused, pink = clear, numbers = cube index",
            skin.w,skin.h,skin.w*skin.h-used.cardinality(),holes);
    }
    BufferedImage image() {
        require(!rig.missing,"No texture for "+rig.name);
        int k=clamp(1024/max(skin.w,skin.h),1,24),w=k*skin.w,h=k*skin.h;
        int rows=max(24,max(h/17,(rig.cubes.size()+3)/4));
        require(rig.cubes.size()<=240 && max(w,h)<=2048,"Atlas too large to label");
        int cols=(rig.cubes.size()+rows-1)/rows;
        BufferedImage img=new BufferedImage(w+190*cols+12,max(h,rows*17+12),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=img.createGraphics();
        g.setColor(new Color(0x1a2431)); g.fillRect(0,0,img.getWidth(),img.getHeight());
        for(int i=0;i<skin.pixels.length;i++) {
            int x=i%skin.w,y=i/skin.w,color=skin.pixels[i];
            if(!used.get(i)) color=((x+y)&1)==0?0x333e49:0x404e5b;
            else if((color>>>24)<26) color=0xac526c;
            g.setColor(new Color(color)); g.fillRect(x*k,y*k,k,k);
        }
        Map<Rectangle,Patch> labels=new LinkedHashMap<>();
        for(Patch p:patches) {
            Rectangle rect=new Rectangle(p.x*k,p.y*k,p.w*k,p.h*k);
            g.setColor(new Color(0x99a4fcff,true));
            g.drawRect(rect.x,rect.y,rect.width-1,rect.height-1);
            if(rect.width>=16 && rect.height>=13) labels.putIfAbsent(rect,p);
        }
        g.setFont(new Font("Monospaced",Font.BOLD,11));
        for(var entry:labels.entrySet()) {
            Rectangle r=entry.getKey();
            int index=entry.getValue().cube;
            int x=r.x+2,y=r.y+11;
            g.setColor(new Color(0xb5000000,true));g.fillRect(x-1,y-10,7*Integer.toString(index).length()+1,11);
            g.setColor(Color.WHITE);g.drawString(Integer.toString(index),x,y);
        }
        g.setFont(new Font("Monospaced",Font.PLAIN,12));
        for(int i=0;i<rig.cubes.size();i++) {
            int x=w+10+i/rows*190,y=17+(i%rows)*17;
            g.setColor(new Color(0x91edf0));g.drawString(fmt("%3d",i),x,y);
            g.setColor(Color.WHITE);g.drawString(rig.cubes.get(i).key,x+30,y);
        }
        g.dispose();
        return img;
    }

    // Mean adjacent luma change and share of hard edges, excluding alpha borders.
    static double[] character(Skin s) {
        double sum=0,hard=0,n=0;
        int[] values=new int[s.pixels.length];
        for(int i=0;i<s.pixels.length;i++) {
            int c=s.pixels[i];
            if((c>>>24)<128) continue;
            int y=1+((54*(c>>16&255)+183*(c>>8&255)+19*(c&255))>>8);
            values[i]=y;
            for(int k=0;k<2;k++) {
                int j=k==0?i-1:i-s.w;
                if(j<0 || (k==0 && i%s.w==0) || values[j]==0) continue;
                int d=abs(y-values[j]); n++; sum+=d;
                if(d>=64) hard++;
            }
        }
        return new double[]{sum/max(1,n),100*hard/max(1,n)};
    }
    static double[] baseline;
    static synchronized double[] vanillaRange(Assets assets) throws IOException {
        if(baseline!=null) return baseline;
        double[] r={255,0,100,0};
        for(String name:List.of("creeper","fox","iron_golem","zombie","skeleton","wolf","panda","goat","sheep","spider","villager","snow_golem","turtle","dolphin","allay")) {
            double[] scores=character(assets.skin("entity/"+name+"/"+name));
            for(int i=0;i<2;i++) { r[i*2]=min(r[i*2],scores[i]); r[i*2+1]=max(r[i*2+1],scores[i]); }
        }
        return baseline=r;
    }
}
