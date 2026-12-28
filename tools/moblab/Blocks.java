package moblab;

import java.io.*;
import java.util.*;
import static moblab.Assets.*;

final class Blocks {
    final Assets assets;
    final Map<String,JsonObject> models=new HashMap<>();
    final Map<String,Material> materials=new HashMap<>();
    Blocks(Assets assets) { this.assets=assets; }

    static String texture(JsonObject slots,String ref) {
        for(int i=0;i<12;i++) {
            String key=ref.startsWith("#")?ref.substring(1):ref;
            if(!slots.has(key)) return ref;
            JsonElement value=slots.get(key);
            if(value.isJsonObject()) return str(value.getAsJsonObject(),"sprite","");
            ref=value.getAsString();
            if(!ref.startsWith("#")) return ref;
        }
        throw new IllegalArgumentException("Recursive texture slot "+ref);
    }

    JsonObject load(String name,int depth) throws IOException {
        require(depth<12,"Recursive model "+name);
        if(name.equals("builtin/generated") || name.equals("minecraft:builtin/generated")) return new JsonObject();
        if(models.containsKey(name)) return models.get(name);
        String path="models/"+id(name.substring(name.indexOf(':')+1))+".json";
        byte[] data=name.startsWith(assets.namespace+":")?assets.bytes(assets.base+path):vanilla(path);
        require(data!=null,"No block model "+name);
        JsonObject model=json(data);
        JsonObject display=obj(model,"display");
        if(display.has("thirdperson_righthand") && !display.has("thirdperson_lefthand"))
            display.add("thirdperson_lefthand",display.get("thirdperson_righthand"));
        if(model.has("parent")) {
            JsonObject parent=load(str(model,"parent",""),depth+1);
            obj(parent,"display").entrySet().forEach(e->{
                if(!display.has(e.getKey())) display.add(e.getKey(),e.getValue());
            });
            if(!model.has("elements")) model.add("elements",arr(parent,"elements"));
            JsonObject textures=obj(parent,"textures").deepCopy();
            obj(model,"textures").entrySet().forEach(e->textures.add(e.getKey(),e.getValue()));
            model.add("textures",textures);
        }
        model.add("display",display);
        models.put(name,model);
        return model;
    }
    Material material(String texture,boolean tinted) throws IOException {
        String key=texture+tinted;
        if(materials.containsKey(key)) return materials.get(key);
        Skin skin=assets.skin(texture);
        boolean water=texture.endsWith("/water_still");
        if(tinted || water) {
            Skin copy=new Skin(skin.w,skin.h,skin.pixels.clone());
            for(int i=0;i<copy.pixels.length;i++) {
                int p=copy.pixels[i],v=p&255;
                copy.pixels[i]=water?(0x98000000|(v*60/255)<<16|(v*126/255)<<8|v):
                    ((p&0xff000000)|(v*112/255)<<16|(v*164/255)<<8|v*83/255);
            }
            skin=copy;
        }
        var result=new Material(skin,null,16,16.*skin.h/skin.w,1,water || texture.endsWith("/ice") || texture.contains("glass"));
        materials.put(key,result);
        return result;
    }
    void add(List<Quad> out,String block,V at) throws IOException {
        boolean water=block.equals("water") || block.equals("minecraft:water");
        JsonObject palette=obj(assets.config,"materials");
        if(palette.has(block) || block.startsWith("#")) {
            int color=Raster.color(str(palette,block,block));
            if(water) color=0x99000000|(color&0xffffff);
            Material paint=new Material(new Skin(color),null,1,1,1,water);
            V[] points=Cube.vertices(Mat.I.move(at.mul(16)),V.ZERO,new V(16,water?14:block.equals("snow")?2:16,16));
            for(int i=0;i<6;i++) out.add(new Quad(points,i,new UV(0,0,1,1,0),paint,block));
            require(out.size()<=10000,"Too many block faces");
            return;
        }
        if(block.equals("snow")) block="snow_height2";
        JsonObject model=load(Props.asset(water?"snow_block":block,"block"),0);
        elements(out,model,block,Mat.I.move(at.mul(16)),water,false);
    }
    void elements(List<Quad> out,JsonObject model,String block,Mat base,boolean water,boolean held) throws IOException {
        JsonObject textures=obj(model,"textures");
        require(!arr(model,"elements").isEmpty(),"No elements in "+block);
        for(JsonElement e:arr(model,"elements")) {
            JsonObject part=e.getAsJsonObject(),rotation=obj(part,"rotation");
            V lo=V.read(part.get("from")),hi=V.read(part.get("to"));
            if(water) hi=new V(16,14,16);
            Mat world=base;
            if(!rotation.isEmpty()) {
                double angle=num(rotation,"angle",0);
                V rot=switch(str(rotation,"axis","")) {
                    case "x" -> new V(-angle,0,0);
                    case "y" -> new V(0,angle,0);
                    case "z" -> new V(0,0,-angle);
                    default -> new V(-num(rotation,"x",0),num(rotation,"y",0),-num(rotation,"z",0));
                };
                V scale=V.ONE;
                if(held && flag(rotation,"rescale")) {
                    double f=1/Math.cos(Math.toRadians(angle));
                    scale=new V(rot.x==0?f:1,rot.y==0?f:1,rot.z==0?f:1);
                }
                world=world.then(Mat.pose(V.read(rotation.get("origin")),rot,V.ZERO,scale));
            }
            V[] points=Cube.vertices(world,lo,hi);
            JsonObject faces=obj(part,"faces");
            for(int side=0;side<6;side++) {
                String direction=Cube.DIR[side==2 || side==3?side^1:side];
                if(!faces.has(direction)) continue;
                JsonObject face=obj(faces,direction);
                String tex=water?"block/water_still":str(face,"texture","");
                tex=texture(textures,tex);
                Material mat=material(tex,face.has("tintindex"));
                V size=hi.sub(lo);
                UV uv=switch(side) {
                    case 0 -> new UV(lo.x,16-hi.y,size.x,size.y,0);
                    case 1 -> new UV(16-hi.x,16-hi.y,size.x,size.y,0);
                    case 2 -> new UV(16-hi.z,16-hi.y,size.z,size.y,0);
                    case 3 -> new UV(lo.z,16-hi.y,size.z,size.y,0);
                    default -> new UV(lo.x,lo.z,size.x,size.z,0);
                };
                JsonArray explicit=arr(face,"uv");
                if(!explicit.isEmpty()) {
                    double x=explicit.get(0).getAsDouble(),y=explicit.get(1).getAsDouble();
                    uv=new UV(x,y,explicit.get(2).getAsDouble()-x,explicit.get(3).getAsDouble()-y,0);
                }
                int turns=(int)num(face,"rotation",0)/90;
                // Block models use +X for east. Rig UVs face the other way.
                if(held && side<4) uv=uv.flip();
                out.add(new Quad(points,side,new UV(uv.u(),uv.v(),uv.w(),uv.h(),turns),mat,block,held));
                require(out.size()<=10000,"Too many block faces");
            }
        }
    }
}
