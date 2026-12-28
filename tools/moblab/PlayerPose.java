package moblab;

import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;
import static moblab.Player.rotate;

// ModelPart coordinates are Y down. Keep angles in radians until Mat.pose,
// which already changes the X and Z rotation signs for Moblab's Y-up space.
final class PlayerPose {
    static final double SCALE=15./16, TOP=16*1.501;
    final JsonObject o;
    final double age,step,stride,swim,swing,headYaw,headPitch;
    final boolean crouch,sitting,flying;
    final int active,attacking;
    final String use;
    final Arm right,left;
    double twist;

    static String item(JsonObject o,int side) {
        String name=str(o,side==1?"item":"offhand","");
        return name.equals("none") || name.equals("air") || name.equals("minecraft:air")?"":name;
    }
    static String action(JsonObject o) {
        return switch(str(o,"use","none")) {
            case "crossbow","crossbow_charge" -> "charge";
            case "crossbow_hold","crossbow_charged","hold" -> "charged";
            case "throw","throw_trident" -> "trident";
            case "toot_horn" -> "horn";
            default -> str(o,"use","none");
        };
    }
    static int activeHand(JsonObject o,String use) {
        if(use.equals("none") || use.isBlank()) return 0;
        if(o.has("useHand")) return str(o,"useHand","").equals("left")?-1:1;
        String main=item(o,1),off=item(o,-1);
        String target=switch(use) {
            case "block" -> "shield";
            case "charge","charged","rocket" -> "crossbow";
            case "horn" -> "goat_horn";
            case "cast" -> "fishing_rod";
            default -> use;
        };
        if((main.isEmpty() && !off.isEmpty()) || (!main.equals(target) && !main.endsWith(":"+target) &&
            (off.equals(target) || off.endsWith(":"+target) || off.endsWith("_"+target)))) return -1;
        return 1;
    }
    static boolean using(String action) {
        return !Set.of("none","","charged","rocket","cast").contains(action);
    }
    PlayerPose(JsonObject state) {
        o=state;
        age=num(o,"_life",0)*20;
        crouch=flag(o,"crouch");
        sitting=flag(o,"sit") || flag(o,"ride");
        flying=flag(o,"fallFlying");
        swim=num(o,"_swim",flag(o,"swim")?1:0);
        swing=num(o,"_swing",0);
        attacking=str(o,"swingHand","right").equals("left")?-1:1;
        use=action(o);
        active=activeHand(o,use);
        headYaw=toRadians(num(o,"lookYaw",0));
        headPitch=flying?-PI/4:toRadians(num(o,"lookPitch",0));
        boolean walking=!sitting && !o.has("_fall") && (!o.has("gait") || flag(o,"gait"));
        double speed=walking?clamp(num(o,"walk",0),0,1):0;
        stride=walking?num(o,"stride",0):0;
        step=cos(stride*.6662)*speed/(flying?max(1,pow(num(o,"_velocity2",0)/.2,3)):1);
        right=new Arm(1);
        left=new Arm(-1);
        Arm primary=active<0?left:right,secondary=active<0?right:left;
        if(!primary.pose(secondary)) secondary.pose(primary);
        if(swing>0) attack(attacking==1?right:left);
    }
    void attack(Arm arm) {
        twist=attacking*.2*sin(2*PI*sqrt(swing));
        if(arm.spear!=null) {
            arm.x+=arm.spear.thrust();
            return;
        }
        left.x+=twist;
        left.y+=twist;
        right.y+=twist;
        double wave=sin(PI*swing);
        arm.x-=1.2*sin(PI*(1-pow(1-swing,4)))+.75*wave*(.7-headPitch);
        arm.y+=2*twist;
        arm.z-=.4*wave;
    }
    static double angle(double a,double b,double f) {
        return a+toRadians(Motion.wrap(toDegrees(b-a)))*f;
    }
    final class Arm {
        final int sign; // +1 right, -1 left
        final String name,mode;
        final Spear spear;
        double x,y,z;
        Arm(int sign) {
            this.sign=sign;
            name=item(o,sign);
            mode=sign==active?use:"none";
            x=-sign*step-(sitting?PI/5:0);
            spear=Spear.of(name,mode.equals("spear")?num(o,"_useTicks",0):0,sign==attacking?swing:0);
        }
        // A two-handed action owns the other arm. Throwing also suppresses its item pose.
        boolean pose(Arm other) {
            // Some scenes explicitly request an empty-handed defensive gesture.
            if(name.isBlank() && !mode.equals("block")) return false;
            switch(mode) {
                case "block" -> {
                    x=x*.5-.3*PI+clamp(headPitch,-4*PI/9,toRadians(25));
                    y=clamp(headYaw,-PI/6,PI/6)-sign*PI/6;
                }
                case "bow" -> {
                    x=other.x=headPitch-PI/2;
                    y=headYaw-sign*.1;
                    other.y=headYaw+sign*.5;
                    return true;
                }
                case "trident" -> { x=x*.5-PI; return true; }
                case "charge" -> {
                    double f=clamp(num(o,"_useTicks",0)/25,0,1);
                    x=.6-PI/2;
                    y=-sign*.8;
                    other.x=x-.6*f;
                    other.y=sign*(.4+.45*f);
                    return true;
                }
                case "charged","rocket" -> {
                    if(o.has("_swing")) { x=x*.5-PI/10; break; }
                    x=headPitch-PI/2+.1;
                    y=headYaw-sign*.3;
                    other.x=headPitch-1.5;
                    other.y=headYaw+sign*.6;
                    return true;
                }
                case "spyglass" -> {
                    x=clamp(headPitch-toRadians(110)-(crouch?PI/12:0),-2.4,3.3);
                    y=headYaw-sign*PI/12;
                }
                case "horn" -> {
                    x=clamp(headPitch,-1.2,1.2)-toRadians(85);
                    y=headYaw-sign*PI/6;
                }
                case "brush" -> x=x*.5-PI/5;
                default -> {
                    // Eating and drinking retain ITEM in third person.
                    if(spear==null) x=x*.5-PI/10;
                    else {
                        x=clamp(headPitch-PI/2+.8-(flying || swim>0?toRadians(55):0),-2*PI/3,PI/6)+spear.pitch();
                        y=clamp(headYaw-sign*.1,-PI/3,PI/3)-sign*spear.yaw();
                        z=-sign*spear.roll();
                    }
                }
            }
            return false;
        }
        void stroke() {
            double t=stride%26;
            double pull=t<14?t*(65-t)/(14*51):clamp((22-t)/8,0,1);
            double a=PI/2*min(clamp((t-14)/8,0,1),(26-t)/4);
            double c=PI-sign*(PI/2+.3)*pull;
            if(sign==1) {
                x+=(a-x)*swim; y+=(PI-y)*swim; z+=(c-z)*swim;
            } else {
                x=angle(x,a,swim); y=angle(y,PI,swim); z=angle(z,c,swim);
            }
        }
        void finish(Map<String,Mat> bones,Mat root) {
            if(crouch) x+=.4;
            if(!mode.equals("spyglass")) {
                x+=sign*.05*sin(age*.067);
                z+=sign*.05*(1+cos(age*.09));
            }
            if(swim>0 && !using(use) && spear==null && !(sign==attacking && o.has("_swing"))) stroke();
            String suffix=sign==1?"_r":"_l";
            V degrees=new V(toDegrees(x),toDegrees(y),toDegrees(z));
            V rot=override(o,sign==1?"right":"left",degrees);
            V shoulder=new V(-sign*5*cos(twist),TOP-2-(crouch?3.2:0),sign*5*sin(twist));
            Mat arm=root.then(Mat.pose(V.ZERO,rot,shoulder,V.ONE));
            bones.put("arm"+suffix,arm);
            // PlayerModel moves the slim pivot before rotation, not the hand afterward.
            if(Player.slim(o)) arm=root.then(Mat.pose(V.ZERO,rot,shoulder.add(new V(.5*sign,0,0)),V.ONE));
            Mat hand=arm.move(new V(-sign,-10,-2));
            bones.put("hand"+suffix,hand);
            Mat grip=hand.then(HeldItem.HAND_AXES);
            if(spear!=null) grip=spear.item(grip,sign);
            bones.put("grip"+suffix,grip);
            double leg=sitting?-.45*PI:sign*1.4*step;
            leg+=(sign*.3*cos(stride/3)-leg)*swim;
            bones.put("leg"+suffix,rotate(root,new V(-sign*1.9,TOP-12,crouch?4:0),toDegrees(leg),
                sign*(sitting?18:toDegrees(.005)),sign*(sitting?4.5:toDegrees(.005))));
        }
    }
    Map<String,Mat> bones(Mat world) {
        Map<String,Mat> result=new HashMap<>();
        Mat root=world.then(Mat.scale(num(o,"scale",1)));
        if(crouch) root=root.move(new V(0,-2,0));
        if(o.has("_fall")) root=rotate(root,V.ZERO,0,0,90*num(o,"_fall",0));
        else if(flag(o,"lie")) root=rotate(root,V.ZERO,-90,0,0);
        if(flying) {
            double factor=min(1,pow(num(o,"_flyTicks",10)/10,2));
            root=rotate(root,V.ZERO,(90+num(o,"lookPitch",0))*factor,0,0);
            root=rotate(root,V.ZERO,0,num(o,"_flightTurn",0),0);
        } else if(swim>0) {
            root=rotate(root,V.ZERO,(90+num(o,"lookPitch",0))*swim,0,0);
            if(flag(o,"swim")) root=root.move(new V(0,-16,4.8));
        }
        root=root.then(Mat.scale(SCALE));
        result.put("root",root);
        result.put("body",rotate(root,new V(0,TOP-(crouch?3.2:0),0),crouch?toDegrees(.5):0,toDegrees(twist),0));
        V neck=new V(0,TOP-(crouch?4.2:0),0);
        double pitch=toDegrees(angle(headPitch,-PI/4,swim));
        result.put("head",rotate(root,neck,pitch,toDegrees(headYaw),0));
        result.put("eyes",rotate(root,neck,clamp(pitch,-30,90),toDegrees(headYaw),0));
        right.finish(result,root);
        left.finish(result,root);
        return result;
    }
    static V angles(JsonElement value,V fallback) {
        if(value==null || value.isJsonNull()) return fallback;
        return value.isJsonPrimitive()?new V(value.getAsDouble(),0,0):V.read(value);
    }
    static V override(JsonObject o,String side,V automatic) {
        V a=angles(obj(o,"arms").get(side),automatic);
        JsonObject next=obj(o,"_armsTo");
        if(!next.has(side)) return a;
        return a.mix(angles(next.get(side),automatic),num(o,"_armsMix",0));
    }
}
