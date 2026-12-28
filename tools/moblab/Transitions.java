package moblab;

import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

final class Transitions {
    record Fade(double start,double length) {}
    final List<String> report=new ArrayList<>();
    final List<Fade> fades=new ArrayList<>();
    final Map<Integer,Map<String,Pose>> frozen=cache(16);
    final boolean crossfade;
    final double ticks;

    Transitions(JsonObject config) {
        String mode=str(config,"blend_mode","geckolib");
        require(mode.equals("geckolib") || mode.equals("crossfade"),"Unknown blend_mode "+mode);
        crossfade=mode.equals("crossfade");
        ticks=num(config,"blend",4);
    }
    static String canonical(Rig rig,String name) {
        if(name.equals("rest") || name.contains("+") || name.contains("@") || name.equals("walk")) return name;
        return rig.clip(name).name();
    }
    void prepare(JsonObject actor,Rig rig,int index) {
        double start=num(actor,"start",0);
        double hidden=flag(actor,"hidden")?start:Double.POSITIVE_INFINITY;
        String current=canonical(rig,rig.animation(actor));
        String who=index+" "+str(actor,"name",rig.name);
        for(JsonElement e:arr(actor,"keys")) {
            JsonObject key=e.getAsJsonObject();
            double time=num(key,"t",0);
            boolean forgotten=crossfade && time-hidden>=.25;
            if(key.has("hidden")) {
                if(flag(key,"hidden")) hidden=min(hidden,time);
                else {
                    hidden=Double.POSITIVE_INFINITY;
                    if(forgotten) key.addProperty("_fade",-1);
                }
            }
            if(!key.has("animation")) continue;
            String next=canonical(rig,key.get("animation").isJsonNull()?rig.animation(new JsonObject()):str(key,"animation",""));
            double length=0;
            if(time>start && !current.equals(next)) {
                double n=num(key,"blend",num(actor,"blend",ticks));
                require(n>=0,"Negative clip blend");
                length=forgotten?0:n/20;
                String mode=length==0?"cut":fmt("%s %.3fs",crossfade?"crossfade":"blend",length);
                report.add(fmt("%s %.3fs %s -> %s %s | runs %.3fs",who,time,current,next,mode,time+(crossfade?0:length)));
            }
            key.addProperty("_lead",crossfade?0:length);
            key.addProperty("_fade",-1);
            if(crossfade && length>0) {
                key.addProperty("_fade",fades.size());
                fades.add(new Fade(time,length));
            }
            current=next;
        }
    }
    Map<String,Pose> pose(Scene scene,JsonObject actor,JsonObject state,Rig rig,double time) {
        Map<String,Pose> current=rig.poses(state,num(state,"local",0));
        int index=(int)num(state,"_fade",-1);
        if(index<0) return current;
        Fade fade=fades.get(index);
        double s=(time-fade.start)/fade.length;
        if(s>=1) return current;
        Map<String,Pose> old=frozen.get(index);
        if(old==null) {
            double justBefore=nextDown(fade.start);
            JsonObject prior=scene.state(actor,justBefore);
            if(prior==null) return current;
            old=pose(scene,actor,prior,rig,justBefore);
            frozen.put(index,old);
        }
        mix(old,current,s);
        return current;
    }
    static void mix(Map<String,Pose> old,Map<String,Pose> current,double s) {
        double f=s*s*(3-2*s);
        for(var entry:current.entrySet()) {
            Pose a=old.get(entry.getKey()),b=entry.getValue();
            if(a==null) continue;
            double way=zero(a.s)?1:zero(b.s)?0:f;
            V d=b.r.sub(a.r);
            b.r=b.r.sub(new V(Motion.wrap(d.x),Motion.wrap(d.y),Motion.wrap(d.z)).mul(1-way));
            b.t=a.t.mix(b.t,way);
            b.s=a.s.mix(b.s,f);
        }
    }
    static boolean zero(V scale) { return scale.x+scale.y+scale.z<.01; }
}
