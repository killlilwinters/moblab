package moblab;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.Set;
import static moblab.Assets.*;

final class Film {
    final Preview preview;
    final String format;
    final int fps,frames,size;
    final double duration;
    final Camera camera;

    Film(Preview p) {
        preview=p;
        format=str(p.o,"format","apng");
        require(Set.of("apng","gif","mp4").contains(format),"Use format=apng, gif or mp4");
        boolean legacy=format.equals("apng");
        size=p.o.has("size") || legacy?p.size:480;
        fps=count(p.o,"fps",legacy?12:16,1,30);
        frames=Math.max(2,(int)Math.round(fps*p.duration));
        require(frames<=(legacy?180:600) && (long)frames*size*size<=(legacy?30000000:96000000),
            "Reduce film duration, fps or size");
        require(!format.equals("mp4") || size%2==0,"Use an even size for MP4");
        duration=frames/(double)fps;
        camera=new Camera(p.o,p.view);
    }
    double time(int i) { return preview.time+i/(double)fps; }
    BufferedImage render(int i) throws IOException {
        return preview.render(time(i),camera,camera.span(),size,size).image;
    }
    String write() throws IOException {
        String audio="silent";
        Video video=format.equals("mp4")?new Video(this):null;
        for(int i=0;i<frames;i++) preview.fit(camera,time(i));
        if(camera.left>camera.rightmost) camera.fit(preview.geometry(time(0),camera));
        Path path=preview.assets.output("."+format);
        try {
            if(video!=null) audio=video.write(path);
            else if(format.equals("gif")) Gif.write(this,path);
            else try(var stream=Files.newOutputStream(path); Png png=new Png(stream,size,size,frames,fps)) {
                for(int i=0;i<frames;i++) png.frame(render(i));
            }
            double length=format.equals("gif")?Math.round(duration*100)/100.:duration;
            return path+"\n"+fmt("%.3f s | %dx%d | %d bytes | %s",length,size,size,Files.size(path),audio);
        } catch(Exception e) {
            Files.deleteIfExists(path);
            throw e;
        }
    }
}
