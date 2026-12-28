package moblab;

import java.io.IOException;
import java.util.*;
import static java.lang.Math.*;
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
        Map<String,Mat> bones=new HashMap<>();
        Mat base=world.then(Mat.scale(.9*num(o,"scale",1)));
        if(flag(o,"lie")) base=rotate(base,new V(0,4,0),-90,0,0);
        double speed=o.has("gait") && !flag(o,"gait")?0:clamp(num(o,"walk",0),0,1);
        double step=cos(num(o,"stride",0)*.6662)*speed;
        double yaw=num(o,"lookYaw",0),pitch=num(o,"lookPitch",0);
        double attack=clamp(num(o,"_swing",0),0,1);
        double twist=sin(sqrt(attack)*PI*2)*.2;
        boolean crouch=flag(o,"crouch");
        Mat body=rotate(base,new V(0,crouch?10:12,crouch?3:0),crouch?28:0,toDegrees(twist),0);
        Mat head=rotate(base,bodyPoint(crouch),pitch,yaw,0);
        bones.put("root",base);
        bones.put("body",body);
        bones.put("head",head);
        for(int sign:new int[]{-1,1}) {
            boolean right=sign<0;
            String side=right?"_r":"_l";
            Mat leg=rotate(base,new V(sign*2,crouch?10:12,crouch?3:0),-sign*toDegrees(1.4*step)-(crouch?28:0),0,0);
            bones.put("leg"+side,leg);
            double x=sign*toDegrees(step),y=0,z=sign*3;
            if(o.has(right?"item":"offhand")) x=x*.5-18;
            String use=str(o,"use","none");
            if(use.equals("bow")) {
                x=pitch-90; y=yaw+(right?-7:29);
            } else if(!right && use.equals("block") && o.has("offhand")) {
                x=-68; y=23;
            } else if(right) {
                switch(use) {
                    case "block" -> { x=x*.3-58; y=-30; }
                    case "eat" -> { x=-82+5*sin(num(o,"_life",0)*20); y=-27; }
                    case "spyglass" -> { x=clamp(pitch-109,-151,-54); y=yaw-14; }
                }
                x-=toDegrees(sin((1-pow(1-attack,4))*PI)*1.2+sin(attack*PI)*(.7-toRadians(pitch))*.75);
                y+=toDegrees(2*twist);
                z-=toDegrees(sin(attack*PI)*.4);
            }
            Mat arm=rotate(body,new V(6*sign,10,0),x-(crouch?23:0),y,z);
            bones.put("arm"+side,arm);
            bones.put("hand"+side,arm.move(new V(0,-9,-1)));
        }
        return bones;
    }
    static V bodyPoint(boolean crouch) {
        return crouch?new V(0,10+12*cos(toRadians(28)),3-12*sin(toRadians(28))):new V(0,24,0);
    }
    static void draw(Assets assets,List<Quad> out,Map<String,Mat> p,JsonObject o) throws IOException {
        Material mat=paint(o);
        Quad.box(out,p.get("head"),new V(-4,0,-4),new V(8,8,8),mat,0,0,"player head");
        Quad.box(out,p.get("body"),new V(-4,0,-2),new V(8,12,4),mat,16,16,"player jacket");
        for(String side:List.of("_r","_l")) {
            V size=new V(4,12,4);
            Quad.box(out,p.get("arm"+side),new V(-2,-10,-2),size,mat,40,16,"player arm"+side);
            Quad.box(out,p.get("leg"+side),new V(-2,-12,-2),size,mat,0,16,"player leg"+side);
            String item=str(o,side.equals("_r")?"item":"offhand","");
            if(item.isBlank() || item.equals("none")) continue;
            Mat hand=p.get("hand"+side);
            if(item.equals("shield") || item.equals("minecraft:shield")) {
                if(str(o,"use","").equals("block")) hand=rotate(hand,V.ZERO,68,0,0);
                Quad.box(out,hand,new V(-5,-5,-2),new V(10,14,1),new Material(new Skin(0xff896346)),0,0,"shield");
                Quad.box(out,hand,new V(-1,-5,-2.2),new V(2,14,.2),new Material(new Skin(0xff999591)),0,0,"shield band");
            } else {
                boolean tool=item.matches(".*(sword|axe|shovel|hoe|stick|trident)");
                String use=str(o,"use","");
                Mat grip=rotate(hand,new V(0,0,tool?-3:-1),use.equals("bow")?90:0,side.equals("_r")?60:-60,tool?-45:0);
                Props.item(assets,out,item,grip.then(Mat.scale(tool?.78:.53)));
            }
        }
    }
}
