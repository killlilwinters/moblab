package moblab;

import static java.lang.Math.*;

// Material timings in ticks: stab, raise, dismount, knockback, damage.
record Spear(int duration,int delay,int dismount,int knockback,int damage,double ticks,double swing) {
    static Spear of(String name,double ticks,double swing) {
        return switch(name.substring(name.indexOf(':')+1)) {
            case "wooden_spear" -> new Spear(13,15,100,200,300,ticks,swing);
            case "stone_spear" -> new Spear(15,14,90,180,275,ticks,swing);
            case "copper_spear" -> new Spear(17,13,80,165,250,ticks,swing);
            case "iron_spear" -> new Spear(19,12,50,135,225,ticks,swing);
            case "golden_spear" -> new Spear(19,14,70,170,275,ticks,swing);
            case "diamond_spear" -> new Spear(21,10,60,130,200,ticks,swing);
            case "netherite_spear" -> new Spear(23,8,50,110,175,ticks,swing);
            default -> null;
        };
    }
    static double ramp(double x,double start,double length) { return clamp((x-start)/length,0,1); }
    double raise() { return ramp(ticks,0,delay); }
    double back() { return ramp(ticks,delay+damage-5,5); }
    double sway() { return ramp(ticks,delay+dismount-20,20); }
    double wave(int rate) {
        double intensity=2*(sqrt(1-pow(sway()-1,2))+sqrt(1-back()*back())-1);
        return sin(toRadians(ticks*rate))*intensity*intensity;
    }
    double yaw() { return toRadians(wave(30)); }
    double roll() { return toRadians(.5*wave(19)); }
    double pitch() {
        double f=raise(),t=ramp(ticks,delay+knockback-20,40);
        double elastic=sin((20*t-11.125)*PI*4/9)*pow(2,-abs(20*t-10))/2;
        double lower=t==0 || t==1?t:1-pow(t<.5?1+elastic:-elastic,3);
        return toRadians(-40*ramp(f,0,.5)+30*ramp(f,.5,.3)-20*ramp(f,.8,.2)+20*lower+10*back()+.6*wave(19));
    }
    double stab() { return pow(ramp(swing,.05,.15),2); }
    double retract() {
        double t=ramp(swing,.4,.6);
        if(t==0 || t==1) return t;
        double e=pow(2,-abs(20*t-10))/2;
        return t<.5?e:1-e;
    }
    double thrust() {
        return toRadians(45*(1-cos(PI*ramp(swing,0,.05)))-120*stab()+30*retract());
    }
    Mat item(Mat grip,int sign) {
        double push=stab()-retract();
        if(swing>0) grip=grip.then(Mat.pose(new V(0,-2,2),new V(70*push,0,0),V.ZERO,V.ONE))
            .move(new V(0,16*.38*push,0));
        if(ticks<=0) return grip;
        double r=raise(),depth=r*r*(2.70158*r-1.70158)-back();
        return grip.move(new V(0,0,-16*.38*depth))
            .then(Mat.pose(new V(0,-.5,2),new V(70*(r-back())-40*push,0,0),V.ZERO,V.ONE))
            .then(Mat.pose(new V(0,0,2),new V(0,sign*90*(r-sway()+3*retract()+stab()),0),V.ZERO,V.ONE));
    }
}
