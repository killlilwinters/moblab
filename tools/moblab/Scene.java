package moblab;

import java.io.*;
import java.util.*;
import static moblab.Assets.*;

final class Scene {
    final JsonObject data;
    final Assets assets;
    final Routes routes;
    final List<Quad> fixed=new ArrayList<>();
    final Map<String,Rig> rigs=new HashMap<>();
    final Map<JsonObject,Motion> motion=new IdentityHashMap<>();
    Scene(Assets assets,JsonElement value,JsonObject options) throws IOException {
        this.assets=assets;
        routes=new Routes(assets);
        if(value.isJsonObject()) data=value.getAsJsonObject();
        else {
            String path=value.getAsString();
            if(path.startsWith("{")) data=Json.parse(path).getAsJsonObject();
            else {
                require(path.endsWith(".json"),"Use a checkout-relative scene.json");
                byte[] source=assets.bytes(path);
                require(source!=null,"Scene missing");
                data=json(source);
            }
        }
        require(arr(data,"actors").size()<=12 && arr(data,"particles").size()<=64,"At most 12 actors and 64 particles");
        Blocks blocks=new Blocks(assets);
        for(JsonElement element:arr(data,"blocks")) {
            JsonObject b=element.getAsJsonObject();
            V start=V.read(b.get("at")),size=b.has("size")?V.read(b.get("size")):V.ONE;
            require(size.x>=1 && size.y>=1 && size.z>=1 && size.x*size.y*size.z<=512,"Invalid block fill");
            for(int x=0;x<size.x;x++) for(int y=0;y<size.y;y++) for(int z=0;z<size.z;z++) {
                V at=start.add(new V(x,y,z));
                String name=str(b,"block","snow_block");
                blocks.add(fixed,name,at);
                routes.add(name,at,b);
            }
        }
        for(JsonElement element:arr(data,"actors")) {
            JsonObject actor=element.getAsJsonObject();
            Rig rig=null;
            if(actor.has("mob")) {
                String name=str(actor,"mob",""),variant=str(actor,"variant","");
                rig=assets.rig(name,variant);
                rigs.put(name+":"+variant,rig);
            }
            routes.prepare(actor,rig,num(options,"time",0)+num(options,"duration",num(data,"duration",2)));
            if(rig!=null || flag(actor,"player")) motion.put(actor,new Motion(actor,rig));
        }
    }
    static JsonObject pose(JsonObject source,double time) {
        double prev=num(source,"start",0);
        if(time<prev || time>=num(source,"end",Double.MAX_VALUE)) return null;
        JsonObject state=new JsonObject();
        source.entrySet().forEach(e->{if(!e.getKey().equals("keys")) state.add(e.getKey(),e.getValue());});
        double animationStart=prev;
        for(JsonElement entry:arr(source,"keys")) {
            JsonObject key=entry.getAsJsonObject();
            double t=num(key,"t",0);
            require(t>=prev,"Scene keys must be in time order");
            if(time<t) {
                double f=(time-prev)/(t-prev);
                if(key.has("at")) {
                    V p=V.read(state.get("at")).mix(V.read(key.get("at")),Motion.ease(key,f,t-prev));
                    state.add("at",Json.tree(new double[]{p.x,p.y,p.z}));
                }
                for(String k:List.of("yaw","pitch","roll","scale","walk","lookYaw","lookPitch","thread","rear")) if(key.has(k)) {
                    double a=num(state,k,k.equals("scale")?1:0);
                    double delta=num(key,k,a)-a;
                    if(k.equals("yaw")) delta=flag(key,"snap")?0:Motion.wrap(delta);
                    state.addProperty(k,a+delta*f);
                }
                break;
            }
            if(key.has("animation")) animationStart=t;
            key.entrySet().forEach(e->{if(e.getValue().isJsonNull()) state.remove(e.getKey()); else state.add(e.getKey(),e.getValue());});
            if(key.has("heading")) state.add("yaw",key.get("heading"));
            prev=t;
        }
        state.addProperty("local",time-animationStart+num(state,"offset",0));
        return state;
    }
    JsonObject state(JsonObject actor,double time) {
        JsonObject state=pose(actor,time);
        if(state!=null && motion.containsKey(actor)) motion.get(actor).sample(state,time);
        return state;
    }
    List<Quad> geometry(double time) throws IOException {
        return geometry(time,false);
    }
    List<Quad> geometry(double time,boolean actorsOnly) throws IOException {
        List<Quad> out=actorsOnly?new ArrayList<>():new ArrayList<>(fixed);
        for(JsonElement element:arr(data,"actors")) {
            JsonObject o=state(element.getAsJsonObject(),time);
            if(o==null || flag(o,"hidden") || (actorsOnly && num(o,"scale",1)<=.001)) continue;
            V rot=new V(num(o,"pitch",0),num(o,"yaw",0),num(o,"roll",0));
            Mat m=Mat.pose(V.ZERO,rot,V.read(o.get("at")).mul(16),V.ONE);
            if(o.has("mob")) {
                Rig rig=rigs.get(str(o,"mob","")+":"+str(o,"variant",""));
                require(rig!=null,"Use a separate actor for each mob and variant");
                rig.draw(assets,out,o,num(o,"local",0),m);
            } else if(flag(o,"player")) Props.player(assets,out,m);
            else Props.item(assets,out,str(o,"item",""),m.then(Mat.scale(num(o,"scale",.5))));
            require(out.size()<=20000,"Too many scene faces");
        }
        if(actorsOnly) return out;
        for(JsonElement element:arr(data,"particles")) {
            JsonObject o=pose(element.getAsJsonObject(),time);
            if(o==null) continue;
            double dt=num(o,"local",0),d=num(o,"scale",.08)*16;
            V at=V.read(o.get("at")).add(V.read(o.get("velocity")).mul(dt)).add(new V(0,-.5*num(o,"gravity",0)*dt*dt,0));
            Material mat=new Material(new Skin(Raster.color(str(o,"color","ffffff"))));
            V[] p=Cube.vertices(Mat.I.move(at.mul(16)),V.ONE.mul(-d/2),V.ONE.mul(d/2));
            for(int i=0;i<6;i++) out.add(new Quad(p,i,new UV(0,0,1,1,0),mat,"particle"));
        }
        return out;
    }
}
