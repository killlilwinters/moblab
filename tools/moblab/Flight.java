package moblab;

import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

// Insert tick positions into the normal timeline so movement, attachments and checks agree.
final class Flight {
    final double start;
    final List<V> positions=new ArrayList<>();
    int next=1;

    Flight(List<Routes.Block> blocks,V at,double width,double start,JsonObject spec) {
        this.start=start;
        require(spec.has("velocity"),"A throw needs a velocity in blocks per tick");
        V velocity=V.read(spec.get("velocity"));
        double gravity=num(spec,"gravity",.08),drag=num(spec,"drag",.91);
        require(drag>=0 && drag<=1 && gravity>=0 && Double.isFinite(velocity.length()),"Invalid throw");
        positions.add(at);
        for(int tick=1;tick<=600;tick++) {
            V p=at.add(velocity);
            double floor=0;
            for(Routes.Block b:blocks) {
                if(b.water() || b.hi().y>at.y+Routes.EPS || b.hi().y<=floor) continue;
                if(p.x+width*.5>b.lo().x && p.x-width*.5<b.hi().x &&
                   p.z+width*.5>b.lo().z && p.z-width*.5<b.hi().z) floor=b.hi().y;
            }
            boolean landed=p.y<=floor;
            at=landed?new V(p.x,floor,p.z):p;
            positions.add(at);
            double friction=landed?.546:drag;
            velocity=new V(velocity.x*friction,landed?0:(velocity.y-gravity)*.98,velocity.z*friction);
            if(landed && velocity.length()<.001) break;
        }
    }
    V append(JsonArray keys,double until) {
        while(next<positions.size() && start+next/20.<until-Routes.EPS) {
            JsonObject key=Routes.key(start+next/20.,positions.get(next++));
            key.addProperty("_physics",true);
            keys.add(key);
        }
        if(next==positions.size()) return positions.getLast();
        return positions.get(next-1).mix(positions.get(next),clamp((until-start)*20-next+1,0,1));
    }
}
