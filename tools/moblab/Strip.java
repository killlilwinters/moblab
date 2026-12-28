package moblab;

import java.io.IOException;
import java.util.List;
import static java.lang.Math.*;
import static moblab.Assets.*;

final class Strip {
    static final Skin WHITE=new Skin(-1);

    static int color(JsonObject o,int fallback) {
        if(!o.has("color")) return fallback;
        String s=str(o,"color","").replace("#","");
        require(s.matches("[0-9a-fA-F]{6}([0-9a-fA-F]{2})?"),"Use RRGGBB or RRGGBBAA strip color");
        int value=Integer.parseUnsignedInt(s,16);
        return s.length()==6?0xff000000|value:Integer.rotateRight(value,8);
    }
    static int mix(int a,int b,double f) {
        int color=0;
        for(int i=0;i<32;i+=8) color|=(int)round((a>>>i&255)*(1-f)+(b>>>i&255)*f)<<i;
        return color;
    }
    static V point(JsonElement p,Scene.Frame frame) {
        require(p!=null,"A strip needs from and to");
        if(!p.isJsonObject()) return V.read(p).mul(16);
        Mat m=frame.anchor(p.getAsJsonObject());
        return m==null?null:m.t();
    }
    static V endpoint(String key,JsonObject a,JsonObject b,double f,Scene.Frame frame) {
        V start=point(a.get(key),frame);
        if(start==null || !b.has(key) || f==0) return start;
        V end=point(b.get(key),frame);
        return end==null?null:start.mix(end,f);
    }
    static void draw(Assets assets,JsonObject source,Scene.Frame frame,Camera camera,List<Quad> out) throws IOException {
        double prev=num(source,"start",0),time=frame.time,f=0;
        if(time<prev || time>=num(source,"end",Double.MAX_VALUE)) return;
        JsonObject a=new JsonObject(),b=new JsonObject();
        a.fields.putAll(source.fields);
        require(arr(source,"keys").size()<=256,"Too many strip keys");
        for(JsonElement entry:arr(source,"keys")) {
            JsonObject key=entry.getAsJsonObject();
            double t=num(key,"t",prev);
            require(t>=prev,"Order strip keys by time");
            if(t>time) { b=key; f=(time-prev)/(t-prev); break; }
            a.fields.putAll(key.fields);
            prev=t;
        }
        if(flag(a,"hidden")) return;
        V start=endpoint("from",a,b,f,frame),end=endpoint("to",a,b,f,frame);
        if(start==null || end==null) return;
        double width=num(a,"width",.1),sag=num(a,"sag",0);
        width+=(num(b,"width",width)-width)*f;
        sag+=(num(b,"sag",sag)-sag)*f;
        int rgba=color(a,-1);
        rgba=mix(rgba,color(b,rgba),f);
        if(width<=0 || (rgba>>>24)==0) return;
        boolean flat=flag(a,"flat");
        V normal=flat?new V(0,1,0):camera.forward.mul(-1);
        if(flat) {
            start=start.add(normal.mul(.02));
            end=end.add(normal.mul(.02));
        }
        String name=str(a,"texture","");
        if(name.startsWith("entity/")) name=assets.namespace+":"+name;
        Skin skin=name.isEmpty()?WHITE:assets.skin(name);
        Material mat=new Material(skin,null,1,1,(rgba>>>24)/255.,true);
        int steps=sag==0?1:16;
        V p=start;
        for(int i=1;i<=steps;i++) {
            double u=i/(double)steps;
            V q=start.mix(end,u).add(new V(0,-64*sag*u*(1-u),0));
            V side=normal.cross(q.sub(p)).unit().mul(width*8);
            if(side.length()>1e-8) {
                V[] corners={p.add(side),q.add(side),p.sub(side),q.sub(side)};
                Quad quad=new Quad(corners,0,new UV((i-1.)/steps,0,1./steps,1,0),mat,"strip");
                quad.tint=rgba|0xff000000;
                out.add(quad);
            }
            p=q;
        }
    }
}
