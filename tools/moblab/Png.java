package moblab;

import java.awt.image.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static moblab.Assets.*;

final class Png implements AutoCloseable {
    final DataOutputStream out;
    final int width,height,frames,fps;
    final Deflater compressor=new Deflater(1);
    final CRC32 crc=new CRC32();
    final byte[] scanline,buffer=new byte[32768];
    int sequence,index;

    Png(OutputStream stream,int width,int height,int frames,int fps) throws IOException {
        out=new DataOutputStream(stream);
        this.width=width; this.height=height; this.frames=frames; this.fps=fps;
        scanline=new byte[1+width*4];
        out.writeLong(0x89504e470d0a1a0aL);
        chunk("IHDR",ByteBuffer.allocate(13).putInt(width).putInt(height).put((byte)8).put((byte)6).array());
        if(frames>1) chunk("acTL",ByteBuffer.allocate(8).putInt(frames).putInt(0).array());
    }
    void chunk(String tag,byte[] data) throws IOException { chunk(tag,data,data.length); }
    void chunk(String tag,byte[] data,int length) throws IOException {
        byte[] kind=tag.getBytes(US_ASCII);
        crc.reset(); crc.update(kind); crc.update(data,0,length);
        out.writeInt(length); out.write(kind); out.write(data,0,length); out.writeInt((int)crc.getValue());
    }
    void drain() throws IOException {
        int start=index==0?0:4;
        int n=compressor.deflate(buffer,start,buffer.length-start);
        if(n==0) return;
        if(index>0) ByteBuffer.wrap(buffer).putInt(sequence++);
        chunk(index==0?"IDAT":"fdAT",buffer,start+n);
    }
    void frame(BufferedImage image) throws IOException {
        if(frames>1) chunk("fcTL",ByteBuffer.allocate(26).putInt(sequence++).putInt(width).putInt(height)
            .putLong(0).putShort((short)1).putShort((short)fps).array());
        boolean alpha=image.getType()==BufferedImage.TYPE_INT_ARGB;
        int[] pixels=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        compressor.reset();
        for(int y=0,i=0;y<height;y++) {
            for(int x=0,k=1;x<width;x++) {
                int p=pixels[i++];
                scanline[k++]=(byte)(p>>>16); scanline[k++]=(byte)(p>>>8);
                scanline[k++]=(byte)p; scanline[k++]=alpha?(byte)(p>>>24):(byte)255;
            }
            compressor.setInput(scanline);
            while(!compressor.needsInput()) drain();
        }
        compressor.finish();
        while(!compressor.finished()) drain();
        index++;
    }
    public void close() throws IOException {
        compressor.end();
        try(out) { if(index==frames) chunk("IEND",new byte[0]); }
    }
    static Path film(Preview p) throws IOException {
        int fps=count(p.o,"fps",12,1,30);
        int frames=Math.max(2,(int)Math.round(fps*p.duration));
        require(frames<=180 && (long)frames*p.size*p.size<=30000000,"Reduce film duration, fps or size");
        Camera cam=new Camera(p.o,p.view);
        for(int i=0;i<frames;i++) cam.fit(p.geometry(p.time+i/(double)fps,cam));
        Path path=p.assets.output(".apng");
        try(var stream=Files.newOutputStream(path); Png png=new Png(stream,p.size,p.size,frames,fps)) {
            for(int i=0;i<frames;i++) png.frame(p.render(p.time+i/(double)fps,cam,cam.span(),p.size,p.size).image);
        }
        return path;
    }
}
