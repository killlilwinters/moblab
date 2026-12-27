package moblab;

import java.awt.image.DataBufferInt;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static moblab.Assets.*;

final class Video {
    final Film film;
    final Sounds sounds;
    final String encoder;
    static final Semaphore slot=new Semaphore(1,true);
    static final String INSTALL="Install FFmpeg with H.264 and AAC support and set MOBLAB_FFMPEG or add it to PATH";
    Video(Film film) {
        this.film=film;
        encoder=System.getenv("MOBLAB_FFMPEG");
        require(encoder!=null && Files.isRegularFile(Path.of(encoder)),INSTALL);
        String index=System.getenv("MOBLAB_ASSET_INDEX");
        sounds=new Sounds(film.preview.assets,index==null?null:Path.of(index));
        sounds.timeline(film);
        sounds.resolve();
    }
    static List<String> command(String encoder,Film f,Sounds sounds,Path path) {
        String size=f.size+"x"+f.size;
        var args=new ArrayList<>(List.of(encoder,"-hide_banner","-nostdin","-loglevel","error","-y",
            "-filter_threads","1","-filter_complex_threads","1","-threads","1","-f","rawvideo",
            "-pix_fmt","bgr24","-s",size,"-r",""+f.fps,"-i","pipe:0"));
        int n=0;
        StringBuilder graph=new StringBuilder(),mix=new StringBuilder();
        for(Sounds.Play play:sounds.tracks) {
            Sounds.Sample s=play.sample();
            args.addAll(List.of("-threads","1","-protocol_whitelist","file","-f","ogg","-i",s.path().toString()));
            int rate=(int)Math.round(48000*s.pitch());
            long delay=Math.round(48000*play.cue().t());
            n++;
            graph.append(fmt("[%d:a]aresample=48000,asetrate=%d,aresample=48000,"+
                "aformat=sample_fmts=fltp:channel_layouts=stereo,volume=%.6f,adelay=%dS:all=1[a%d];",
                n,rate,s.volume(),delay,n));
            mix.append("[a").append(n).append("]");
        }
        if(n>0) graph.append(mix).append("amix=inputs=").append(n)
            .append(":normalize=0,alimiter=limit=0.8:level=false:latency=true,apad");
        else graph.append("anullsrc=r=48000:cl=stereo");
        graph.append(fmt(",atrim=duration=%.8f[out]",f.duration));
        args.addAll(List.of("-filter_complex",graph.toString(),"-map","0:v","-map","[out]",
            "-c:v","libx264","-threads:v","1","-preset","veryfast","-crf","17","-pix_fmt","yuv420p",
            "-c:a","aac","-threads:a","1","-b:a","160k","-movflags","+faststart",path.toString()));
        return args;
    }
    void frames(OutputStream out) throws IOException {
        byte[] bgr=new byte[film.size*film.size*3];
        for(int i=0;i<film.frames;i++) {
            int[] pixels=((DataBufferInt)film.render(i).getRaster().getDataBuffer()).getData();
            int k=0;
            for(int p:pixels) {
                bgr[k++]=(byte)p; bgr[k++]=(byte)(p>>8); bgr[k++]=(byte)(p>>16);
            }
            out.write(bgr);
        }
    }
    String write(Path path) throws IOException {
        Path log=film.preview.assets.output(".log");
        try {
            slot.acquire();
            try {
                Process process;
                try {
                    process=new ProcessBuilder(command(encoder,film,sounds,path))
                        .redirectErrorStream(true).redirectOutput(log.toFile()).start();
                } catch(IOException e) { throw new IOException(INSTALL,e); }
                try {
                    process.onExit().orTimeout(120,TimeUnit.SECONDS).exceptionally(e->{process.destroyForcibly(); return process;});
                    try(var out=process.getOutputStream()) { frames(out); }
                    if(process.waitFor()!=0) throw new IOException("Encoding failed");
                } catch(IOException e) {
                    String detail;
                    try(var in=Files.newInputStream(log)) { detail=new String(in.readNBytes(300)).strip(); }
                    throw new IOException("FFmpeg: "+(detail.isEmpty()?e.getMessage():detail),e);
                } finally { if(process.isAlive()) process.destroyForcibly(); }
                return sounds.report();
            } finally { slot.release(); }
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Encoding interrupted",e);
        } finally { Files.deleteIfExists(log); }
    }
}
