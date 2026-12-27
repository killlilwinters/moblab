package moblab;

import java.awt.image.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.lang.Math.*;

final class Gif {
    // Weighted median cut. Keep exact colors when all of them fit.
    record Color(int rgb,int count) {
        int channel(int shift) { return rgb>>shift&255; }
    }
    static final class Box {
        final List<Color> colors;
        int shift,range,total;
        Box(List<Color> colors) {
            this.colors=colors;
            for(Color c:colors) total+=c.count;
            for(int s=0;s<=16;s+=8) {
                int lo=255,hi=0;
                for(Color c:colors) {
                    lo=min(lo,c.channel(s));
                    hi=max(hi,c.channel(s));
                }
                if(hi-lo>range) { range=hi-lo; shift=s; }
            }
        }
        double score() { return range*sqrt(total); }
        void split(Queue<Box> boxes) {
            colors.sort(Comparator.comparingInt(c->c.channel(shift)));
            int i=0,sum=0;
            while(i<colors.size()-1 && sum*2<total) sum+=colors.get(i++).count;
            boxes.add(new Box(colors.subList(0,i)));
            boxes.add(new Box(colors.subList(i,colors.size())));
        }
        int mean() {
            int rgb=0;
            for(int s=0;s<=16;s+=8) {
                long sum=0;
                for(Color c:colors) sum+=(long)c.channel(s)*c.count;
                rgb|=(int)((sum+total/2)/total)<<s;
            }
            return rgb;
        }
    }
    final int[] palette=new int[256],keys=new int[65536];
    final byte[] values=new byte[65536];
    final DataOutputStream out;
    final int size;
    int used;
    Gif(Film film,DataOutputStream out) throws IOException {
        this.out=out;
        size=film.size;
        var counts=new HashMap<Integer,Integer>();
        int samples=min(12,film.frames);
        for(int i=0;i<samples;i++) {
            int[] pixels=pixels(film.render(i*(film.frames-1)/(samples-1)));
            for(int p:pixels) if(p<0 && counts.size()<32768) counts.merge(p,1,Integer::sum);
        }
        List<Color> colors=new ArrayList<>();
        counts.forEach((p,n)->colors.add(new Color(p,n)));
        if(!colors.isEmpty()) {
            var boxes=new PriorityQueue<Box>(Comparator.comparingDouble(Box::score).reversed());
            boxes.add(new Box(colors));
            while(boxes.size()<min(255,colors.size())) boxes.remove().split(boxes);
            for(Box box:boxes) palette[++used]=box.mean();
        }
    }
    static int[] pixels(BufferedImage image) {
        return ((DataBufferInt)image.getRaster().getDataBuffer()).getData();
    }
    byte index(int p) {
        if(p>=0) return 0;
        int hash=(p*0x9e3779b9)>>>16;
        if(keys[hash]==p) return values[hash];
        int best=1,distance=Integer.MAX_VALUE;
        for(int i=1;i<=used;i++) {
            int q=palette[i],r=(p>>16&255)-(q>>16&255),g=(p>>8&255)-(q>>8&255),b=(p&255)-(q&255);
            int d=3*r*r+5*g*g+2*b*b;
            if(d<distance) { distance=d; best=i; }
        }
        keys[hash]=p;
        return values[hash]=(byte)best;
    }
    void word(int n) throws IOException { out.writeByte(n); out.writeByte(n>>>8); }
    void header() throws IOException {
        out.writeBytes("GIF89a");
        word(size); word(size);
        out.writeByte(0xf7); word(0);
        for(int p:palette) { out.writeByte(p>>16); out.writeByte(p>>8); out.writeByte(p); }
        out.writeBytes("!\377\013NETSCAPE2.0\003\001");
        word(0); out.writeByte(0);
    }

    // GIF emits little-endian codes in blocks of up to 255 bytes.
    final int[] dictionary=new int[8192];
    final byte[] block=new byte[255];
    int bits,pending,width,length;
    void flush() throws IOException {
        out.writeByte(length); out.write(block,0,length); length=0;
    }
    void code(int n) throws IOException {
        pending|=n<<bits;
        bits+=width;
        while(bits>=8) {
            block[length++]=(byte)pending;
            pending>>>=8; bits-=8;
            if(length==255) flush();
        }
    }
    void frame(byte[] data,int left,int top,int w,int h,int delay,boolean clear) throws IOException {
        out.writeBytes("!\371\004");
        out.writeByte(clear?9:5); word(delay); word(0);
        out.writeByte(44); word(left); word(top); word(w); word(h);
        out.writeByte(0); out.writeByte(8);
        Arrays.fill(dictionary,0);
        bits=pending=0;
        width=9; code(256);
        int next=258,prefix=-1;
        for(int y=top;y<top+h;y++) for(int x=left;x<left+w;x++) {
            int value=data[y*size+x]&255;
            if(prefix<0) { prefix=value; continue; }
            int key=prefix<<8|value,slot=(key*0x9e3779b9)>>>19;
            while(dictionary[slot]!=0 && dictionary[slot]>>>12!=key) slot=(slot+1)&8191;
            if(dictionary[slot]!=0) { prefix=dictionary[slot]&4095; continue; }
            code(prefix);
            if(next==(1<<width) && width<12) width++;
            if(next<4096) dictionary[slot]=key<<12|next++;
            else {
                code(256); Arrays.fill(dictionary,0); width=9; next=258;
            }
            prefix=value;
        }
        code(prefix);
        if(next==(1<<width) && width<12) width++;
        code(257);
        if(bits>0) { width=8-bits; code(0); }
        if(length>0) flush();
        out.writeByte(0);
    }
    static void write(Film film,Path path) throws IOException {
        try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(path)))) {
            Gif gif=new Gif(film,out);
            gif.header();
            int size=film.size;
            boolean clear=Raster.color(Assets.str(film.preview.o,"background","8394a8"))==0;
            byte[] prior=new byte[size*size],delta=new byte[prior.length];
            for(int i=0;i<film.frames;i++) {
                int[] rgb=pixels(film.render(i));
                int l=size,t=size,r=-1,b=-1;
                for(int k=0;k<rgb.length;k++) {
                    byte c=gif.index(rgb[k]);
                    if(i!=0 && !clear && prior[k]==c) { delta[k]=0; continue; }
                    delta[k]=prior[k]=c;
                    int x=k%size,y=k/size;
                    l=min(l,x); r=max(r,x); t=min(t,y); b=max(b,y);
                }
                if(r<0) l=r=t=b=0;
                int delay=(int)(round((i+1)*100./film.fps)-round(i*100./film.fps));
                gif.frame(delta,l,t,r-l+1,b-t+1,delay,clear);
            }
            out.writeByte(59);
        }
    }
}
