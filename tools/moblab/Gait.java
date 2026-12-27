package moblab;

import java.util.*;
import static moblab.Assets.*;

final class Gait {
    record Channel(String bone,String property,Molang.Vector expression) {}
    final List<Channel> channels=new ArrayList<>();
    final Set<String> clips;
    final double speed;

    Gait(JsonObject data) {
        speed=num(data,"speed",1.2);
        require(speed>=0,"Gait speed cannot be negative");
        clips=data.has("clips")?new HashSet<>():null;
        for(JsonElement clip:arr(data,"clips")) clips.add(clip.getAsString());
        for(var entry:obj(data,"bones").entrySet()) {
            JsonObject bone=entry.getValue().getAsJsonObject();
            for(String property:List.of("rotation","position","scale"))
                if(bone.has(property)) channels.add(new Channel(entry.getKey(),property,Molang.vector(bone.get(property))));
        }
    }
    boolean enabled(Rig rig,String mix) {
        if(clips==null) return true;
        for(String layer:mix.split("\\+")) {
            String name=layer.split("@")[0];
            if(name.equals("walk") || clips.contains(name) || (!name.equals("rest") && clips.contains(rig.clip(name).name()))) return true;
        }
        return false;
    }
    void apply(Map<String,Pose> poses,JsonObject o,double time,double walk) {
        var query=new Molang.Query(num(o,"_life",time),num(o,"stride",time*20*walk),Math.clamp(walk,0,1),
            num(o,"lookYaw",0),num(o,"lookPitch",0));
        for(Channel channel:channels) {
            Pose p=poses.get(channel.bone);
            if(p==null) continue;
            V v=channel.expression.at(time,query);
            switch(channel.property) {
                case "rotation" -> p.r=p.r.add(v);
                case "position" -> p.t=p.t.add(v);
                case "scale" -> p.s=p.s.mul(v);
            }
        }
    }
}
