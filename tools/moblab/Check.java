package moblab;

import java.io.*;
import java.util.*;
import java.util.regex.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

final class Check {
    final Map<String,Set<String>> warnings=new LinkedHashMap<>(),notes=new LinkedHashMap<>();
    void warn(String rule,String at) { add(warnings,rule,at); }
    void note(String rule,String at) { add(notes,rule,at); }
    static void add(Map<String,Set<String>> map,String rule,String at) {
        Set<String> group=map.computeIfAbsent(rule,k->new LinkedHashSet<>());
        if(group.size()<100) group.add(at);
    }
    static void append(StringBuilder text,String level,Map<String,Set<String>> map,int limit) {
        for(var entry:map.entrySet()) {
            var set=entry.getValue();
            text.append("\n").append(level).append(" ").append(entry.getKey()).append(" (").append(set.size());
            if(set.size()==100) text.append("+");
            text.append(") ").append(String.join(" | ",set.stream().limit(limit).toList()));
        }
    }
    static final Pattern HITBOX=Pattern.compile("registerEntityType\\(\\s*\"([a-z_0-9]+)\"[^;]*?\\.sized\\(([.0-9]+)[fF]?,\\s*([.0-9]+)");
    static V dimensions(Assets a,String name) throws IOException {
        if(name.equals("player")) return new V(.6,1.8,.6);
        JsonObject boxes=obj(a.config,"hitboxes");
        if(boxes.has(name)) return V.read(boxes.get(name));
        for(JsonElement path:arr(a.config,"registries")) {
            byte[] data=a.bytes(path.getAsString());
            if(data==null) continue;
            Matcher matches=HITBOX.matcher(new String(data,java.nio.charset.StandardCharsets.UTF_8));
            while(matches.find()) if(matches.group(1).equals(name)) {
                double width=Double.parseDouble(matches.group(2)),height=Double.parseDouble(matches.group(3));
                return new V(width,height,width);
            }
        }
        return null;
    }
    void hitbox(Assets a,Rig r,List<Box> boxes) throws IOException {
        if(boxes.isEmpty()) return;
        V size=dimensions(a,r.name);
        if(size==null) return;
        double width=size.x*r.attributeScale(),height=size.y*r.attributeScale();
        double span=0,top=-1e6,low=1e6;
        for(Box b:boxes) for(V p:b.points) {
            span=max(span,abs(p.x)*2/16); top=max(top,p.y/16); low=min(low,p.y/16);
        }
        String report=fmt("visible %.2f x %.2f, registered %.2f x %.2f blocks",span,top-low,width,height);
        if((top-low)/height>2 || (top-low)/height<.48 || span/width>3.5) note("hitbox",report);
        else dimensions=report;
    }
    String dimensions="";
    void animation(Rig rig,Clip clip) {
        boolean moves=false;
        for(Track track:clip.tracks()) {
            String who=clip.name()+" "+track.bone()+" "+track.channel();
            if(!rig.bones.containsKey(track.bone())) { warn("unknown bone",who); continue; }
            boolean rotation=track.channel().equals("rotation"),scale=track.channel().equals("scale");
            V start=track.sample(0),end=track.sample(clip.length());
            double delta=end.sub(start).length();
            if(rotation) {
                V d=end.sub(start);
                delta=new V(IEEEremainder(d.x,360),IEEEremainder(d.y,360),IEEEremainder(d.z,360)).length();
            }
            if(clip.loop().equals("true") && delta>(rotation?3:scale?.06:.35)) warn("loop seam",who+fmt(" %.2f",delta));
            Key last=null;
            for(Key key:track.keys()) {
                if(key.time()>clip.length()+.001) warn("past end",who+" "+key.time()+"s");
                if(key.value().sub(start).length()>1e-5 || key.expression()!=null) moves=true;
                if(last!=null) {
                    double dt=key.time()-last.time(),jump=key.value().sub(last.value()).length();
                    if(dt<=.051 && jump>(rotation?65:scale?.9:6)) note("jump",who+fmt(" %.2fs %.1f in %.3fs",key.time(),jump,dt));
                }
                last=key;
            }
        }
        if(!moves && !clip.name().startsWith("pose.")) note("static clip",clip.name()+" "+clip.length()+"s");
    }
    static final class Box {
        final Cube cube;
        final V[] points,axes=new V[3];
        final double[] half=new double[3];
        final V center;
        final double radius;
        Box(Cube c,Mat m) {
            cube=c;
            points=c.vertices(m);
            center=points[0].mix(points[7],.5);
            radius=center.sub(points[0]).length();
            for(int i=0;i<3;i++) {
                V edge=points[1<<i].sub(points[0]);
                half[i]=edge.length()*.5;
                axes[i]=edge.unit();
            }
        }
        double extent(V axis) {
            return abs(axis.dot(axes[0]))*half[0]+abs(axis.dot(axes[1]))*half[1]+abs(axis.dot(axes[2]))*half[2];
        }
        double gap(Box other) {
            V d=other.center.sub(center);
            double gap=-1e6;
            for(int i=0;i<3;i++) {
                gap=max(gap,abs(d.dot(axes[i]))-half[i]-other.extent(axes[i]));
                gap=max(gap,abs(d.dot(other.axes[i]))-other.half[i]-extent(other.axes[i]));
                for(int j=0;j<3;j++) {
                    V cross=axes[i].cross(other.axes[j]);
                    if(cross.length()<1e-6) continue;
                    V axis=cross.unit();
                    gap=max(gap,abs(d.dot(axis))-extent(axis)-other.extent(axis));
                }
            }
            return gap;
        }
        boolean solid() { return half[0]>.01 && half[1]>.01 && half[2]>.01; }
        double floor() { return center.y-extent(new V(0,1,0)); }
        static final int[][] FACE={{2,3},{5,4},{0,1}};
        static int texel(Rig rig,Quad face,double u,double v) {
            UV uv=face.uv;
            int x=clamp((int)((uv.u()+u*uv.w())*rig.skin.w/rig.width),0,rig.skin.w-1);
            int y=clamp((int)((uv.v()+v*uv.h())*rig.skin.h/rig.height),0,rig.skin.h-1);
            return rig.skin.pixels[y*rig.skin.w+x];
        }
        static boolean painted(Rig rig,Quad a,Quad b) {
            V ax=a.b.sub(a.a),ay=a.d.sub(a.a),bx=b.b.sub(b.a),by=b.d.sub(b.a);
            int w=clamp((int)ceil(ax.length()*3),2,64),h=clamp((int)ceil(ay.length()*3),2,64);
            int count=0;
            for(int i=0;i<w;i++) for(int j=0;j<h;j++) {
                double u=(i+.5)/w,v=(j+.5)/h;
                V d=a.a.add(ax.mul(u)).add(ay.mul(v)).sub(b.a);
                double x=d.dot(bx)/bx.dot(bx),y=d.dot(by)/by.dot(by);
                if(x<=0 || y<=0 || x>=1 || y>=1) continue;
                int ca=texel(rig,a,u,v),cb=texel(rig,b,x,y);
                if((ca>>>24)>=26 && (cb>>>24)>=26 && ca!=cb && ++count>=3) return true;
            }
            return false;
        }
        String fight(Box other,Rig rig) {
            V delta=other.center.sub(center);
            if(delta.dot(delta)>pow(radius+other.radius,2)) return null;
            for(int i=0;i<3;i++) for(int j=0;j<3;j++) {
                double dot=axes[i].dot(other.axes[j]);
                if(abs(dot)<.999999) continue;
                for(int dir=0;dir<=1;dir++) {
                    int side=FACE[i][dir],side2=FACE[j][dot<0?1-dir:dir];
                    if(cube.faces[side]==null || other.cube.faces[side2]==null) continue;
                    double dist=abs(delta.dot(axes[i])+(2*dir-1)*(other.half[j]-half[i]));
                    if(dist>.002) continue;
                    double area=1;
                    for(int k=1;k<=2;k++) {
                        int a=(i+k)%3,b=(j+k)%3;
                        double u=min(2*half[a],half[a]+other.extent(axes[a])-abs(delta.dot(axes[a])));
                        double v=min(2*other.half[b],other.half[b]+extent(other.axes[b])-abs(delta.dot(other.axes[b])));
                        if(min(u,v)<.18) { area=0; break; }
                        area*=min(u,v);
                    }
                    if(area>=1.5 && painted(rig,new Quad(points,side,cube.faces[side],null,cube.key),
                            new Quad(other.points,side2,other.cube.faces[side2],null,other.cube.key)))
                        return cube.key+" "+Cube.DIR[side]+" / "+other.cube.key+" "+Cube.DIR[side2]+fmt(" offset %.4f",dist);
                }
            }
            return null;
        }
    }
    static List<Box> boxes(Rig rig,JsonObject o,double t) {
        var transforms=rig.matrices(o,t,Mat.I);
        List<Box> boxes=new ArrayList<>();
        for(Cube c:rig.cubes) if(transforms.containsKey(c.bone)) boxes.add(new Box(c,transforms.get(c.bone)));
        return boxes;
    }
    final Set<String> seen=new HashSet<>();
    void inspect(Rig rig,List<Box> boxes,String where,boolean base) {
        Map<String,List<Box>> groups=new HashMap<>();
        Box torso=null;
        int index=0;
        for(Box b:boxes) {
            String bone=b.cube.bone;
            if(b.solid()) groups.computeIfAbsent(bone,k->new ArrayList<>()).add(b);
            if((bone.equals("body") || bone.equals("torso")) && (torso==null || b.radius>torso.radius)) torso=b;
            if(bone.matches("(leg|foot|shin|arm|forearm|knee)_.*") && b.floor()<(base?-1:-3) && seen.add("below"+bone))
                note("below ground",b.cube.key+fmt(" %.2f px ",b.floor())+where);
            for(int j=0;j<index;j++) {
                Box other=boxes.get(j);
                if(!base && bone.equals(other.cube.bone)) continue;
                String clash=b.fight(other,rig);
                if(clash!=null && seen.add("fight"+b.cube.key+"/"+other.cube.key))
                    warn("coplanar",clash+" "+where);
            }
            index++;
        }
        for(var pair:groups.entrySet()) {
            String bone=pair.getKey(), parent=rig.bones.get(bone).parent();
            if(!bone.matches("(leg|foot|shin|arm|forearm|fore|head|jaw|neck|ear|thigh|tail|knee)(_.*)?")) continue;
            if(groups.containsKey(parent)) {
                double gap=1e6;
                for(Box b:pair.getValue()) for(Box p:groups.get(parent)) gap=min(gap,b.gap(p));
                if(gap>(base?1.25:2.5) && seen.add("gap"+bone))
                    note("parent gap",bone+" to "+parent+fmt(" %.2f px ",gap)+where);
            }
            if(torso!=null && bone.matches("(leg|arm|forearm|fore|shin)_.*")) for(Box b:pair.getValue()) {
                if(b.radius<2) continue;
                V d=b.center.sub(torso.center);
                double depth=1e6;
                for(int i=0;i<3;i++) depth=min(depth,torso.half[i]-abs(d.dot(torso.axes[i])));
                if(depth>1.8 && seen.add("inside"+bone)) note("inside torso",b.cube.key+fmt(" center %.2f px ",depth)+where);
            }
        }
    }
    void slide(Rig rig,JsonObject o,int samples) {
        JsonObject args=o.deepCopy();
        args.addProperty("animation","walk");
        double speed=num(o,"speed",1.5);
        double seconds=rig.clips.containsKey("move.walk")?rig.clip("move.walk").length():1;
        Map<String,V> start=new HashMap<>();
        for(int i=0;i<=samples;i++) {
            double t=seconds*i/samples;
            Map<String,Box> feet=new HashMap<>();
            for(Box b:boxes(rig,args,t)) if(b.cube.bone.matches("(foot|leg|shin)_.*"))
                feet.merge(b.cube.bone,b,(x,y)->x.floor()<y.floor()?x:y);
            for(var entry:feet.entrySet()) {
                Box b=entry.getValue(); String bone=entry.getKey();
                if(abs(b.floor())>.65) { start.remove(bone); continue; }
                V p=b.center.sub(b.axes[1].mul(b.half[1])).add(new V(0,0,-16*speed*t));
                V from=start.computeIfAbsent(bone,k->p);
                double slip=hypot(p.x-from.x,p.z-from.z);
                if(slip>3 && seen.add("slide"+bone)) note("foot slide",fmt("%s %.1f px at %.2fs, %.2f blocks/s",bone,slip,t,speed));
            }
        }
    }
    String run(Assets a,JsonObject o) throws IOException {
        Rig r=a.rig(str(o,"mob",""),str(o,"variant",""));
        new Atlas(r,this);
        boolean compare=VANILLA!=null && !VANILLA.isBlank();
        double[] score=Atlas.character(r.skin),ref=compare?Atlas.vanillaRange(a):new double[]{0,255,0,100};
        String texture=compare?fmt("luma change %.1f (vanilla %.1f-%.1f), hard edges %.1f%% (%.1f-%.1f%%)",score[0],ref[0],ref[1],score[1],ref[2],ref[3]):
            fmt("luma change %.1f, hard edges %.1f%% (no game jar)",score[0],score[1]);
        if(score[0]<ref[0]*.8) note("flat",fmt("%.1f",score[0]));
        if(score[0]>ref[1]*1.1 || score[1]>ref[3]*1.1) note("high contrast",fmt("%.1f%% hard",score[1]));
        for(Clip clip:r.clips.values()) animation(r,clip);
        for(Bone b:r.bones.values()) if(b.name().endsWith("_r")) {
            Bone other=r.bones.get(b.name().substring(0,b.name().length()-1)+"l");
            if(other!=null && abs(b.cubes().size()-other.cubes().size())>=2)
                note("asymmetry",b.name()+" "+b.cubes().size()+" vs "+other.cubes().size()+" cubes");
        }
        JsonObject args=o.deepCopy();
        args.addProperty("animation","rest");
        List<Box> base=boxes(r,args,0);
        hitbox(a,r,base);
        inspect(r,base,"rest",true);
        int samples=count(o,"samples",10,2,48);
        String selected=str(o,"animation","");
        List<String> clips=selected.isEmpty()?List.copyOf(r.clips.keySet()):List.of(selected);
        require((long)r.cubes.size()*r.cubes.size()*clips.size()*samples<=12_000_000,"Select one animation or fewer samples");
        for(String name:clips) {
            args.addProperty("animation",name);
            double duration=r.duration(name);
            for(int i=0;i<=samples;i++) {
                double t=duration*i/samples;
                inspect(r,boxes(r,args,t),fmt("%s %.2fs",name,t),false);
            }
        }
        if(o.has("speed") || selected.equals("walk")) slide(r,o,max(samples,24));
        StringBuilder text=new StringBuilder(r.name+" | "+warnings.size()+" warning groups | "+texture);
        if(!dimensions.isEmpty()) text.append("\n").append(dimensions);
        int limit=flag(o,"details")?12:2;
        if(o.has("translucent")?flag(o,"translucent"):r.skin.sheer()) text.append("\nsee-through texture, drawn blended. The mod's renderer needs a translucent render type too");
        append(text,"!",warnings,limit);
        if(!flag(o,"details")) {
            if(notes.containsKey("clear face")) text.append("\n? ").append(notes.remove("clear face").size()).append(" clear faces. details=true for locations");
        }
        append(text,"?",notes,limit);
        return text.toString();
    }
}
