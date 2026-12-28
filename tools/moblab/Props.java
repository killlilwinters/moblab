package moblab;

import java.io.*;
import java.util.List;
import static moblab.Assets.*;

final class Props {
    static void player(Assets assets,List<Quad> out,Mat world,double seconds) throws IOException {
        JsonObject o=new JsonObject();
        o.addProperty("_life",seconds);
        Player.draw(assets,out,Player.pose(world,o),o);
    }
    static void held(Assets assets,List<Quad> out,Rig rig,java.util.Map<String,Mat> poses,String item,String hand) throws IOException {
        require(poses.containsKey(hand),"No visible bone "+hand);
        Mat world=poses.get(hand).move(rig.bones.get(hand).pivot());
        if(hand.equals("mouth")) {
            world=world.then(Mat.pose(V.ZERO,new V(-42,0,0),new V(0,-1.92,-2.08),V.ONE.mul(.43)));
        } else {
            world=world.then(Mat.pose(V.ZERO,new V(90,0,0),V.ZERO,V.ONE)).move(new V(0,2,-1));
            boolean tool=item.matches(".*(sword|axe|shovel|hoe|stick|trident)");
            double sign=hand.endsWith("_l")?-1:1;
            world=world.move(tool?new V(0,4,.5):new V(0,3,1));
            if(tool) world=world.then(Mat.pose(V.ZERO,new V(0,90*sign,0),V.ZERO,V.ONE))
                    .then(Mat.pose(V.ZERO,new V(0,0,-55*sign),V.ZERO,V.ONE));
            world=world.then(Mat.scale(tool?.85:.55));
        }
        item(assets,out,item,world);
    }
    static String asset(String name,String kind) {
        return (name.contains(":")?id(name.substring(0,name.indexOf(':')))+":":"minecraft:")+kind+"/"+id(name.substring(name.indexOf(':')+1));
    }
    static void item(Assets assets,List<Quad> out,String item,Mat m) throws IOException {
        sprite(out,assets.skin(asset(item,"item")),item,m,-1,-1);
    }
    static void sprite(List<Quad> out,Skin skin,String item,Mat m,int layer,int tint) {
        int first=out.size();
        Material mat=new Material(skin);
        double offset=Math.max(0,layer)*.001,depth=layer<0?.5:.49+offset;
        V[] p=Cube.vertices(m,new V(-8,-8,-depth),new V(8,8,depth));
        out.add(new Quad(p,0,new UV(0,0,skin.w,skin.w,0),mat,item,layer>=0));
        out.add(new Quad(p,1,new UV(skin.w,0,-skin.w,skin.w,0),mat,item,layer>=0));
        // Extrude only the silhouette and the rims of holes.
        double d=16./skin.w;
        int threshold=layer<0?26:1;
        int end=layer<0?skin.pixels.length:Math.min(skin.w*skin.w,skin.pixels.length);
        for(int y=0;y<Math.min(skin.w,skin.h);y++) for(int x=0;x<skin.w;x++) {
            int k=y*skin.w+x;
            if((skin.pixels[k]>>>24)<threshold) continue;
            for(int face=2;face<6;face++) {
                int neighbor=switch(face) {
                    case 2 -> x==0?-1:k-1;
                    case 3 -> x==skin.w-1?-1:k+1;
                    case 4 -> k-skin.w;
                    default -> k+skin.w;
                };
                if(neighbor>=0 && neighbor<end && (skin.pixels[neighbor]>>>24)>=threshold) continue;
                V lo=new V(x*d-8-offset,8-(y+1)*d-offset,-.5-offset);
                V size=new V(d+2*offset,d+2*offset,1+2*offset);
                out.add(new Quad(Cube.vertices(m,lo,lo.add(size)),face,new UV(x+.01,y+.01,.98,.98,0),mat,item,layer>=0));
                require(out.size()<=20000,"Too many item faces");
            }
        }
        if(tint!=-1) for(int i=first;i<out.size();i++) out.get(i).tint=tint;
    }
}
