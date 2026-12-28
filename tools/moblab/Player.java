package moblab;

import java.io.IOException;
import java.util.*;

import static moblab.Assets.*;

final class Player {
    static final Map<String,Material> skins=cache(16);
    static final Map<String,String> coats=Map.of("blue","547a96","red","a65049","green","4d8873",
        "gold","c99145","purple","83618f","teal","378483","gray","707785","orange","bf7449");
    static int color(JsonObject o,String key,String fallback) {
        String name=str(o,key,fallback);
        return Raster.color(coats.getOrDefault(name,name));
    }
    static Material paint(JsonObject actor) {
        JsonElement skin=actor.get("skin");
        String key=skin==null?"default":Json.encode(skin);
        Material found=skins.get(key);
        if(found!=null) return found;
        JsonObject set=skin!=null && skin.isJsonObject()?skin.getAsJsonObject():new JsonObject();
        int coat=color(set,"jacket",skin!=null && skin.isJsonPrimitive()?skin.getAsString():"teal");
        int face=color(set,"face","e5ae84"),hair=color(set,"hair","533934");
        int pants=color(set,"trousers","48516a"),boots=color(set,"boots","543e3b"),scarf=color(set,"scarf","edbc6b");
        int[] pixels=new int[64*32];
        for(int y=0;y<32;y++) for(int x=0;x<64;x++) {
            int c;
            if(y<16) {
                int h=y-8,u=x-8;
                boolean front=u>=0 && u<8;
                c=hair;
                if(y<8 && x>=16) c=face;
                if(front && h>=(u==0?4:u==1 || u==7?3:u==5?1:2)) c=face;
                if(!front && h>=4 && ((x>=4 && x<8) || (x>=16 && x<20))) c=face;
                if(front && h==4 && u>=1 && u<=6 && u!=3 && u!=4)
                    c=u==2 || u==5?0xff344850:0xfff7ebd5;
                if(front && h==6 && (u==3 || u==4)) c=0xffab695a;
                if(front && h==5 && (u==1 || u==6)) c=0xffd78c71;
            } else if(x<16) {
                c=y>=29?boots:y==28?0xff898075:pants;
                if(x%4==0 || y==20) c=Raster.lit(c,218);
            } else if(x<40) {
                c=y<=21?scarf:y>=30?boots:coat;
                if(x>=20 && x<28 && y>=22) {
                    if(x==23) c=Raster.lit(coat,182);
                    if((x==24 && y%3==0) || (y==30 && (x==23 || x==24))) c=scarf;
                    if((x==21 || x==26) && y==27) c=Raster.lit(coat,195);
                }
            } else c=y>=29?face:y==28?scarf:coat;
            pixels[y*64+x]=Raster.lit(c,240+((x*31+y*17+x*y*7)&15));
        }
        Material result=new Material(new Skin(64,32,pixels));
        skins.put(key,result);
        return result;
    }
    static Mat rotate(Mat parent,V pivot,double x,double y,double z) {
        return parent.move(pivot).then(Mat.pose(V.ZERO,new V(x,y,z),V.ZERO,V.ONE));
    }
    static Map<String,Mat> pose(Mat world,JsonObject o) {
        return new PlayerPose(o).bones(world);
    }
    static JsonObject settings(JsonObject o) {
        return o.has("skin") && o.get("skin").isJsonObject()?obj(o,"skin"):new JsonObject();
    }
    static boolean slim(JsonObject o) {
        JsonObject skin=settings(o);
        if(skin.has("slim")) return flag(skin,"slim");
        return flag(o,"slim") || str(skin,"texture","").contains("/slim/");
    }
    // UV dimensions stay at the undeformed size even on the larger outer layer.
    static void box(List<Quad> out,Mat m,V lo,V size,Material mat,int u,int v,double inflate,String label) {
        V d=V.ONE.mul(inflate);
        V[] points=Cube.vertices(m,lo.sub(d),lo.add(size).add(d));
        boolean reflected=m.x().cross(m.y()).dot(m.z())<0;
        for(int face=0;face<6;face++)
            out.add(new Quad(points,face,UV.box(u,v,size.x,size.y,size.z,face),mat,label,reflected));
    }
    static Material material(Assets assets,JsonObject o) throws IOException {
        JsonObject set=settings(o);
        if(!set.has("texture")) return paint(o);
        Skin skin=assets.skin(str(set,"texture",""));
        require(skin.w==64 && (skin.h==64 || skin.h==32),"Expected a 64x64 or 64x32 player skin");
        return new Material(skin,null,64,skin.h,1,skin.sheer());
    }
    static void draw(Assets assets,List<Quad> out,Map<String,Mat> p,JsonObject o) throws IOException {
        int first=out.size();
        Material mat=material(assets,o);
        boolean modern=mat.skin().h==64,hat=settings(o).has("texture");
        V head=new V(-4,0,-4),body=new V(-4,-12,-2);
        box(out,p.get("head"),head,V.ONE.mul(8),mat,0,0,0,"player head");
        box(out,p.get("body"),body,new V(8,12,4),mat,16,16,0,"player body");
        if(hat) box(out,p.get("head"),head,V.ONE.mul(8),mat,32,0,.5,"player hat");
        if(modern) box(out,p.get("body"),body,new V(8,12,4),mat,16,32,.25,"player jacket");
        int width=slim(o)?3:4;
        for(int sign:new int[]{1,-1}) {
            boolean left=sign==-1,custom=left && modern;
            String side=left?"_l":"_r";
            Mat arm=p.get("arm"+side),leg=p.get("leg"+side);
            V a=new V(left?-1:1-width,-10,-2),l=new V(-2,-12,-2);
            V sleeve=new V(width,12,4),pants=new V(4,12,4);
            if(left && !modern) {
                Mat mirror=HeldItem.scale(new V(-1,1,1));
                arm=arm.then(mirror);
                leg=leg.then(mirror);
                a=new V(1-width,-10,-2);
            }
            box(out,arm,a,sleeve,mat,custom?32:40,custom?48:16,0,"player arm"+side);
            box(out,leg,l,pants,mat,custom?16:0,custom?48:16,0,"player leg"+side);
            if(modern) {
                box(out,arm,a,sleeve,mat,left?48:40,left?48:32,.25,"player sleeve"+side);
                box(out,leg,l,pants,mat,0,left?48:32,.25,"player pants"+side);
            }
        }
        if(flag(o,"_hurt")) for(int i=first;i<out.size();i++) out.get(i).hurt=true;
        String use=PlayerPose.action(o);
        int active=PlayerPose.activeHand(o,use);
        for(int sign:new int[]{1,-1}) {
            String item=PlayerPose.item(o,sign);
            if(item.isBlank()) continue;
            String mode=sign==active?use:"none";
            boolean eye=mode.equals("spyglass") && num(o,"_swing",0)<1e-5;
            Mat grip=eye?HeldItem.eye(p.get("eyes"),sign):p.get(sign==1?"grip_r":"grip_l");
            new HeldItem(assets,item,sign,mode,num(o,"_useTicks",0),eye).draw(out,grip);
        }
    }
}
