package moblab;

import java.io.IOException;
import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

// All translations here are in sixteenths of a block. The hand layer first
// changes from Y-up bones to ModelPart space, then rotates -90 X and 180 Y.
final class HeldItem {
    static final Mat HAND_AXES=new Mat(new V(-1,0,0),new V(0,0,-1),new V(0,1,0),V.ZERO);
    final Assets assets;
    final String name,mode,context;
    final int sign;
    final double ticks;
    HeldItem(Assets assets,String name,int sign,String mode,double ticks,boolean eye) {
        this.assets=assets;
        this.name=name;
        this.sign=eye?1:sign;
        context=eye?"head":sign==1?"thirdperson_righthand":"thirdperson_lefthand";
        this.mode=mode;
        this.ticks=floor(ticks+1e-8);
    }
    static Mat eye(Mat head,int sign) {
        return head.move(new V(0,4,0)).then(scale(new V(-.625,.625,.625))).move(new V(sign*2.5,-1,0));
    }
    static Mat scale(V v) { return Mat.pose(V.ZERO,V.ZERO,V.ZERO,v); }
    static Mat xyz(V r,int sign) {
        return Mat.pose(V.ZERO,new V(-r.x,0,0),V.ZERO,V.ONE)
            .then(Mat.pose(V.ZERO,new V(0,sign*r.y,0),V.ZERO,V.ONE))
            .then(Mat.pose(V.ZERO,new V(0,0,-sign*r.z),V.ZERO,V.ONE));
    }
    static V limit(V v,double n) {
        return new V(clamp(v.x,-n,n),clamp(v.y,-n,n),clamp(v.z,-n,n));
    }
    Mat display(JsonObject model) {
        JsonObject d=obj(obj(model,"display"),context);
        V offset=limit(V.read(d.get("translation")),80).mul(new V(sign,1,1));
        V size=d.has("scale")?limit(V.read(d.get("scale")),4):V.ONE;
        return Mat.I.move(offset).then(xyz(V.read(d.get("rotation")),sign)).then(scale(size))
            .then(xyz(V.read(d.get("right_rotation")),sign)).move(V.ONE.mul(-8));
    }
    static V rotate(V axis,double w,V point) {
        return point.add(axis.cross(point.mul(w).add(axis.cross(point))).mul(2));
    }
    static Mat quaternion(JsonObject o,String key) {
        if(!o.has(key)) return Mat.I;
        JsonArray a=arr(o,key);
        V axis=V.read(a);
        double w=a.get(3).getAsDouble();
        return new Mat(rotate(axis,w,Mat.I.x()),rotate(axis,w,Mat.I.y()),rotate(axis,w,Mat.I.z()),V.ZERO);
    }
    static Mat local(JsonObject t) {
        return Mat.I.move(V.read(t.get("translation")).mul(16)).then(quaternion(t,"left_rotation"))
            .then(scale(t.has("scale")?V.read(t.get("scale")):V.ONE)).then(quaternion(t,"right_rotation"));
    }
    static String path(String name) { return name.substring(name.indexOf(':')+1); }
    JsonObject definition() throws IOException {
        if(assets.items.containsKey(name)) return assets.items.get(name);
        String file="items/"+id(path(name))+".json";
        byte[] data=name.startsWith(assets.namespace+":")?assets.bytes(assets.base+file):vanilla(file);
        JsonObject result;
        if(data==null) {
            // Some prop-only resources predate the items directory.
            result=new JsonObject();
            result.addProperty("model",Props.asset(name,"item"));
        } else result=obj(json(data),"model");
        assets.items.put(name,result);
        return result;
    }
    void draw(List<Quad> out,Mat grip) throws IOException {
        if(!hasVanilla() && path(name).equals("shield") && !name.startsWith(assets.namespace+":")) {
            // A plain shield keeps scenes usable without the game jar.
            double x=sign*3-.5;
            Quad.box(out,grip,new V(x,-9,-6),new V(1,22,12),new Material(new Skin(0xff896346)),0,0,name);
            Quad.box(out,grip,new V(x-.1,-9,-1),new V(1.2,22,2),new Material(new Skin(0xff999591)),0,0,name);
            return;
        }
        visit(out,grip,definition(),Mat.I);
    }
    static boolean matches(JsonElement when,String value) {
        if(when.isJsonArray()) return when.getAsJsonArray().stream().anyMatch(e->matches(e,value));
        return when.getAsString().equals(value);
    }
    JsonObject select(JsonObject node,String property) {
        String value=switch(property) {
            case "display_context" -> context;
            case "charge_type" -> mode.equals("charged")?"arrow":mode.equals("rocket")?"rocket":"none";
            case "main_hand" -> "right";
            case "context_dimension" -> "minecraft:overworld";
            default -> "";
        };
        for(var entry:arr(node,"cases")) {
            JsonObject c=entry.getAsJsonObject();
            if(matches(c.get("when"),value)) return obj(c,"model");
        }
        return obj(node,"fallback");
    }
    JsonObject range(JsonObject node,String property) {
        double period=num(node,"period",1);
        double value=!PlayerPose.using(mode)?0:switch(property) {
            case "use_duration" -> ticks;
            case "crossbow/pull" -> ticks/25;
            case "use_cycle" -> (period-ticks%period)%period;
            default -> 0;
        };
        value*=num(node,"scale",1);
        JsonObject choice=obj(node,"fallback");
        for(var entry:arr(node,"entries")) {
            JsonObject c=entry.getAsJsonObject();
            if(value>=num(c,"threshold",0)) choice=obj(c,"model");
        }
        return choice;
    }
    void visit(List<Quad> out,Mat grip,JsonObject node,Mat transform) throws IOException {
        if(node.isEmpty()) return;
        if(node.has("transformation")) transform=transform.then(local(obj(node,"transformation")));
        String property=path(str(node,"property",""));
        switch(path(str(node,"type","model"))) {
            case "empty" -> {}
            case "condition" -> {
                boolean yes=switch(property) {
                    case "using_item" -> PlayerPose.using(mode);
                    case "fishing_rod/cast" -> mode.equals("cast");
                    default -> false;
                };
                visit(out,grip,obj(node,yes?"on_true":"on_false"),transform);
            }
            case "select" -> visit(out,grip,select(node,property),transform);
            case "range_dispatch" -> visit(out,grip,range(node,property),transform);
            case "composite" -> {
                for(var part:arr(node,"models")) visit(out,grip,part.getAsJsonObject(),transform);
            }
            case "special" -> {
                JsonObject base=assets.models.load(str(node,"base",""),0);
                SpecialItem.draw(assets,out,grip.then(display(base)).then(transform),obj(node,"model"),name);
            }
            case "model" -> {
                JsonObject model=assets.models.load(str(node,"model",""),0);
                Mat m=grip.then(display(model)).then(transform);
                if(!arr(model,"elements").isEmpty()) assets.models.elements(out,model,name,m,false,true);
                else layers(out,m,model,arr(node,"tints"));
            }
            default -> throw new IllegalArgumentException("Unsupported item model for "+name);
        }
    }
    void layers(List<Quad> out,Mat m,JsonObject model,JsonArray tints) throws IOException {
        JsonObject textures=obj(model,"textures");
        require(textures.has("layer0"),"Missing held geometry for "+name);
        for(int i=0;i<5 && textures.has("layer"+i);i++) {
            String texture=Blocks.texture(textures,"#layer"+i);
            int tint=-1;
            if(i<tints.size()) {
                JsonObject t=tints.get(i).getAsJsonObject();
                tint=(int)num(t,"default",num(t,"value",-1));
            }
            Props.sprite(out,assets.skin(texture,true),name,m.move(V.ONE.mul(8)),i,tint);
        }
    }
}
