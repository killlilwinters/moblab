package moblab;

import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

// The clock belongs to the actor, independent of the camera, output fps and sampling order.
final class Motion {
    record Node(double time,V at,double yaw,double distance,double origin,double snap,JsonObject key) {}
    final Rig rig;
    final List<Node> nodes=new ArrayList<>();
    double[] pos=new double[128],speed=new double[128],yaw=new double[128];
    int last;

    Motion(JsonObject actor,Rig rig) {
        this.rig=rig;
        Node prev=new Node(num(actor,"start",0),V.read(actor.get("at")),num(actor,"yaw",0),0,0,-1,actor);
        nodes.add(prev);
        for(JsonElement entry:arr(actor,"keys")) {
            JsonObject key=entry.getAsJsonObject();
            V at=V.read(key.get("at"));
            double t=num(key,"t",0);
            double d=prev.distance+horizontal(at,prev.at);
            double heading=num(key,"heading",num(key,"yaw",prev.yaw));
            prev=new Node(t,at,heading,d,key.has("while_moving")?d:prev.origin,
                flag(key,"snap")?t:prev.snap,key);
            nodes.add(prev);
        }
        yaw[0]=nodes.getFirst().yaw;
        if(nodes.get(index(0)).snap==0) yaw[0]=nodes.get(index(0)).yaw;
    }
    static double horizontal(V a,V b) { return hypot(a.x-b.x,a.z-b.z); }
    static double wrap(double angle) { return angle-360*floor((angle+180)/360); }
    static double ease(JsonObject key,double f,double duration) {
        double ramp=min(.5,.2/duration);
        if(flag(key,"_easeIn") && f<ramp) return f*(f/ramp)*(2-f/ramp);
        if(flag(key,"_easeOut") && 1-f<ramp) {
            double u=(1-f)/ramp;
            return 1-ramp*u*u*(2-u);
        }
        return f;
    }
    int index(double t) {
        int lo=0,hi=nodes.size();
        while(lo+1<hi) {
            int mid=(lo+hi)>>>1;
            if(nodes.get(mid).time<=t) lo=mid;
            else hi=mid;
        }
        return lo;
    }
    V point(double t) {
        int i=index(t);
        Node a=nodes.get(i);
        if(t<=a.time || i+1==nodes.size()) return a.at;
        Node b=nodes.get(i+1);
        double dt=b.time-a.time;
        return a.at.mix(b.at,ease(b.key,(t-a.time)/dt,dt));
    }
    double target(double t) {
        int i=index(t);
        Node a=nodes.get(i);
        if(t<a.time || i+1==nodes.size()) return a.yaw;
        Node b=nodes.get(i+1);
        if(flag(b.key,"snap")) return a.yaw;
        if(b.key.has("heading") && b.time-t<.12)
            return a.yaw+wrap(b.yaw-a.yaw)*(1-(b.time-t)/.12);
        if(b.key.has("yaw") && !b.key.has("heading"))
            return a.yaw+wrap(b.yaw-a.yaw)*(t-a.time)/(b.time-a.time);
        return a.yaw;
    }
    void advance(int tick) {
        if(tick>=pos.length) {
            int n=max(tick+1,2*pos.length);
            pos=Arrays.copyOf(pos,n); speed=Arrays.copyOf(speed,n); yaw=Arrays.copyOf(yaw,n);
        }
        while(last<tick) {
            int k=++last;
            double t=k/20.,before=(k-1)/20.;
            double walking=min(1,horizontal(point(before),point(t))*4);
            speed[k]=speed[k-1]+.4*(walking-speed[k-1]);
            pos[k]=pos[k-1]+speed[k];
            double delta=wrap(target(t)-yaw[k-1]);
            double prior=k>1?yaw[k-1]-yaw[k-2]:0;
            double limit=min(23,signum(delta)==signum(prior)?abs(prior)+10:10);
            yaw[k]=yaw[k-1]+(nodes.get(index(t)).snap>before?delta:clamp(delta*.48,-limit,limit));
        }
    }
    void sample(JsonObject state,double t) {
        require(t>=0 && t<=7200,"Scene clock must be within two hours");
        int k=(int)floor(t*20);
        advance(k+1);
        double f=t*20-k;
        Node node=nodes.get(index(t));
        double snap=nodes.get(index((k+1)/20.)).snap;
        double angle=snap>k/20.?(t<snap?yaw[k]:yaw[k+1]):yaw[k]+f*(yaw[k+1]-yaw[k]);
        state.addProperty("yaw",angle);
        state.addProperty("_life",t);
        if(rig==null && flag(state,"fallFlying")) {
            V delta=point((k+1)/20.).sub(point(k/20.));
            state.addProperty("_velocity2",delta.dot(delta));
            double distance=hypot(delta.x,delta.z);
            if(distance*distance>1e-5) {
                double look=toRadians(angle+num(state,"lookYaw",0));
                double x=-sin(look),z=-cos(look);
                double dot=(delta.x*x+delta.z*z)/distance;
                double turn=signum(delta.x*z-delta.z*x)*acos(min(1,abs(dot)));
                state.addProperty("_flightTurn",toDegrees(turn));
            }
        }
        if(!state.has("walk")) {
            // Routed speeds already describe the actual slower sneaking motion.
            state.addProperty("walk",speed[k]+f*(speed[k+1]-speed[k]));
            if(!state.has("stride")) state.addProperty("stride",(pos[k]+f*(pos[k+1]-pos[k]))*(flag(state,"baby")?3:1));
        } else if(rig==null && flag(state,"crouch")) {
            state.addProperty("walk",.3*num(state,"walk",0));
            state.addProperty("stride",.3*num(state,"stride",0));
        }
        if(rig==null || !state.has("while_moving")) return;
        Clip clip=rig.clip(str(state,"while_moving",""));
        double perLoop=num(state,"distance_per_loop",clip.length()*num(state,"speed",rig.gait==null?1.2:rig.gait.speed));
        require(perLoop>0 && clip.length()>0,"Expected a positive distance and clip length");
        double distance=node.distance-node.origin+horizontal(node.at,V.read(state.get("at")));
        state.addProperty("_moving",clip.name());
        state.addProperty("_phase",(distance%perLoop)/perLoop*clip.length());
    }
}
