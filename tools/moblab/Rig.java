package moblab;

import java.io.*;
import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

record Bone(String name,String parent,V pivot,V rotation,List<Cube> cubes) {}
record Key(double time,V value,String ease,Molang.Vector expression) {
    V at(double t,double life) { return expression==null?value:expression.at(t,life); }
}
record Track(String bone,String channel,List<Key> keys) {
    static Key key(double t,JsonElement value) {
        String ease="linear";
        if(value.isJsonObject()) {
            JsonObject o=value.getAsJsonObject();
            ease=str(o,"easing","linear");
            value=o.get("vector");
            require(value!=null,"Expected a keyframe vector");
        }
        try { return new Key(t,V.read(value),ease,null); }
        catch(NumberFormatException e) {
            Molang.Vector expr=Molang.vector(value);
            return new Key(t,expr.at(t,t),ease,expr);
        }
    }
    static Track load(String name,String ch,JsonElement data) {
        List<Key> list=new ArrayList<>();
        if(data.isJsonObject() && !data.getAsJsonObject().has("vector"))
            data.getAsJsonObject().entrySet().forEach(e->list.add(key(Double.parseDouble(e.getKey()),e.getValue())));
        else list.add(key(0,data));
        list.sort(Comparator.comparingDouble(Key::time));
        require(!list.isEmpty(),"Empty "+name+" "+ch);
        return new Track(name,ch,list);
    }
    V sample(double time) { return sample(time,time); }
    V sample(double time,double life) {
        Key a=keys.getFirst();
        if(time<=a.time()) return a.at(time,life);
        for(int i=1;i<keys.size();i++) {
            Key b=keys.get(i);
            if(time<=b.time()) {
                double t=(time-a.time())/(b.time()-a.time());
                double f=switch(b.ease()) {
                    case "linear" -> t;
                    case "easeInSine" -> 1-cos(PI*t/2);
                    case "easeOutSine" -> sin(PI*t/2);
                    case "easeInOutSine" -> (1-cos(PI*t))/2;
                    case "easeInQuad" -> t*t;
                    case "easeOutQuad" -> t*(2-t);
                    case "easeInOutQuad" -> t<.5?2*t*t:1-2*(1-t)*(1-t);
                    case "step" -> floor(t);
                    default -> throw new IllegalArgumentException("Unsupported easing "+b.ease());
                };
                return a.at(time,life).mix(b.at(time,life),f);
            }
            a=b;
        }
        return a.at(time,life);
    }
}

record Clip(String name,double length,String loop,List<Track> tracks,JsonObject sounds) {
    static Clip load(String name,JsonObject json) {
        List<Track> tracks=new ArrayList<>();
        obj(json,"bones").entrySet().forEach(entry -> {
            JsonObject bone=entry.getValue().getAsJsonObject();
            for(String ch:List.of("rotation","position","scale"))
                if(bone.has(ch)) tracks.add(Track.load(entry.getKey(),ch,bone.get(ch)));
        });
        double end=tracks.stream().mapToDouble(t->t.keys().getLast().time()).max().orElse(0);
        return new Clip(name,num(json,"animation_length",end),str(json,"loop","false"),tracks,obj(json,"sound_effects"));
    }
    void apply(Map<String,Pose> poses,double seconds,double weight,boolean additive) {
        double t=loop.equals("true") && length>0 && seconds>length ? seconds%length : min(length,seconds);
        for(Track track:tracks) {
            Pose p=poses.get(track.bone());
            if(p==null) continue;
            V value=track.sample(t,seconds);
            switch(track.channel()) {
                case "rotation" -> p.r=additive?p.r.add(value.mul(weight)):p.r.mix(value,weight);
                case "position" -> p.t=additive?p.t.add(value.mul(weight)):p.t.mix(value,weight);
                case "scale" -> p.s=additive?p.s.mul(V.ONE.mix(value,weight)):p.s.mix(value,weight);
            }
        }
    }
}

final class Pose {
    V r=V.ZERO,t=V.ZERO,s=V.ONE;
    boolean hide;
    void turn(double x,double y,double z) { r=r.add(new V(x,y,z).mul(180/PI)); }
}

final class Rig {
    final String name;
    final Map<String,Bone> bones=new LinkedHashMap<>();
    final Map<String,Clip> clips=new LinkedHashMap<>();
    final List<Cube> cubes=new ArrayList<>();
    final Skin skin,glow;
    final int width,height,weight;
    final boolean missing;
    final Gait gait;
    Rig(String name,JsonObject geo,JsonObject animation,byte[] texture,byte[] mask,Gait gait) throws IOException {
        this.gait=gait;
        this.name=name;
        JsonObject model=arr(geo,"minecraft:geometry").get(0).getAsJsonObject(), desc=obj(model,"description");
        width=count(desc,"texture_width",64,1,4096);
        height=count(desc,"texture_height",64,1,4096);
        missing=texture==null;
        skin=missing?new Skin(0xffff00ff):new Skin(texture);
        glow=mask==null?null:new Skin(mask);
        Map<String,Bone> remaining=new LinkedHashMap<>();
        for(JsonElement entry:arr(model,"bones")) {
            JsonObject b=entry.getAsJsonObject();
            String n=str(b,"name","");
            List<Cube> parts=new ArrayList<>();
            for(JsonElement e:arr(b,"cubes")) {
                Cube cube=new Cube(e.getAsJsonObject(),b,parts.size());
                parts.add(cube);
                cubes.add(cube);
            }
            require(!n.isEmpty() && !remaining.containsKey(n),"Empty or duplicate bone "+n);
            remaining.put(n,new Bone(n,str(b,"parent",""),V.read(b.get("pivot")),V.read(b.get("rotation")),parts));
        }
        require(remaining.size()<=512 && cubes.size()<=2048,"Rig exceeds 512 bones or 2048 cubes");
        while(!remaining.isEmpty()) {
            boolean changed=remaining.values().removeIf(b->{
                if(!b.parent().isEmpty() && !bones.containsKey(b.parent())) return false;
                bones.put(b.name(),b);
                return true;
            });
            if(!changed) throw new IllegalArgumentException("Unknown parent or cycle at "+remaining.keySet().iterator().next());
        }
        obj(animation,"animations").entrySet().forEach(e->clips.put(e.getKey(),Clip.load(e.getKey(),e.getValue().getAsJsonObject())));
        weight=4*(skin.pixels.length+(glow==null?0:glow.pixels.length))+cubes.size()*800+
            clips.values().stream().flatMap(c->c.tracks().stream()).mapToInt(t->120*t.keys().size()+80).sum();
    }
    Clip clip(String n) {
        if(clips.containsKey(n)) return clips.get(n);
        for(Clip c:clips.values()) if(c.name().endsWith("."+n)) return c;
        throw new IllegalArgumentException(name+" has "+clips.keySet());
    }
    String animation(JsonObject o) { return str(o,"animation",clips.containsKey("misc.idle")?"misc.idle":"rest"); }
    double duration(String mix) {
        double length=0;
        for(String token:mix.split("\\+")) {
            String n=token.split("@")[0];
            if(!n.equals("rest")) length=max(length,n.equals("walk") && !clips.containsKey("move.walk")?1:clip(n).length());
        }
        return length>0?length:1;
    }
    double attributeScale() { return name.equals("goblin_foreman")?1.5:1; }
    double scale(JsonObject o) { return attributeScale()*num(o,"scale",1)*(name.equals("runaway_parcel")?.8:1)*(flag(o,"baby")?.55:1); }

    Map<String,Pose> sample(JsonObject o,String mix,double time) {
        Map<String,Pose> poses=new HashMap<>();
        bones.keySet().forEach(n->poses.put(n,new Pose()));
        for(String token:mix.split("\\+")) {
            String[] spec=token.split("@");
            double weight=spec.length>1?Double.parseDouble(spec[1]):1;
            if(spec[0].equals("walk") && (!clips.containsKey("move.walk") || gait!=null)) {
                continue;
            } else if(!spec[0].equals("rest")) {
                Clip c=clip(spec[0]);
                if(!c.name().equals(str(o,"_moving",""))) c.apply(poses,time,weight,!flag(o,"replace"));
            }
        }
        return poses;
    }
    Map<String,Pose> poses(JsonObject o,double time) {
        String mix=animation(o);
        double walk=num(o,"walk",0);
        if(!o.has("_life") && (!clips.containsKey("move.walk") || gait!=null)) {
            for(String token:mix.split("\\+")) {
                String[] spec=token.split("@");
                if(spec[0].equals("walk")) walk=spec.length>1?Double.parseDouble(spec[1]):1;
            }
        }
        Map<String,Pose> poses=sample(o,mix,time);
        if(o.has("_from")) {
            String prior=str(o,"_from","");
            if(prior.isEmpty()) prior=animation(new JsonObject());
            Map<String,Pose> old=sample(o,prior,num(o,"_priorTime",0));
            double f=num(o,"_mix",1);
            for(var entry:poses.entrySet()) {
                Pose a=old.get(entry.getKey()),b=entry.getValue();
                b.r=new V(Motion.wrap(a.r.x),Motion.wrap(a.r.y),Motion.wrap(a.r.z)).mix(b.r,f);
                b.t=a.t.mix(b.t,f);
                b.s=a.s.mix(b.s,f);
            }
        }
        if(o.has("_moving")) clip(str(o,"_moving","")).apply(poses,num(o,"_phase",0),1,true);
        if(!flag(o,"raw")) {
            adjust(poses,o,mix,time,walk);
            if(gait!=null && (!o.has("gait") || flag(o,"gait")) && gait.enabled(this,mix))
                gait.apply(poses,o,time,walk);
        }
        return poses;
    }
    Map<String,Mat> matrices(JsonObject o,double time,Mat world) {
        return matrices(o,poses(o,time),world);
    }
    Map<String,Mat> matrices(JsonObject o,Map<String,Pose> poses,Mat world) {
        Map<String,Mat> result=new LinkedHashMap<>();
        Mat base=world.then(Mat.scale(scale(o))).move(new V(0,.16,0));
        for(Bone b:bones.values()) {
            Pose p=poses.get(b.name());
            Mat parent=b.parent().isEmpty()?base:result.get(b.parent());
            if(parent!=null && !p.hide && p.s.length()>1e-7)
                result.put(b.name(),parent.then(Mat.pose(b.pivot(),b.rotation().add(p.r),p.t,p.s)));
        }
        return result;
    }
    static Pose at(Map<String,Pose> p,String bone) { return p.computeIfAbsent(bone,k->new Pose()); }
    void adjust(Map<String,Pose> p,JsonObject o,String mix,double time,double walk) {
        boolean baby=flag(o,"baby");
        if(name.equals("raccoon")) {
            String candy=str(o,"candy",mix.contains("wash")?"pink":"none");
            p.forEach((k,v)->{if(k.startsWith("candy_")) v.hide=!k.equals("candy_"+candy);});
            if(mix.matches(".*(wash|search|beg|look).*")) return;
        }
        if(name.equals("rime_weaver")) {
            double thread=num(o,"thread",mix.contains("hang")?2:0);
            at(p,"thread").hide=thread<=0;
            if(thread>0) { at(p,"thread").s=new V(1,thread*16/107.8,1); return; }
        }
        if(name.equals("weeping_frost_statue")) return;
        Pose head=at(p,"head");
        if(gait==null && !name.equals("buried_one")) head.r=head.r.add(new V(num(o,"lookPitch",0),num(o,"lookYaw",0),0));
        if(baby) head.s=V.ONE.mul(1.4);
        if(name.equals("reindeer")) {
            at(p,"nose_red").hide=!flag(o,"redNose");
            at(p,"nose_black").hide=flag(o,"redNose");
            at(p,"antler_r").hide=at(p,"antler_l").hide=baby;
            at(p,"collar").hide=!flag(o,"tamed");
            at(p,"saddle").hide=!flag(o,"saddled");
            double rear=num(o,"rear",0);
            at(p,"root").turn(-.5*rear,0,0);
            at(p,"root").t=at(p,"root").t.add(new V(0,4.5*rear,0));
            for(String leg:List.of("hr","hl","fr","fl")) at(p,"leg_"+leg).turn((leg.startsWith("h")?.5:leg.equals("fr")?-.9:-.6)*rear,0,0);
        }
        if(name.equals("festive_llama")) at(p,"packs").hide=!flag(o,"chested");
        if(name.equals("glacial_foreman") && flag(o,"unarmored")) p.forEach((k,v)->{if(k.startsWith("ice_")) v.hide=true;});
        if(flag(o,"laden")) { at(p,"snowball").hide=true; at(p,"sack").s=V.ONE.mul(1.35); }
        if(gait!=null || walk==0 || (o.has("gait") && !flag(o,"gait"))) return;
        double pos=num(o,"stride",time*20*walk), phase=pos*.6662, step=cos(phase)*min(1,walk);
        if(o.has("_life") && clips.containsKey("move.walk")) {
            if(!mix.contains("walk")) clip("move.walk").apply(p,pos/20,min(1,walk),true);
            return;
        }
        if(bones.keySet().containsAll(List.of("leg_hr","leg_hl","leg_fr","leg_fl"))) {
            for(String leg:List.of("hr","hl","fr","fl"))
                at(p,"leg_"+leg).turn((leg.equals("hr")||leg.equals("fl")?1.3:-1.3)*step,0,0);
            return;
        }
        switch(name) {
            case "frost_brute","glacial_foreman","labyrinth_warden","gilded_warden","nutcracker_golem","frost_king","fallen_arch_deacon","glacial_seraph" -> {
                double stomp=(abs(pos%13-6.5)-3.25)/3.25*walk;
                at(p,"leg_r").turn(1.1*stomp,0,0); at(p,"leg_l").turn(-1.1*stomp,0,0);
                at(p,"arm_r").turn(-.45*stomp,0,0); at(p,"arm_l").turn(.55*stomp,0,0);
                at(p,"torso").turn(0,.12*stomp,.04*stomp);
            }
            case "rime_weaver" -> {
                double[] phases={0,PI,PI/2,1.5*PI};
                for(int i=0;i<4;i++) for(String side:List.of("r","l")) {
                    double amount=.4*walk*(side.equals("r")?1:-1);
                    at(p,"leg_"+i+side).turn(0,-cos(phase*2+phases[i])*amount,0);
                    at(p,"thigh_"+i+side).turn(0,0,abs(sin(phase+phases[i]))*amount);
                }
            }
            case "frost_wraith" -> { at(p,"skirt").turn(.35*walk,0,0); at(p,"tail").turn(.35*walk,0,0); }
            case "buried_one","tallow_mimic","festive_snow_golem","gift_mimic","runaway_parcel" -> {}
            default -> {
                at(p,"leg_r").turn(1.4*step,0,0); at(p,"leg_l").turn(-1.4*step,0,0);
                if(!flag(o,"busy")) { at(p,"arm_r").turn(-step,0,0); at(p,"arm_l").turn(step,0,0); }
            }
        }
    }
    void draw(Assets assets,List<Quad> out,JsonObject o,double time,Mat world) throws IOException {
        draw(assets,out,o,matrices(o,time,world));
    }
    void draw(Assets assets,List<Quad> out,JsonObject o,Map<String,Mat> transforms) throws IOException {
        boolean translucent=o.has("translucent")?flag(o,"translucent"):skin.sheer();
        Material mat=new Material(skin,glow,width,height,flag(o,"phased")?(name.equals("frost_wraith")?70:80)/255.:1,translucent);
        for(Cube c:cubes) {
            Mat m=transforms.get(c.bone);
            if(m==null) continue;
            V[] p=c.vertices(m);
            for(int side=0;side<6;side++) if(c.faces[side]!=null) out.add(new Quad(p,side,c.faces[side],mat,c.key));
        }
        if(o.has("item")) Props.held(assets,out,this,transforms,str(o,"item",""),str(o,"hand",name.equals("raccoon")?"mouth":"hand_item_r"));
    }
}
