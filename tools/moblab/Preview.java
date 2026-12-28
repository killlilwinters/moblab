package moblab;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.List;
import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

class Preview {
    final Assets assets;
    final JsonObject o;
    final List<Rig> rigs=new ArrayList<>();
    final String view;
    final Scene scene;
    final double time,duration;
    final int size;
    String hit;
    Preview(Assets assets,JsonObject o,boolean sheet) throws IOException {
        this.assets=assets;
        this.o=o;
        view=str(o,"yaw",str(o,"view","three_quarter"));
        time=num(o,"time",0);
        size=count(o,"size",sheet?288:640,64,sheet?640:1280);
        scene=o.has("scene")?new Scene(assets,o.get("scene"),o):null;
        if(scene==null) {
            String[] names=str(o,"mob","").split(",");
            require(names.length<=10,"At most ten creatures");
            for(String n:names) rigs.add(assets.rig(n.trim(),str(o,"variant","")));
        }
        duration=num(o,"duration",scene!=null?num(scene.data,"duration",2):rigs.getFirst().duration(rigs.getFirst().animation(o)));
        require(duration>0 && duration<=3600,"Invalid duration");
    }
    List<Quad> geometry(double seconds,Camera cam) throws IOException {
        if(scene!=null) return scene.geometry(seconds,false,cam);
        List<Quad> result=new ArrayList<>();
        double edge=Double.NEGATIVE_INFINITY;
        for(Rig rig:rigs) {
            List<Quad> actor=new ArrayList<>();
            rig.draw(assets,actor,o,seconds,Mat.I);
            Camera bounds=new Camera(o,view);
            bounds.fit(actor);
            if(!result.isEmpty()) {
                double shift=edge+6-bounds.left;
                actor.clear();
                rig.draw(assets,actor,o,seconds,Mat.I.move(cam.right.mul(shift)));
                edge=bounds.rightmost+shift;
            } else edge=bounds.rightmost;
            result.addAll(actor);
        }
        if(flag(o,"player")) Props.player(assets,result,Mat.I.move(cam.right.mul(Double.isFinite(edge)?edge+13:0)),seconds);
        require(result.size()<=20000,"Too many faces");
        return result;
    }
    void fit(Camera cam,double seconds) throws IOException {
        if(scene!=null && str(o,"framing","all").equals("actors"))
            cam.fit(scene.geometry(seconds,true,cam));
        else cam.fit(geometry(seconds,cam));
    }
    Raster render(double seconds,Camera cam,double span,int width,int height) throws IOException {
        List<Quad> q=geometry(seconds,cam);
        if(span==0) { cam.fit(q); span=cam.span(); }
        Raster raster=new Raster(cam,o,width,height,span);
        raster.draw(q);
        hit=raster.hit;
        return raster;
    }
    BufferedImage picture() throws IOException { return render(time,new Camera(o,view),0,size,size).image; }
    record Cell(Preview preview,Camera cam,double seconds,String title) {}
    List<Cell> layout() throws IOException {
        List<Cell> cells=new ArrayList<>();
        String ref=str(o,"ref","");
        List<Preview> versions=ref.isEmpty()?List.of(this):List.of(new Preview(new Assets(assets.root.toString(),ref),o,true),this);
        String[] angles=str(o,"angles",o.has("animation") || o.has("frames") || o.has("scene") || !ref.isEmpty()?view:"front,three_quarter,side,back,top").split(",");
        int frames=count(o,"frames",o.has("animation") || o.has("scene")?6:1,1,36);
        int total=frames*angles.length*versions.size();
        require(total<=36 && (long)size*size*total<=5_000_000,"Reduce frames, angles or cell size");
        for(Preview version:versions) for(String angle:angles) {
            Camera cam=new Camera(o,angle.trim());
            for(int i=0;i<frames;i++) {
                double t=time+(frames==1?0:duration*i/(frames-1));
                version.fit(cam,t);
                String label=(ref.isEmpty()?"":version==this?"now  ":ref+"  ")+angle.trim().replace('_',' ')+"    "+fmt("%.2fs",t);
                cells.add(new Cell(version,cam,t,label));
            }
            if(cam.left>cam.rightmost) cam.fit(version.geometry(time,cam));
        }
        return cells;
    }
    BufferedImage sheet() throws IOException {
        List<Cell> cells=layout();
        int n=cells.size(), frames=count(o,"frames",o.has("animation") || o.has("scene")?6:1,1,36);
        int cols=count(o,"columns",frames>1 && frames<=6?frames:(int)ceil(sqrt(n)),1,n);
        int rows=(n+cols-1)/cols;
        require((long)cols*rows*size*(size+24)<=6_500_000,"Reduce cell size or columns");
        BufferedImage img=new BufferedImage(cols*size,rows*(size+24),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=img.createGraphics();
        g.setColor(new Color(0x19232f)); g.fillRect(0,0,img.getWidth(),img.getHeight());
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font("Dialog",Font.PLAIN,12));
        double span=cells.stream().mapToDouble(c->c.cam.span()).max().orElse(1);
        int i=0;
        for(Cell c:cells) {
            int x=i%cols*size,y=i/cols*(size+24);
            BufferedImage tile=c.preview.render(c.seconds,c.cam,span,size,size).image;
            g.drawImage(tile,x,y,null);
            g.setColor(new Color(0xdbe8f3));
            g.setClip(x,y+size,size,24);
            g.drawString(c.title,x+9,y+size+16);
            g.setClip(null);
            i++;
        }
        g.dispose();
        return img;
    }
    static String list(Assets assets,JsonObject o) throws IOException {
        String mob=str(o,"mob","");
        StringBuilder result=new StringBuilder();
        for(String name:mob.isEmpty()?assets.names():List.of(mob)) {
            try {
                Rig rig=assets.rig(name,str(o,"variant",""));
                result.append(name).append("  ").append(rig.bones.size()).append(" bones  ");
                for(Clip c:rig.clips.values()) result.append(c.name()).append(" ").append(c.length()).append("s")
                    .append(c.loop().equals("true")?"* ":" ");
                if(!mob.isEmpty()) result.append("\n").append(String.join(", ",rig.bones.keySet()));
            } catch(Exception e) { result.append(name).append("  ").append(e.getMessage()); }
            result.append('\n');
        }
        return result.toString().stripTrailing();
    }
}
