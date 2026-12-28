package moblab;

import java.io.IOException;
import java.util.*;
import static moblab.Assets.*;
import static moblab.HeldItem.*;

// Entity-style items have a display model and a separate Y-down textured mesh.
final class SpecialItem {
    static final List<String> COLORS=List.of("white","orange","magenta","light_blue","yellow","lime","pink","gray",
        "light_gray","cyan","purple","blue","brown","green","red","black");
    static final int[] TINTS={-393218,-425955,-3715395,-12930086,-75715,-8337633,-816214,-12103854,
        -6447721,-15295332,-7785800,-12827478,-8170446,-10585066,-5231066,-14869215};

    static void draw(Assets assets,List<Quad> out,Mat transform,JsonObject data,String item) throws IOException {
        String type=path(str(data,"type",""));
        String texture=path(str(data,"texture",""));
        String kind=str(data,"kind","player");
        String skin=switch(type) {
            case "shield" -> "shield/shield_base_nopattern";
            case "trident" -> "trident/trident";
            case "banner" -> "banner/banner_base";
            case "shulker_box" -> "shulker/"+texture;
            case "chest" -> "chest/"+texture;
            case "conduit" -> "conduit/base";
            case "decorated_pot" -> "decorated_pot/decorated_pot_base";
            case "copper_golem_statue" -> texture.substring("textures/entity/".length(),texture.length()-4);
            case "player_head","head" -> switch(kind) {
                case "player" -> "player/wide/steve";
                case "wither_skeleton" -> "skeleton/wither_skeleton";
                case "dragon" -> "enderdragon/dragon";
                default -> kind+"/"+kind;
            };
            default -> throw new IllegalArgumentException("Unknown special item "+item);
        };
        Material mat=new Material(assets.skin("entity/"+skin));
        Mat m=transform.then(scale(new V(1,-1,1)));
        switch(type) {
            case "shield" -> {
                Quad.box(out,m,new V(-6,-11,-2),new V(12,22,1),mat,0,0,item);
                Quad.box(out,m,new V(-1,-3,-1),new V(2,6,6),mat,26,0,item);
            }
            case "trident" -> {
                Quad.box(out,m,new V(-.5,-27,-.5),new V(1,25,1),mat,0,6,item);
                Quad.box(out,m,new V(-1.5,-2,-.5),new V(3,2,1),mat,4,0,item);
                for(int i=-1;i<=1;i++) {
                    boolean center=i==0;
                    Quad.box(out,m,new V(2*i-.5,center?0:-1,-.5),new V(1,4,1),mat,center?0:4,center?0:3,item);
                }
            }
            case "banner" -> {
                Quad.box(out,m,new V(-1,0,-1),new V(2,42,2),mat,44,0,item);
                Quad.box(out,m,new V(-10,42,-1),new V(20,2,2),mat,0,42,item);
                Mat flag=Player.rotate(m,new V(0,44,0),-.45,0,0);
                int first=out.size();
                Material cloth=new Material(assets.skin("entity/banner/base"));
                Quad.box(out,flag,new V(-10,-40,-2),new V(20,40,1),cloth,0,0,item);
                int color=COLORS.indexOf(str(data,"color","white"));
                for(int i=first;i<out.size();i++) out.get(i).tint=TINTS[color];
            }
            case "chest" -> {
                Quad.box(out,m,new V(1,-10,1),new V(14,10,14),mat,0,19,item);
                Quad.box(out,m,new V(1,-14,1),new V(14,5,14),mat,0,0,item);
                Quad.box(out,m,new V(7,-11,15),new V(2,4,1),mat,0,0,item);
            }
            case "shulker_box" -> {
                Quad.box(out,m,new V(-8,-20,-8),new V(16,12,16),mat,0,0,item);
                Quad.box(out,m,new V(-8,-24,-8),new V(16,8,16),mat,0,28,item);
            }
            case "conduit" -> Quad.box(out,m,V.ONE.mul(-3),V.ONE.mul(6),mat,0,0,item);
            case "decorated_pot" -> {
                V[] p=Cube.vertices(transform,new V(1,0,1),new V(15,16,15));
                Material side=new Material(assets.skin("entity/decorated_pot/decorated_pot_side"));
                for(int i=0;i<6;i++) out.add(new Quad(p,i,i<4?new UV(1,0,14,16,0):new UV(0,13,14,14,0),i<4?side:mat,item));
                Player.box(out,transform,new V(4,17,4),new V(8,3,8),mat,0,0,-.1,item);
                Player.box(out,transform,new V(5,16,5),new V(6,1,6),mat,0,5,.2,item);
            }
            case "copper_golem_statue" -> {
                Mat statue=transform.then(scale(new V(-1,1,1)));
                Quad.box(out,statue,new V(-4,5,-3),new V(8,6,6),mat,0,15,item);
                Player.box(out,statue,new V(-4,11,-5),new V(8,5,10),mat,0,0,.015,item);
                Quad.box(out,statue,new V(-1,10,-6),new V(2,3,2),mat,56,0,item);
                Quad.box(out,statue,new V(-1,16,-1),new V(2,4,2),mat,37,8,item);
                Quad.box(out,statue,new V(-2,20,-2),V.ONE.mul(4),mat,37,0,item);
                for(int i=0;i<2;i++) {
                    Quad.box(out,statue,new V(i*11-7,2,-2),new V(3,10,4),mat,36+i*14,16,item);
                    Quad.box(out,statue,new V(i*4-4,0,-2),new V(4,5,4),mat,16*i,27,item);
                }
            }
            case "head","player_head" -> skull(out,m,kind,mat,item);
        }
    }
    static void skull(List<Quad> out,Mat m,String kind,Material mat,String item) {
        switch(kind) {
            case "dragon" -> {
                Mat head=m.move(new V(0,7.986666,0)).then(Mat.scale(.75));
                Quad.box(out,head,new V(-8,-8,-10),V.ONE.mul(16),mat,112,30,item);
                Quad.box(out,head,new V(-6,-4,-24),new V(12,5,16),mat,176,44,item);
                for(int x:new int[]{-5,3}) {
                    Quad.box(out,head,new V(x,8,-4),new V(2,4,6),mat,0,0,item);
                    Quad.box(out,head,new V(x,1,-22),new V(2,2,4),mat,112,0,item);
                }
                Mat jaw=Player.rotate(head,new V(0,-4,-8),Math.toDegrees(.2),0,0);
                Quad.box(out,jaw,new V(-6,-4,-16),new V(12,4,16),mat,176,65,item);
            }
            case "piglin" -> {
                Quad.box(out,m,new V(-5,0,-4),new V(10,8,8),mat,0,0,item);
                Quad.box(out,m,new V(-2,0,-5),new V(4,4,1),mat,31,1,item);
                for(int s:new int[]{-1,1}) {
                    Quad.box(out,m,new V(s>0?2:-3,0,-5),new V(1,2,1),mat,2,s>0?4:0,item);
                    Mat ear=Player.rotate(m,new V(4.5*s,6,0),0,0,-s*Math.toDegrees(.7));
                    Quad.box(out,ear,new V(s>0?0:-1,-5,-2),new V(1,5,4),mat,s>0?51:39,6,item);
                }
            }
            default -> {
                Quad.box(out,m,new V(-4,0,-4),V.ONE.mul(8),mat,0,0,item);
                if(kind.equals("player")) Player.box(out,m,new V(-4,0,-4),V.ONE.mul(8),mat,32,0,.25,item);
            }
        }
    }
}
