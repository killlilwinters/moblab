package moblab;

import java.io.*;
import java.util.List;
import static moblab.Assets.*;

final class Props {
    static void player(Assets assets,List<Quad> out,Mat world) throws IOException {
        Material mat=new Material(assets.skin("entity/player/wide/steve"));
        Mat m=world.then(Mat.scale(.9));
        Quad.box(out,m,new V(-4,24,-4),new V(8,8,8),mat,0,0,"player head");
        Quad.box(out,m,new V(-4,12,-2),new V(8,12,4),mat,16,16,"player torso");
        V limb=new V(4,12,4);
        Quad.box(out,m,new V(-8,12,-2),limb,mat,40,16,"player arm");
        Quad.box(out,m,new V(4,12,-2),limb,mat,32,48,"player arm");
        Quad.box(out,m,new V(-4,0,-2),limb,mat,0,16,"player leg");
        Quad.box(out,m,new V(0,0,-2),limb,mat,16,48,"player leg");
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
        Skin skin=assets.skin(asset(item,"item"));
        Material mat=new Material(skin);
        V[] p=Cube.vertices(m,new V(-8,-8,-.5),new V(8,8,.5));
        out.add(new Quad(p,0,new UV(0,0,skin.w,skin.w,0),mat,item));
        out.add(new Quad(p,1,new UV(skin.w,0,-skin.w,skin.w,0),mat,item));
        // Extrude only the silhouette and the rims of holes.
        double d=16./skin.w;
        for(int y=0;y<Math.min(skin.w,skin.h);y++) for(int x=0;x<skin.w;x++) {
            int k=y*skin.w+x;
            if((skin.pixels[k]>>>24)<26) continue;
            for(int face=2;face<6;face++) {
                int neighbor=switch(face) {
                    case 2 -> x==0?-1:k-1;
                    case 3 -> x==skin.w-1?-1:k+1;
                    case 4 -> k-skin.w;
                    default -> k+skin.w;
                };
                if(neighbor>=0 && neighbor<skin.pixels.length && (skin.pixels[neighbor]>>>24)>=26) continue;
                V lo=new V(x*d-8,8-(y+1)*d,-.5);
                out.add(new Quad(Cube.vertices(m,lo,lo.add(new V(d,d,1))),face,new UV(x,y,1,1,0),mat,item));
            }
        }
    }
}
