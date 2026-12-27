package moblab;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import static java.lang.Math.*;
import static moblab.Assets.*;

// Offline only. The MCP server never accepts a reference directory from a client.
public final class Compare {
    record Reference(JsonObject camera,BufferedImage game) {}
    record Fit(String clip,double time,double error) {}
    record Match(double iou,double mae,double bias,int pixels,double raw,double within) {}
    static final int W=640,H=360;
    static boolean background(int color) {
        int r=color>>16&255,g=color>>8&255,b=color&255;
        return g>r*1.3 && g>b*1.5;
    }
    static BufferedImage reduce(BufferedImage input,int width,int height) {
        BufferedImage output=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        var g=output.createGraphics();
        g.drawImage(input,0,0,width,height,null); g.dispose();
        return output;
    }
    static Match match(BufferedImage game,BufferedImage rendered) {
        long error=0,bias=0;
        int both=0,total=0,actual=0,rawBoth=0,rawTotal=0,within=0;
        for(int y=0;y<game.getHeight();y++) for(int x=0;x<game.getWidth();x++) {
            int a=game.getRGB(x,y),b=rendered.getRGB(x,y);
            boolean real=!background(a),sim=(b>>>24)>0;
            if(real && sim) rawBoth++;
            if(real || sim) rawTotal++;
            if((a>>>24)==0) continue;
            if(real) actual++;
            if(real || sim) total++;
            if(real && sim) {
                both++;
                int maxError=0;
                for(int shift=0;shift<24;shift+=8) {
                    int d=(b>>shift&255)-(a>>shift&255);
                    error+=abs(d); bias+=d;
                    maxError=max(maxError,abs(d));
                }
                if(maxError<=3) within++;
            }
        }
        return new Match((double)both/max(1,total),error/(3.*max(1,both)),bias/(3.*max(1,both)),actual,
            (double)rawBoth/max(1,rawTotal),(double)within/max(1,both));
    }
    // In the capture hall a snow golem left a one-layer pad. Mark its projected footprint
    // independently of the creature, including occluded feet. Keep the raw overlap too.
    static void snow(JsonObject cam,BufferedImage game) {
        JsonObject options=new JsonObject();
        options.addProperty("background","transparent");
        Raster mask=new Raster(new Camera(cam,"front"),options,W,H,1);
        var faces=new ArrayList<Quad>();
        Quad.box(faces,Mat.I,new V(-8,0,-8),new V(16,2,16),new Material(new Skin(-1)),0,0,"snow");
        mask.draw(faces);
        for(int y=0;y<H;y++) for(int x=0;x<W;x++) if(mask.pixels[y*W+x]!=0) {
            int pixel=game.getRGB(x,y);
            game.setRGB(x,y,pixel&0xffffff);
        }
    }
    static BufferedImage render(Preview p,JsonObject camera,String clip,double time,int w,int h) throws IOException {
        p.o.addProperty("animation",clip);
        var cam=new Camera(camera,str(camera,"view","front"));
        return p.render(time,cam,1,w,h).image;
    }
    static Fit test(Preview p,List<Reference> views,Fit best,String clip,double t) throws IOException {
        double loss=0;
        for(var ref:views) {
            BufferedImage img=render(p,ref.camera,clip,t,ref.game.getWidth(),ref.game.getHeight());
            Match m=match(ref.game,img);
            loss+=100*(1-m.iou)+m.mae*.25;
        }
        return loss<best.error?new Fit(clip,t,loss):best;
    }
    static Fit fit(Preview p,List<Reference> refs) throws IOException {
        var views=refs.stream().limit(2).map(r->new Reference(r.camera,reduce(r.game,256,144))).toList();
        Rig rig=p.rigs.getFirst();
        Fit best=test(p,views,new Fit("rest",0,Double.MAX_VALUE),"rest",0);
        for(Clip c:rig.clips.values()) {
            if(!c.name().matches("misc\\.(idle|lurk|dormant|sleep|crack|rise|captive|graze)|move\\.leap|pose\\..*|rise\\..*")) continue;
            for(int i=0;i<=32;i++) best=test(p,views,best,c.name(),i*c.length()/32);
        }
        if(!best.clip.equals("rest")) {
            double t=best.time, length=rig.duration(best.clip);
            for(int i=-8;i<=8;i++) best=test(p,views,best,best.clip,clamp(t+i*length/256,0,length));
        }
        return best;
    }
    static List<Reference> load(Path directory,List<JsonObject> cameras) throws IOException {
        List<Reference> refs=new ArrayList<>();
        for(JsonObject cam:cameras) {
            String file=str(cam,"file","");
            require(file.matches("[a-z0-9_]+\\.png"),"Invalid reference name");
            Path path=directory.resolve(file);
            if(!Files.isRegularFile(path)) continue;
            var game=ImageIO.read(path.toFile());
            var reduced=reduce(game,W,H);
            refs.add(new Reference(cam,reduced));
        }
        return refs;
    }
    static BufferedImage compare(Preview p,List<Reference> refs,Fit fit,PrintWriter log) throws IOException {
        String name=p.rigs.getFirst().name;
        BufferedImage sheet=new BufferedImage(2*W,refs.size()*(H+26),BufferedImage.TYPE_INT_RGB);
        var g=sheet.createGraphics();
        g.setColor(new Color(0x182333)); g.fillRect(0,0,sheet.getWidth(),sheet.getHeight());
        g.setFont(new Font("Dialog",Font.BOLD,14));
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int y=0;
        for(Reference ref:refs) {
            JsonObject cam=ref.camera;
            String view=str(cam,"view","");
            BufferedImage img=render(p,cam,fit.clip,fit.time,W,H);
            Match m=match(ref.game,img);
            String stats=fmt("IoU %.1f%%    RGB error %.1f    bias %+.1f",100*m.iou,m.mae,m.bias);
            log.println(fmt("%s,%s,%s,%.4f,%.4f,%.2f,%.2f,%d,%.4f,%.4f",name,view,fit.clip,fit.time,m.iou,m.mae,m.bias,m.pixels,m.raw,m.within));
            g.setColor(Color.WHITE);
            g.drawString("Minecraft    /    "+name+"    /    "+view,10,y+18);
            g.drawString("Moblab    /    "+fit.clip+fmt(" %.2fs    /    ",fit.time)+stats,W+10,y+18);
            y+=26;
            for(int row=0;row<H;row++) for(int col=0;col<W;col++)
                ref.game.setRGB(col,row,ref.game.getRGB(col,row)|0xff000000);
            g.drawImage(ref.game,0,y,null);
            g.setColor(new Color(0x5e9831)); g.fillRect(W,y,W,H);
            g.drawImage(img,W,y,null);
            y+=H;
        }
        g.dispose();
        return sheet;
    }
    static void tile(BufferedImage overview,int index,String name,BufferedImage pair,int views) {
        Graphics2D g=overview.createGraphics();
        int x=(index%3)*524,y=(index/3)*284;
        g.setColor(new Color(0x1a2534));g.fillRect(x,y,524,284);
        g.setColor(new Color(0xe7f1f6));g.setFont(new Font("Dialog",Font.BOLD,14));
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.drawString(name+"    /    Minecraft",x+8,y+18);
        g.drawString("Moblab",x+270,y+18);
        int top=(views>1?H+26:0)+26;
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        for(int side=0;side<2;side++) {
            int left=side*W+(W-H)/2,ox=x+side*262;
            g.drawImage(pair,ox,y+25,ox+258,y+283,left,top,left+H,top+H,null);
        }
        g.dispose();
    }
    public static void main(String... args) throws Exception {
        ImageIO.setUseCache(false);
        Assets assets=new Assets(Path.of(".").toAbsolutePath().toString(),"");
        Path directory=Path.of(args[0]);
        var manifest=json(Files.readAllBytes(directory.resolve("cameras.json")));
        Map<String,List<JsonObject>> cameras=new LinkedHashMap<>();
        for(JsonElement e:arr(manifest,"pictures")) {
            JsonObject cam=e.getAsJsonObject();
            // Spectator flight changes the configured vertical FOV by 1.1.
            cam.addProperty("vertical_fov",num(cam,"vertical_fov",40)*num(manifest,"fovMultiplier",1.1));
            String name=id(str(cam,"entity","").replace(assets.namespace+":",""));
            if(args.length==1 || Arrays.asList(args).contains(name)) cameras.computeIfAbsent(name,k->new ArrayList<>()).add(cam);
        }
        Path out=Files.createTempDirectory(assets.outputDirectory(),"comparison-");
        System.out.println(out);
        require(!cameras.isEmpty() && cameras.size()<=90,"Expected 1 to 90 rigs");
        BufferedImage overview=new BufferedImage(1572,284*((cameras.size()+2)/3),BufferedImage.TYPE_INT_RGB);
        int index=0;
        try(var log=new PrintWriter(Files.newBufferedWriter(out.resolve("metrics.csv")))) {
            log.println("mob,view,clip,seconds,iou,mae,bias,game_pixels,raw_iou,within_3");
            for(var entry:cameras.entrySet()) {
                String name=entry.getKey();
                var refs=load(directory,entry.getValue());
                if(refs.isEmpty()) { System.out.println(name+" missing"); continue; }
                JsonObject o=new JsonObject(); o.addProperty("mob",name);o.addProperty("background","transparent");
                o.addProperty("yaw",0);
                Preview preview=new Preview(assets,o,false);
                Fit fit=fit(preview,refs);
                System.out.println(name+" "+refs.size()+" "+fit);
                for(Reference ref:refs) snow(ref.camera,ref.game);
                var image=compare(preview,refs,fit,log);
                tile(overview,index++,name,image,refs.size());
                Files.write(out.resolve(name+".png"),Moblab.png(image));
                log.flush();
            }
        }
        Files.write(out.resolve("overview.png"),Moblab.png(overview));
    }
}
