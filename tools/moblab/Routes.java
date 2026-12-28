package moblab;

import java.io.*;
import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

final class Routes {
    static final double EPS=1e-6;
    record Block(String name,V lo,V hi,boolean water) {}
    record Cell(int x,double y,int z) {}
    record Node(Cell cell,V at,double cost,double rank,Node from) {}
    final List<Block> blocks=new ArrayList<>();
    final List<String> events=new ArrayList<>();
    final Map<String,V> sizes=new HashMap<>();
    final Assets assets;
    Routes(Assets assets) { this.assets=assets; }

    void add(String name,V pos,JsonObject spec) {
        boolean water=name.equals("water") || name.equals("minecraft:water");
        if(!water && spec.has("solid") && !flag(spec,"solid")) return;
        double h=num(spec,"height",name.equals("snow")?.125:1);
        blocks.add(new Block(name,pos,pos.add(new V(1,h,1)),water));
        require(blocks.size()<=768,"Scene exceeds 768 collision blocks");
    }
    // Sweep the actor's feet against a block expanded by its hitbox. Touching is allowed.
    static double contact(V a,V b,V box,Block block) {
        double enter=0,exit=1;
        for(int i=0;i<3;i++) {
            double extra=i==1?box.y:box.x*.5;
            double lo=block.lo.axis(i)-extra+EPS,hi=block.hi.axis(i)+(i==1?0:extra)-EPS;
            if(block.water && i==1) hi+=.06;
            double start=a.axis(i),d=b.axis(i)-start;
            if(abs(d)<EPS) { if(start<lo || start>hi) return Double.POSITIVE_INFINITY; }
            else {
                double t0=(lo-start)/d,t1=(hi-start)/d;
                enter=max(enter,min(t0,t1)); exit=min(exit,max(t0,t1));
                if(enter>exit) return Double.POSITIVE_INFINITY;
            }
        }
        return enter;
    }
    boolean clear(V a,V b,V box,boolean swims) {
        for(Block block:blocks) if(!(swims && block.water) && contact(a,b,box,block)<=1) return false;
        return true;
    }
    static V corner(V a,V b) {
        if(b.y>a.y+EPS) return new V(a.x,b.y,a.z);
        if(b.y<a.y-EPS) return new V(b.x,a.y,b.z);
        return b;
    }
    boolean step(V a,V b,V box,boolean swims) {
        if(abs(a.y-b.y)>1+EPS) return false;
        V c=corner(a,b);
        return clear(a,c,box,swims) && (c==b || clear(c,b,box,swims));
    }
    static double distance(V a,V b) { return hypot(a.x-b.x,a.z-b.z)+abs(a.y-b.y); }
    List<V> path(V start,V goal,V box,boolean swims) {
        if(!clear(start,start,box,swims) || !clear(goal,goal,box,swims)) return null;
        if(abs(goal.y)>EPS && blocks.stream().noneMatch(b->(!b.water || swims) && abs(b.hi.y-goal.y)<EPS &&
            goal.x>=b.lo.x && goal.x<b.hi.x && goal.z>=b.lo.z && goal.z<b.hi.z)) return null;
        var open=new PriorityQueue<Node>(Comparator.comparingDouble(Node::rank));
        var best=new HashMap<Cell,Double>();
        Cell first=new Cell(0,start.y,0);
        best.put(first,0.);
        open.add(new Node(first,start,0,distance(start,goal),null));
        while(!open.isEmpty() && best.size()<4096) {
            Node n=open.poll();
            if(n.cost>best.get(n.cell)) continue;
            if(hypot(n.at.x-goal.x,n.at.z-goal.z)<=1.415 && step(n.at,goal,box,swims)) {
                List<V> points=new ArrayList<>();
                points.add(goal);
                for(Node node=n;node!=null;node=node.from) points.add(node.at);
                Collections.reverse(points);
                List<V> route=new ArrayList<>();
                route.add(start);
                for(V to:points) {
                    V from=route.getLast();
                    if(distance(from,to)<EPS) continue;
                    V via=corner(from,to);
                    if(distance(from,via)>EPS && distance(via,to)>EPS) route.add(via);
                    route.add(to);
                }
                return straighten(route,box,swims);
            }
            for(int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++) {
                if(dx==0 && dz==0) continue;
                int ix=n.cell.x+dx,iz=n.cell.z+dz;
                double x=start.x+ix,z=start.z+iz;
                // Flat ground at zero, plus block tops in reach of this step.
                List<Double> levels=new ArrayList<>();
                levels.add(0.);
                for(Block block:blocks) if(!block.water && x>=block.lo.x && x<block.hi.x && z>=block.lo.z && z<block.hi.z &&
                    abs(block.hi.y-n.at.y)<=1+EPS) levels.add(block.hi.y);
                for(double y:levels) {
                    if(abs(y-n.at.y)>1+EPS) continue;
                    Cell cell=new Cell(ix,y,iz);
                    V to=new V(x,y,z);
                    double cost=n.cost+distance(n.at,to);
                    if(cost>=best.getOrDefault(cell,Double.MAX_VALUE)-EPS || !step(n.at,to,box,swims)) continue;
                    best.put(cell,cost);
                    open.add(new Node(cell,to,cost,cost+distance(to,goal),n));
                }
            }
        }
        return null;
    }
    List<V> straighten(List<V> route,V box,boolean swims) {
        List<V> result=new ArrayList<>();
        for(int i=0;i<route.size();) {
            V from=route.get(i);
            result.add(from);
            int next=i+1;
            if(abs(from.y)<EPS) {
                int last=i;
                while(last+1<route.size() && abs(route.get(last+1).y)<EPS) last++;
                while(last>next && !clear(from,route.get(last),box,swims)) last--;
                next=max(next,last);
            }
            i=next;
        }
        return result;
    }
    static JsonObject key(double t,V point) {
        JsonObject k=new JsonObject();
        k.addProperty("t",t);
        k.add("at",Json.tree(new double[]{point.x,point.y,point.z}));
        return k;
    }
    static String xyz(V p) { return fmt("[%.2f, %.2f, %.2f]",p.x,p.y,p.z); }
    static void merge(JsonObject dest,JsonObject src) {
        src.entrySet().forEach(e->{if(!e.getKey().equals("t")) dest.add(e.getKey(),e.getValue());});
    }
    void prepare(JsonObject actor,Rig rig,double duration) throws IOException {
        boolean item=rig==null && !flag(actor,"player");
        if(item && arr(actor,"keys").stream().noneMatch(e->e.getAsJsonObject().has("throw"))) return;
        String mob=item?"item":rig==null?"player":rig.name,who=str(actor,"name",mob);
        if(!sizes.containsKey(mob)) sizes.put(mob,Check.dimensions(assets,mob));
        V registered=sizes.get(mob);
        if(registered==null) registered=item?new V(.25,.25,.25):new V(.6,1.8,.6);
        double width=num(actor,"width",registered.x),height=num(actor,"height",registered.y);
        double scale=num(actor,"scale",1)*(flag(actor,"baby")?.5:1)*(rig==null?1:rig.attributeScale());
        V box=new V(width,height,width).mul(scale);
        String idle=rig!=null && rig.clips.containsKey("misc.idle")?"misc.idle":"rest";
        JsonArray source=arr(actor,"keys"),keys=new JsonArray();
        V at=V.read(actor.get("at"));
        double clock=num(actor,"start",0);
        require(source.size()<=256,"Too many scene keys");
        int walks=0,throwsCount=0;
        Flight flight=null;
        for(JsonElement entry:source) {
            JsonObject k=entry.getAsJsonObject();
            double begin=max(clock,num(k,"t",clock));
            boolean takeover=flight!=null && k.has("at");
            if(flight!=null) {
                at=flight.append(keys,takeover?Math.max(clock,begin-.2):begin);
                if(takeover || k.has("walk_to")) flight=null;
            }
            if(k.has("at")) at=V.read(k.get("at"));
            JsonObject start=key(begin,at);
            merge(start,k);
            if(takeover) {
                start.addProperty("_easeIn",true);
                start.addProperty("_easeOut",true);
            }
            if(k.has("throw")) {
                require(!k.has("walk_to") && ++throwsCount<=12,"Use separate walk and throw keys, at most 12 throws");
                flight=new Flight(blocks,at,box.x,begin,obj(k,"throw"));
            }
            keys.add(start);
            clock=begin;
            if(!k.has("walk_to")) continue;
            require(++walks<=12,"Too many walks");
            V goal=V.read(k.get("walk_to"));
            double speed=num(k,"speed",num(actor,"speed",rig!=null && rig.gait!=null?rig.gait.speed:1.2));
            double patience=num(k,"patience",num(actor,"patience",10));
            require(speed>0 && patience>=0,"Expected positive speed and nonnegative patience");
            boolean swims=k.has("swims")?flag(k,"swims"):flag(actor,"swims");
            List<V> path=path(at,goal,box,swims);
            boolean arrived=path!=null;
            if(path!=null && path.size()>1) {
                String base=str(k,"animation",idle);
                if(base.equals("walk") || base.equals("move.walk")) base=idle;
                start.addProperty("animation",base);
                JsonObject current=start;
                for(V to:path.subList(1,path.size())) {
                    if(clock>=begin+patience-EPS) { arrived=false; break; }
                    V d=to.sub(at);
                    if(hypot(d.x,d.z)>EPS) current.addProperty("heading",toDegrees(atan2(-d.x,-d.z)));
                    double dt=d.length()/speed;
                    if(clock+dt>begin+patience+EPS) {
                        double remaining=begin+patience-clock;
                        to=at.mix(to,remaining/dt);
                        dt=remaining; arrived=false;
                    }
                    at=to;
                    clock+=dt;
                    boolean first=current==start;
                    current=key(clock,at);
                    if(first) current.addProperty("_easeIn",true);
                    keys.add(current);
                    if(!arrived) break;
                }
                if(current!=start) current.addProperty("_easeOut",true);
            }
            JsonObject end=key(clock,at);
            end.addProperty("animation",idle);
            merge(end,obj(k,arrived?"then":"otherwise"));
            if(end.has("at")) at=V.read(end.get("at"));
            keys.add(end);
            String result=path==null?"gave up, no way to "+xyz(goal):
                arrived?fmt("arrived after %.2f s",clock-begin):fmt("gave up after %.2f s before %s",clock-begin,xyz(goal));
            events.add(who+" "+result);
        }
        if(flight!=null) flight.append(keys,Double.POSITIVE_INFINITY);
        actor.add("keys",keys);
        collisions(actor,who,box,duration);
    }
    void collisions(JsonObject actor,String who,V box,double duration) {
        double start=num(actor,"start",0),end=min(num(actor,"end",duration),duration);
        V at=V.read(actor.get("at"));
        boolean visible=!flag(actor,"hidden");
        Set<Block> found=new HashSet<>();
        JsonArray keys=arr(actor,"keys").deepCopy();
        keys.add(key(end,keys.isEmpty()?at:V.read(keys.get(keys.size()-1).getAsJsonObject().get("at"))));
        for(JsonElement e:keys) {
            if(start>end) break;
            JsonObject k=e.getAsJsonObject();
            V next=V.read(k.get("at"));
            double finish=num(k,"t",0);
            if(visible) for(Block b:blocks) {
                if(b.water || found.contains(b)) continue;
                double fraction=contact(at,next,box,b);
                double time=start+fraction*(finish-start);
                if(fraction<=1 && time<=end) {
                    events.add(fmt("Overlap %s with %s %s at %.3f s",who,b.name,xyz(b.lo),time));
                    found.add(b);
                }
            }
            start=finish; at=next;
            if(k.has("hidden")) visible=!flag(k,"hidden");
        }
    }
    String report() { return String.join("\n",events.stream().limit(16).toList())+(events.size()>16?"\n+"+(events.size()-16)+" more":""); }
}
