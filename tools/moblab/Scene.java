package moblab;

import java.io.*;
import java.util.*;
import static moblab.Assets.*;

final class Scene {
    final JsonObject data;
    final Assets assets;
    final Routes routes;
    final Transitions transitions;
    final List<Quad> fixed=new ArrayList<>();
    final Map<String,Rig> rigs=new HashMap<>();
    final Map<JsonObject,Motion> motion=new IdentityHashMap<>();
    Scene(Assets assets,JsonElement value,JsonObject options) throws IOException {
        this.assets=assets;
        routes=new Routes(assets);
        transitions=new Transitions(assets.config);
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
        require(arr(data,"strips").size()<=96,"At most 96 strips");
        Blocks blocks=assets.models;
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
        double end=num(options,"time",0)+num(options,"duration",num(data,"duration",2));
        int index=0;
        for(JsonElement element:arr(data,"actors")) {
            JsonObject actor=element.getAsJsonObject();
            Rig rig=null;
            if(actor.has("mob")) {
                String name=str(actor,"mob",""),variant=str(actor,"variant","");
                rig=assets.rig(name,variant);
                rigs.put(name+":"+variant,rig);
                if(!actor.has("animation")) actor.addProperty("animation",rig.animation(actor));
            }
            if(rig!=null || flag(actor,"player")) {
                routes.prepare(actor,rig,end);
                if(rig!=null) transitions.prepare(actor,rig,index);
                motion.put(actor,new Motion(actor,rig));
            }
            index++;
        }
        for(JsonElement element:arr(data,"actors")) {
            JsonObject actor=element.getAsJsonObject();
            if(motion.containsKey(actor)) continue;
            JsonElement held=actor.get("held_by");
            for(JsonElement entry:arr(actor,"keys")) {
                JsonObject key=entry.getAsJsonObject();
                if(held!=null && held.isJsonObject() && key.has("throw") && !key.has("at")) {
                    Mat release=release(held.getAsJsonObject(),num(key,"t",0));
                    if(release!=null) {
                        V p=release.t().mul(1./16);
                        key.addProperty("at",new double[]{p.x,p.y,p.z});
                    }
                }
                held=key.get("held_by");
            }
            routes.prepare(actor,null,end);
        }
    }
    Mat release(JsonObject binding,double time) {
        JsonArray actors=arr(data,"actors");
        int holder=count(binding,"actor",0,0,actors.size()-1);
        require(motion.containsKey(actors.get(holder).getAsJsonObject()),"A carrier must be a mob or player");
        Mat at=new Frame(time).anchor(binding);
        return at==null && time>0?new Frame(Math.nextDown(time)).anchor(binding):at;
    }
    static JsonObject pose(JsonObject source,double time) {
        double prev=num(source,"start",0);
        if(time<prev || time>=num(source,"end",Double.MAX_VALUE)) return null;
        JsonObject state=new JsonObject();
        source.entrySet().forEach(e->{if(!e.getKey().equals("keys")) state.add(e.getKey(),e.getValue());});
        double animationStart=prev,blend=0,priorTime=0,useStart=prev,flyStart=prev;
        double swim=flag(source,"swim")?1:0;
        String prior="";
        double swing=flag(source,"swing")?prev:-10,hurt=flag(source,"hurt")?prev:-10;
        double death=flag(source,"dies")?prev:Double.POSITIVE_INFINITY;
        for(JsonElement entry:arr(source,"keys")) {
            JsonObject key=entry.getAsJsonObject();
            double t=num(key,"t",0);
            require(t>=prev,"Scene keys must be in time order");
            if(time<t) {
                double f=(time-prev)/(t-prev);
                if(key.has("arms")) {
                    JsonObject next=new JsonObject();
                    for(String side:List.of("right","left")) {
                        JsonElement arms=key.get("arms");
                        if(arms.isJsonNull()) next.add(side,JsonValue.NULL);
                        else if(arms.getAsJsonObject().has(side)) next.add(side,arms.getAsJsonObject().get(side));
                    }
                    state.add("_armsTo",next);
                    state.addProperty("_armsMix",f*f*(3-2*f));
                }
                if(key.has("at")) {
                    V p=V.read(state.get("at")).mix(V.read(key.get("at")),Motion.ease(key,f,t-prev));
                    state.add("at",Json.tree(new double[]{p.x,p.y,p.z}));
                    if(state.has("_release")) {
                        state.add("_destination",key.get("at"));
                        state.addProperty("_fraction",f);
                    }
                }
                for(String k:List.of("yaw","pitch","roll","scale","walk","lookYaw","lookPitch","thread","rear")) if(key.has(k)) {
                    double a=num(state,k,k.equals("scale")?1:0);
                    double delta=num(key,k,a)-a;
                    if(k.equals("yaw")) delta=flag(key,"snap")?0:Motion.wrap(delta);
                    state.addProperty(k,a+delta*f);
                }
                break;
            }
            if(key.has("animation")) {
                prior=str(state,"animation","");
                priorTime=Math.max(0,t-animationStart-blend)+num(state,"offset",0);
                blend=num(key,"_lead",0);
                animationStart=t;
            }
            if(flag(key,"swing")) swing=t;
            if(key.has("use")) useStart=t;
            if(flag(key,"fallFlying")) flyStart=t;
            swim=swim(swim,state,t-prev);
            if(flag(key,"hurt")) hurt=t;
            if(flag(key,"dies")) death=t;
            if(state.has("held_by") && (!key.has("held_by") || key.get("held_by").isJsonNull()) && !flag(key,"_physics")) {
                if(!key.has("at")) {
                    state.add("_release",state.get("held_by"));
                    state.addProperty("_releaseTime",t);
                }
                state.remove("held_by");
            }
            if(key.has("at") || (key.has("held_by") && !key.get("held_by").isJsonNull())) state.remove("_release");
            for(var e:key.entrySet()) {
                if(e.getValue().isJsonNull()) state.remove(e.getKey());
                else if(e.getKey().equals("arms")) {
                    JsonObject arms=obj(state,"arms").deepCopy();
                    obj(key,"arms").entrySet().forEach(a->arms.add(a.getKey(),a.getValue()));
                    state.add("arms",arms);
                } else state.add(e.getKey(),e.getValue());
            }
            if(key.has("heading")) state.add("yaw",key.get("heading"));
            prev=t;
        }
        if(time>=death+1) return null;
        if(time>=death) state.addProperty("_fall",Math.sqrt(Math.min(1,(time-death)*1.6)));
        if(time<hurt+.5 || time>=death) state.addProperty("_hurt",true);
        double swingTicks=6;
        if(flag(state,"player")) {
            state.addProperty("_useTicks",num(state,"useTicks",(time-useStart)*20));
            state.addProperty("_swim",swim(swim,state,time-prev));
            state.addProperty("_flyTicks",20*(time-flyStart));
            int hand=str(state,"swingHand","right").equals("left")?-1:1;
            Spear spear=Spear.of(PlayerPose.item(state,hand),0,0);
            if(spear!=null) swingTicks=spear.duration();
        }
        if(time<swing+swingTicks/20) state.addProperty("_swing",(time-swing)*20/swingTicks);
        double elapsed=time-animationStart;
        if(elapsed<blend) {
            state.addProperty("_from",prior);
            state.addProperty("_priorTime",priorTime);
            state.addProperty("_mix",elapsed/blend);
            state.addProperty("_delay",blend-elapsed);
        }
        state.addProperty("local",Math.max(0,elapsed-blend)+num(state,"offset",0));
        return state;
    }
    static double swim(double amount,JsonObject state,double seconds) {
        return Math.clamp(amount+(flag(state,"swim")?1:-1)*seconds*20*.09,0,1);
    }
    JsonObject state(JsonObject actor,double time) {
        JsonObject state=pose(actor,time);
        if(state!=null && motion.containsKey(actor)) motion.get(actor).sample(state,time);
        return state;
    }
    record Actor(JsonObject state,Mat world,Rig rig,Map<String,Mat> bones) {
        Mat anchor(JsonObject point) {
            String name=str(point,"bone","");
            Mat at=name.isEmpty()?world:bones.get(name);
            if(!name.isEmpty() && rig!=null) {
                require(rig.bones.containsKey(name),"Unknown bone "+name+" on "+rig.name);
                if(at==null) return null;
                at=at.move(rig.bones.get(name).pivot());
            }
            require(at!=null,"Unknown player or item anchor "+name);
            return at.move(V.read(point.get("offset")).mul(16));
        }
    }
    final class Frame {
        final double time;
        final JsonArray actors=arr(data,"actors");
        final Actor[] models=new Actor[actors.size()];
        final boolean[] ready=new boolean[actors.size()];
        Frame(double time) { this.time=time; }
        Mat anchor(JsonObject point) {
            require(point.has("actor"),"Missing actor index");
            Actor holder=actor(count(point,"actor",0,0,models.length-1));
            return holder==null?null:holder.anchor(point);
        }
        Actor actor(int i) {
            if(ready[i]) return models[i];
            ready[i]=true;
            JsonObject o=state(actors.get(i).getAsJsonObject(),time);
            if(o==null || flag(o,"hidden")) return null;
            V rot=new V(num(o,"pitch",0),num(o,"yaw",0),num(o,"roll",0));
            V at=V.read(o.get("at")).mul(16);
            Mat parent=Mat.I;
            if(!o.has("mob") && !flag(o,"player")) {
                if(o.has("held_by")) {
                    parent=anchor(obj(o,"held_by"));
                    if(parent==null) return null;
                    at=V.ZERO;
                } else if(o.has("_release")) {
                    Mat drop=release(obj(o,"_release"),num(o,"_releaseTime",time));
                    if(drop!=null) at=drop.t().mix(V.read(o.get("_destination")).mul(16),num(o,"_fraction",0));
                }
            }
            Mat m=parent.then(Mat.pose(V.ZERO,rot,at,V.ONE));
            if(o.has("_fall") && !flag(o,"player")) {
                double angle=90*num(o,"_fall",0);
                m=Player.rotate(m,new V(0,4*Math.sin(Math.toRadians(angle)),0),0,0,angle);
            }
            Rig rig=null;
            Map<String,Mat> bones=Map.of();
            if(o.has("mob")) {
                rig=rigs.get(str(o,"mob","")+":"+str(o,"variant",""));
                require(rig!=null,"Use a separate actor for each mob and variant");
                var poses=transitions.pose(Scene.this,actors.get(i).getAsJsonObject(),o,rig,time);
                bones=rig.matrices(o,poses,m);
            } else if(flag(o,"player")) bones=Player.pose(m,o);
            return models[i]=new Actor(o,m,rig,bones);
        }
    }
    List<Quad> geometry(double time,boolean actorsOnly,Camera camera) throws IOException {
        List<Quad> out=actorsOnly?new ArrayList<>():new ArrayList<>(fixed);
        Frame frame=new Frame(time);
        for(int i=0;i<frame.models.length;i++) {
            Actor actor=frame.actor(i);
            if(actor==null) continue;
            JsonObject o=actor.state;
            if(actorsOnly && num(o,"scale",1)<=.001) continue;
            int start=out.size();
            if(actor.rig!=null) actor.rig.draw(assets,out,o,actor.bones);
            else if(flag(o,"player")) Player.draw(assets,out,actor.bones,o);
            else Props.item(assets,out,str(o,"item",""),actor.world.then(Mat.scale(num(o,"scale",.5))));
            if(flag(o,"_hurt") && !flag(o,"player")) for(int n=start;n<out.size();n++) out.get(n).hurt=true;
            require(out.size()<=20000,"Too many scene faces");
        }
        if(actorsOnly) return out;
        for(JsonElement strip:arr(data,"strips"))
            Strip.draw(assets,strip.getAsJsonObject(),frame,camera,out);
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
