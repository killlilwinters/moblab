package moblab;

import java.awt.image.BufferedImage;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import static moblab.Assets.*;
import static java.lang.Math.*;

public final class Suite {
    static int assertions;
    static Assets assets;
    static boolean renew;
    static Path snapshots=Path.of("tests/snapshots");

    static void expect(boolean ok,String description) {
        if(!ok) throw new AssertionError(description);
        assertions++;
    }
    static void near(double value,double expected) {
        expect(abs(value-expected)<.00001,"Expected "+expected+", got "+value);
    }
    static void vector(V v,double x,double y,double z) { near(v.x,x);near(v.y,y);near(v.z,z); }
    static JsonObject options(Object... args) {
        JsonObject o=new JsonObject();
        for(int i=0;i<args.length;i+=2) o.addProperty((String)args[i],args[i+1]);
        return o;
    }
    static void models() throws Exception {
        expect(assets.names().equals(List.of("puff","sprig")),"Discover example models");
        Rig r=assets.rig("sprig","");
        expect(r.skin.w==128 && r.glow!=null,"Painted atlas and emissive mask");
        expect(r.bones.get("antenna_l").parent().equals("head"),"Bone hierarchy");
        int[] glass=new int[16];
        Arrays.fill(glass,0xffffffff);
        for(int i=0;i<7;i++) glass[i]=0x80ffffff;
        expect(!r.skin.sheer() && !new Skin(4,4,glass.clone()).sheer(),"Stray half-transparent texels do not make a texture see-through");
        glass[7]=0x80ffffff;
        expect(new Skin(4,4,glass).sheer(),"See-through texture");
        for(boolean blend:new boolean[]{false,true}) {
            List<Quad> quads=new ArrayList<>();
            r.draw(assets,quads,options("translucent",blend),0,Mat.I);
            expect(quads.stream().allMatch(q->q.mat.blend()==blend),"Force or forbid blending");
        }
        expect(r.clip("flutter").tracks().size()==3,"Load animation tracks");
        near(r.clip("flutter").length(),1);
        near(r.clip("idle").tracks().getFirst().sample(.25).x,3);
        near(r.clip("idle").tracks().getFirst().sample(.5).x,6);
        near(assets.rig("puff","").clip("idle").tracks().getFirst().sample(.5).y,8);
        Mat x=Mat.pose(new V(1,2,3),new V(90,0,0),new V(2,0,0),new V(1,2,1));
        vector(x.point(new V(1,3,3)),3,2,1);
        Mat y=Mat.pose(V.ZERO,new V(0,90,0),V.ZERO,V.ONE);
        vector(y.point(new V(0,0,-1)),-1,0,0);
        vector(y.then(x).point(new V(1,3,3)),1,2,-3);
        vector(Mat.pose(V.ZERO,new V(0,0,90),V.ZERO,V.ONE).point(new V(1,0,0)),0,-1,0);
        JsonObject pose=options("animation","flutter");
        vector(r.matrices(pose,1.25,Mat.I).get("root").point(V.ZERO),0,2.16,0);
        var model=options("name","test");
        var box=options("size",new double[]{6,4,2},"origin",new double[]{0,0,0},"uv",new double[]{1,3});
        Cube c=new Cube(box,model,0);
        expect(c.faces[0].equals(new UV(3,5,6,4,0)),"North face box UV");
        expect(c.faces[1].equals(new UV(11,5,6,4,0)),"South face box UV");
        expect(c.faces[4].equals(new UV(3,3,6,2,0)),"Top face box UV");
        box.addProperty("mirror",true);
        Cube mirror=new Cube(box,model,1);
        expect(mirror.faces[0].equals(c.faces[0].flip()),"Mirrored north UV");
        expect(mirror.faces[2].equals(c.faces[3].flip()),"Mirrored east/west UV");
        box.add("uv",options("south",options("uv",new double[]{4,5},"uv_size",new double[]{3,2})));
        box.addProperty("mirror",false);
        Cube flat=new Cube(box,model,2);
        expect(flat.faces[0]==null && flat.faces[1].equals(new UV(4,5,3,2,0)),"Explicit face UV");
        Check.Box a=new Check.Box(c,Mat.I),b=new Check.Box(mirror,Mat.I);
        expect(a.fight(b,r)!=null,"Coincident differently painted faces");
        expect(a.fight(new Check.Box(mirror,Mat.I.move(new V(7,0,0))),r)==null,"Separated faces");
        expect(a.fight(new Check.Box(mirror,Mat.I.move(new V(6,0,0))),r)==null,"Edge contact");
        Check check=new Check();
        check.animation(r,Clip.load("broken",options("bones",options("absent",options("rotation",new double[]{0,0,0})))));
        expect(check.warnings.containsKey("unknown bone"),"Unknown animation bone");
        expect(new Check().run(assets,options("mob","sprig")).contains("no game jar"),"Checks run offline");
    }

    static Scene scene(String path) throws Exception {
        return new Scene(assets,new JsonValue(path),new JsonObject());
    }
    static void navigation() throws Exception {
        Scene detour=scene("examples/detour.json"),sealed=scene("examples/sealed.json");
        String report=detour.routes.report();
        expect(report.contains("arrived") && !report.contains("Overlap"),report);
        JsonObject walker=arr(detour.data,"actors").get(0).getAsJsonObject();
        expect(str(detour.state(walker,.5),"animation","").equals("misc.idle") &&
            num(detour.state(walker,.5),"walk",0)>0,"Idle under the walk precedes then");
        expect(str(Scene.pose(walker,4.9),"animation","").equals("flutter"),"Then starts on arrival");
        expect(sealed.routes.report().contains("no way"),"Unreachable goal");
        JsonObject stuck=arr(sealed.data,"actors").get(0).getAsJsonObject();
        expect(str(Scene.pose(stuck,2),"animation","").equals("listen"),"Use otherwise");
        Routes routes=new Routes(assets);
        V start=new V(-.5,0,.5),goal=new V(1.5,0,.5),box=new V(.6,1,0);
        routes.add("water",new V(0,-1,0),new JsonObject());
        expect(routes.path(start,goal,box,false).size()>routes.path(start,goal,box,true).size(),"Avoid water");
        routes.blocks.clear();
        routes.add("wall",V.ZERO,new JsonObject());
        expect(routes.path(start,new V(.5,1,.5),box,false)!=null,"Step up");
        expect(routes.path(start,new V(.5,2,.5),box,false)==null,"Do not stand in midair");
        routes.add("wall",new V(0,1,0),new JsonObject());
        expect(routes.path(start,new V(.5,2,.5),box,false)==null,"Do not climb two blocks");
        expect(!routes.clear(start,goal,box,false),"Swept hit");
        expect(routes.clear(start,start,box,false),"Small actor fits");
        expect(!routes.clear(start,start,new V(1.2,1,0),false),"Wide actor does not fit");
        JsonObject actor=options("mob","puff","at",new double[]{-.5,0,.5},"keys",List.of(
            options("walk_to",new double[]{1.5,0,.5},"animation","listen","patience",.25,"speed",1,
                "then",options("animation","wrong"),"otherwise",options("animation","listen"))));
        routes.prepare(actor,assets.rig("puff",""),3);
        expect(routes.report().contains("gave up after 0.25"),"Patience");
        expect(str(Scene.pose(actor,.1),"animation","").equals("listen"),"Keep the authored base under walk");
        JsonObject stopped=Scene.pose(actor,2);
        near(V.read(stopped.get("at")).sub(start).length(),.25);
        expect(str(stopped,"animation","").equals("listen"),"Never start then on timeout");
        var direct=options("mob","puff","at",new double[]{-.5,0,.5},
            "keys",List.of(options("t",1,"at",new double[]{1.5,0,.5})));
        routes.prepare(direct,assets.rig("puff",""),3);
        expect(routes.report().contains("Overlap puff with wall") && routes.report().contains("0.100 s"),"Collision time");
    }
    static void movement() throws Exception {
        Path root=Files.createTempDirectory(assets.outputDirectory(),"motion-test-");
        Path model=root.resolve("assets/critters/geckolib/models/entity");
        Files.createDirectories(model);
        Files.write(model.resolve("pet.geo.json"),assets.bytes(assets.geo+"sprig.geo.json"));
        Files.writeString(root.resolve("moblab.json"),"""
            {"namespace":"critters","assets":"assets","gaits":"steps.json"}
            """);
        Path steps=root.resolve("steps.json");
        Files.writeString(steps,"{}");
        Assets fixture=new Assets(root.toString(),"");
        Rig pet=fixture.rig("pet","");
        JsonObject actor=options("mob","pet","keys",List.of(options("t",1,"at",new double[]{1,0,0})));
        Scene scene=new Scene(fixture,options("actors",List.of(actor)),options());
        var rest=scene.state(actor,0);
        near(num(rest,"walk",-1),0);
        var first=scene.state(actor,.05);
        near(num(first,"walk",0),.08);
        near(num(scene.state(actor,.1),"stride",0),.208);
        var moved=pet.matrices(first,.05,Mat.I);
        var still=pet.matrices(rest,0,Mat.I);
        double fr=moved.get("leg_fr").y().z;
        expect(abs(fr-still.get("leg_fr").y().z)>.05,"Pulled quadruped swings its front leg");
        near(moved.get("leg_hl").y().z,fr);
        near(moved.get("leg_hr").y().z,-fr);
        near(moved.get("leg_fl").y().z,-fr);
        near(num(scene.state(actor,4),"walk",1),0);
        near(num(scene.state(actor,.1),"stride",0),.208);
        actor.addProperty("baby",true);
        near(num(scene.state(actor,.1),"stride",0),3*.208);
        actor.addProperty("gait",false);
        near(pet.matrices(scene.state(actor,.1),.1,Mat.I).get("leg_fr").y().z,still.get("leg_fr").y().z);
        actor.addProperty("walk",.9);
        near(num(scene.state(actor,.5),"walk",0),.9);
        Files.writeString(steps,"""
            {"pet":{"speed":2.2,"clips":["rest"],"bones":{
              "leg_fr":{"rotation":["math.cos(query.walk_pos*38.17)*80*query.walk_speed",0,0],
                "position":["query.head_pitch","query.life_time-query.anim_time","query.head_yaw"],"scale":1}
            }}}
            """);
        Rig configured=fixture.rig("pet","");
        near(configured.gait.speed,2.2);
        var state=options("walk",.5,"stride",0,"_life",3,"lookPitch",4,"lookYaw",5);
        var poses=new HashMap<String,Pose>();
        var leg=new Pose();
        leg.r=new V(2,0,0);
        poses.put("leg_fr",leg);
        configured.gait.apply(poses,state,1,.5);
        vector(leg.t,4,2,5);
        vector(leg.r,42,0,0);
        near(configured.matrices(state,1,Mat.I).get("leg_fr").y().z,-sin(toRadians(40)));
        expect(!new Gait(options("clips",List.of("idle"))).enabled(pet,"rest"),"Clip gate");
        expect(new Gait(options("clips",List.of())).enabled(pet,"walk"),"Built-in walk enables gait");
        Files.writeString(steps,"""
            {"pet":{"speed":0,"bones":{}}}
            """);
        near(fixture.rig("pet","").gait.speed,0);
        near(fixture.rig("pet","").matrices(first,.05,Mat.I).get("leg_fr").y().z,still.get("leg_fr").y().z);

        Routes routes=new Routes(assets);
        V box=new V(.6,1,.6),a=new V(-1,0,.5),b=new V(3,0,2);
        expect(routes.path(a,b,box,false).size()==2,"Cut clear diagonals");
        routes.add("wall",V.ZERO,new JsonObject());
        routes.add("wall",new V(0,1,0),new JsonObject());
        List<V> path=routes.path(a,b,box,false);
        expect(path.size()>2,"Keep a corner where a shortcut clips the box");
        for(int i=1;i<path.size();i++) expect(routes.clear(path.get(i-1),path.get(i),box,false),"Full width fits each segment");
        JsonObject walker=options("mob","pet","yaw",85,"at",new double[]{-1,0,.5},"keys",List.of(
            options("t",0,"walk_to",new double[]{3,0,2},"then",options("yaw",125))));
        routes.prepare(walker,configured,6);
        Motion walk=new Motion(walker,configured);
        double end=walk.nodes.getLast().time();
        expect(end<3 && walk.point(.05).sub(a).length()<2.2*.05,"Use gait speed and ease in");
        expect(walk.point(end-.05).sub(b).length()<2.2*.05,"Ease out");
        double prev=85;
        for(int i=0;i<=60;i++) {
            JsonObject o=Scene.pose(walker,i/12.);
            walk.sample(o,i/12.);
            double yaw=num(o,"yaw",0);
            if(abs(yaw-prev)>40) throw new AssertionError("Yaw jump "+(yaw-prev));
            prev=yaw;
        }
        near(Motion.wrap(prev-125),0);
        JsonObject instant=options("yaw",0,"keys",List.of(options("t",0,"yaw",150)));
        Motion turn=new Motion(instant,null);
        var once=Scene.pose(instant,.05);
        turn.sample(once,.05);
        expect(num(once,"yaw",0)>0 && num(once,"yaw",0)<=30,"Rate limit zero-duration turns");
        instant.getAsJsonArray("keys").get(0).getAsJsonObject().addProperty("snap",true);
        new Motion(instant,null).sample(once,.05);
        near(num(once,"yaw",0),150);

        var wheel=options("mob","sprig","keys",List.of(
            options("t",0,"while_moving","flutter","distance_per_loop",2),
            options("t",1,"at",new double[]{1,0,0}),options("t",2,"at",new double[]{1,0,0}),
            options("t",3,"at",new double[]{3,0,0})));
        Scene roll=new Scene(assets,options("actors",List.of(wheel)),options());
        near(num(roll.state(wheel,.5),"_phase",-1),.25);
        near(num(roll.state(wheel,1.75),"_phase",-1),.5);
        near(num(roll.state(wheel,2.75),"_phase",-1),.25);
    }
    static HttpResponse<String> send(HttpClient c,String body,String origin) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+Moblab.port+"/mcp"))
            .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if(origin!=null) request.header("Origin",origin);
        return c.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
    static JsonObject rpc(HttpClient c,String method,JsonObject params) throws Exception {
        String request=Json.encode(options("jsonrpc","2.0","id",19,"method",method,"params",params));
        var response=send(c,request,null);
        expect(response.statusCode()==200,method);
        var result=Json.parse(response.body()).getAsJsonObject();
        near(num(result,"id",-1),19);
        return result;
    }
    static void protocol() throws Exception {
        var server=Moblab.start(0);
        try(var c=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            expect(server.getAddress().getAddress().isLoopbackAddress(),"Loopback only");
            expect(send(c,"{}","https://example.invalid").statusCode()==403,"Reject foreign Origin");
            expect(send(c,"{",null).body().contains("-32700"),"Parse error");
            expect(send(c,"{}",null).body().contains("-32600"),"Invalid request");
            expect(send(c,"{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}",null).statusCode()==202,"Notification");
            var init=obj(rpc(c,"initialize",options("protocolVersion","2025-06-18")),"result");
            expect(str(init,"protocolVersion","").equals("2025-06-18"),"Negotiation");
            var tools=arr(obj(rpc(c,"tools/list",options()),"result"),"tools");
            expect(tools.size()==9,"Tool discovery");
            for(JsonElement tool:tools) expect(Json.encode(tool).contains("\"required\":[\"root\""),"Require root");
            expect(rpc(c,"missing",options()).has("error"),"Unknown method");
            var args=options("mob","puff","size",96);
            var call=options("name","picture","arguments",args);
            expect(flag(obj(rpc(c,"tools/call",call),"result"),"isError"),"Missing root");
            args.addProperty("root",assets.root.toString());
            args.addProperty("mob","../outside");
            expect(flag(obj(rpc(c,"tools/call",call),"result"),"isError"),"Path traversal");
            args.addProperty("mob","puff");
            var content=arr(obj(rpc(c,"tools/call",call),"result"),"content");
            expect(content.size()==2 && str(content.get(1).getAsJsonObject(),"mimeType","").equals("image/png"),"Image content");
            var uri=URI.create("http://127.0.0.1:"+Moblab.port+"/mcp/replace");
            var retire=HttpRequest.newBuilder(uri).POST(HttpRequest.BodyPublishers.noBody());
            expect(c.send(retire.build(),HttpResponse.BodyHandlers.discarding()).statusCode()==403,"Refuse unmarked replacement");
            retire.header("X-Moblab-Replace",Moblab.INSTANCE);
            expect(c.send(retire.copy().header("Origin","https://example.invalid").build(),
                HttpResponse.BodyHandlers.discarding()).statusCode()==403,"Refuse browser replacement");
            expect(c.send(retire.build(),HttpResponse.BodyHandlers.discarding()).statusCode()==202,"Start replacement");
            expect(send(c,"{}",null).statusCode()==503,"Signal draining to clients");
        } finally { server.stop(0); Moblab.workers.shutdown(); }
    }

    // Expected values are computed by hand from the shape of a remote player: 15/16 scale, a two-pixel sneak offset, 0.5 rad of lean.
    static void posture() {
        var bones=Player.pose(Mat.I,options("player",true,"crouch",true));
        vector(bones.get("head").t(),0,16.5775,0);
        vector(bones.get("body").t(),0,17.515,0);
        vector(bones.get("body").point(new V(0,-12,0)),0,17.515-11.25*cos(.5),11.25*sin(.5));
        for(int s:new int[]{1,-1}) {
            String side=s==1?"_r":"_l";
            vector(bones.get("arm"+side).t(),-s*4.6875,15.64,0);
            vector(bones.get("leg"+side).t(),-s*1.78125,9.265,3.75);
            vector(bones.get("leg"+side).point(new V(0,-12,0)),-s*(1.78125+11.25*sin(.005)),9.265-11.25*cos(.005),3.75);
            // Shoulder + Rz(-s*0.1) Rx(18 degrees) (-s,-10,-2), all scaled by 15/16.
            vector(Player.pose(Mat.I,options("player",true,s==1?"item":"offhand","lanterns:prop")).get("hand"+side).t(),-s*6.452602439,12.438494867,-4.68026529);
        }
        var raised=options("player",true,"arms",options("right",0),"keys",List.of(options("t",1,"crouch",true,"arms",options("right",-90))));
        expect(!flag(Scene.pose(raised,.999),"crouch") && flag(Scene.pose(raised,1),"crouch"),"Sneaking switches at its key");
        vector(PlayerPose.override(Scene.pose(raised,.25),"right",V.ZERO),-14.0625,0,0);
    }
    static void actors() throws Exception {
        var hero=options("player",true,"skin","gold","keys",List.of(
            options("t",.5,"at",new double[]{1,0,0},"hurt",true,"swing",true),
            options("t",1,"crouch",true,"lookYaw",25),options("t",2,"dies",true)));
        var item=options("item","lanterns:prop","keys",List.of(
            options("t",.1,"held_by",options("actor",1,"bone","hand_r")),options("t",.6),
            options("t",2,"at",new double[]{0,0,0})));
        var scene=new Scene(assets,options("actors",List.of(item,hero)),options());
        var live=scene.new Frame(.25);
        var player=live.actor(1);
        var o=player.state();
        double step=cos(num(o,"stride",0)*.6662)*num(o,"walk",0);
        near(player.bones().get("leg_r").y().z,-.9375*sin(1.4*step)*cos(.005));
        near(player.bones().get("arm_r").y().z,.9375*sin(step-.05*sin(5*.067)));                      // idle sway after five ticks
        near(live.actor(0).world().t().sub(player.bones().get("hand_r").t()).length(),0);
        var drop=scene.new Frame(.6);
        near(drop.actor(0).world().t().sub(drop.actor(1).bones().get("hand_r").t()).length(),0);
        var later=scene.new Frame(1.3);
        near(later.actor(0).world().t().length(),drop.actor(0).world().t().length()/2);
        var tossed=options("item","lanterns:prop","held_by",options("actor",1,"bone","hand_r"),"keys",List.of(
            options("t",.6,"throw",options("velocity",new double[]{.1,.2,0}))));
        var toss=new Scene(assets,options("actors",List.of(tossed,hero.deepCopy())),options());
        var before=toss.new Frame(.6);
        var hand=before.actor(1).bones().get("hand_r").t();
        near(before.actor(0).world().t().sub(hand).length(),0);
        vector(toss.new Frame(.65).actor(0).world().t().sub(hand),1.6,3.2,0);
        expect(!flag(o,"_hurt") && flag(drop.actor(1).state(),"_hurt") && !flag(later.actor(1).state(),"_hurt"),"Ten ticks of damage");
        near(num(scene.state(hero,.65),"_swing",0),.5);
        expect(!scene.state(hero,.8).has("_swing"),"Single six-tick swing");
        expect(later.actor(1).bones().get("head").t().y<20,"Crouch lowers head");
        near(scene.new Frame(2.9).actor(1).bones().get("root").y().unit().x,1);
        expect(scene.new Frame(3).actor(1)==null,"Gone after the death animation");
        double idle=Player.pose(Mat.I,options("item","lanterns:prop")).get("hand_r").t().y;
        for(String use:List.of("block","bow","spyglass","horn","trident"))
            expect(Player.pose(Mat.I,options("item","lanterns:prop","use",use)).get("hand_r").t().y>idle+2,"Raise hand for "+use);
        near(Player.pose(Mat.I,options("lie",true)).get("head").t().y,0);
        expect(Player.paint(options("skin","purple"))!=Player.paint(options("skin","blue")),"Distinct coats");

        var mob=options("mob","puff","animation","idle","keys",List.of(options("t",.5,"animation","listen","hurt",true),
            options("t",2,"animation","idle","blend",0)));
        var clips=new Scene(assets,options("actors",List.of(mob)),options());
        var mid=clips.new Frame(.6).actor(0);
        near(num(mid.state(),"_mix",0),.5);
        near(num(mid.state(),"local",1),0);
        near(num(clips.state(mob,.8),"local",0),.1);
        near(num(clips.state(mob,2.1),"local",0),.1);
        near(mid.bones().get("head").z().x,sin(toRadians(4)));
        expect(clips.geometry(.6,false,new Camera(options(),"front")).stream().allMatch(q->q.hurt),"Mob tint");
        expect(clips.geometry(1,false,new Camera(options(),"front")).stream().noneMatch(q->q.hurt),"Mob tint expires");
        var ball=options("item","lanterns:prop","held_by",options("actor",0,"bone","head","offset",new double[]{0,0,-.25}));
        var attached=new Scene(assets,options("actors",List.of(mob,ball)),options()).new Frame(.6);
        var head=attached.actor(0).bones().get("head");
        var pivot=mid.rig().bones.get("head").pivot();
        near(attached.actor(1).world().t().sub(head.point(pivot.add(new V(0,0,-4)))).length(),0);
        var friends=options("actors",List.of(options("player",true,"at",new double[]{-1,0,0},"skin","red","use","eat"),
            options("player",true,"at",new double[]{1,0,0},"lookYaw",-30,"crouch",true,"offhand","shield")));
        snapshot("players",options("scene",friends,"yaw",18,"pitch",9));
    }
    static void fades() throws Exception {
        var old=new Pose();
        old.r=new V(170,0,0);
        old.t=new V(8,0,0);
        var target=new Pose();
        target.r=new V(-170,0,0);
        var from=Map.of("part",old);
        var to=Map.of("part",target);
        Transitions.mix(from,to,.5);
        near(target.r.x,-180);
        near(target.t.x,4);
        target.s=V.ZERO;
        target.r=V.ZERO;
        Transitions.mix(from,to,.25);
        near(target.r.x,170);
        near(target.t.x,8);
        near(target.s.x,.84375);
        old.s=V.ONE.mul(.001);
        target.s=V.ONE;
        target.r=new V(62,0,0);
        target.t=new V(4,3,6);
        Transitions.mix(from,to,.5);
        near(target.r.x,62);
        near(target.t.x,4);
        near(target.s.x,.5005);

        Rig r=assets.rig("puff","");
        var actor=options("mob","puff","animation","idle","keys",List.of(
            options("t",.5,"animation","listen","gait",false,"at",new double[]{1,0,0}),
            options("t",1.5,"animation","idle","blend",2),options("t",2,"animation","listen","blend",0)));
        var timeline=options("actors",List.of(actor),"duration",2.5);
        var clip=r.clip("listen");
        clip.sounds().add("0.3",options("effect","test:ding"));
        try {
            for(String mode:List.of("geckolib","crossfade")) {
                boolean immediate=mode.equals("crossfade");
                assets.config.addProperty("blend_mode",mode);
                var preview=new Preview(assets,options("scene",timeline.deepCopy()),true);
                Scene scene=preview.scene;
                var p=arr(scene.data,"actors").getFirst().getAsJsonObject();
                near(num(scene.state(p,.6),"local",-1),immediate?.1:0);
                near(num(scene.state(p,1.65),"local",-1),immediate?.15:.05);
                near(num(scene.state(p,2.1),"local",-1),.1);
                expect(scene.transitions.report.size()==3 && scene.transitions.report.getFirst().contains(
                    immediate?"runs 0.500s":"runs 0.700s"),"Report actual clip clock");
                var sounds=new Sounds(assets,null);
                sounds.timeline(new Film(preview));
                near(sounds.cues.getFirst().t(),immediate?.8:1);
                near(sounds.cues.getLast().t(),2.3);
                if(immediate) {
                    var frozen=scene.new Frame(nextDown(.5)).actor(0);
                    var mid=scene.new Frame(.6).actor(0);
                    double angle=asin(frozen.bones().get("leg_r").y().z);
                    expect(abs(angle)>.01,"Old pose contains the walking gait");
                    near(mid.bones().get("leg_r").y().z,sin(angle*.5));
                    double ear=r.clip("listen").tracks().getFirst().sample(.1).z;
                    near(scene.transitions.pose(scene,p,mid.state(),r,.6).get("ear_r").r.z,ear*.5);
                    near(scene.new Frame(.5).actor(0).bones().get("leg_r").y().z,sin(angle));
                }
            }
            var hidden=options("mob","puff","hidden",true,"keys",List.of(
                options("t",.5,"animation","listen","hidden",false),
                options("t",.65,"dies",true)));
            var resumed=new Preview(assets,options("scene",options("duration",4,"actors",List.of(hidden))),true);
            expect(num(resumed.scene.state(hidden,.55),"_fade",0)==-1,"Forget a pose after five hidden ticks");
            var sounds=new Sounds(assets,null);
            sounds.timeline(new Film(resumed));
            expect(sounds.cues.size()==1,"No new animation cues after death");
        } finally {
            assets.config.remove("blend_mode");
            clip.sounds().remove("0.3");
        }
    }
    static void effects() throws Exception {
        var launch=options("velocity",new double[]{.2,.2,0});
        Flight flight=new Flight(List.of(),V.ZERO,.6,0,launch);
        vector(flight.positions.get(1),.2,.2,0);
        vector(flight.positions.get(2),.2+.2*.91,.2+.12*.98,0);
        near(flight.positions.getLast().y,0);
        var platform=new Routes.Block("ledge",new V(-1,0,-1),new V(2,1,1),false);
        var landing=new Flight(List.of(platform),new V(0,1.1,0),.6,0,options("velocity",new double[]{.1,-.2,0}));
        near(landing.positions.get(1).y,1);
        near(landing.positions.get(2).x,.1+.1*.546);
        var actor=options("player",true,"keys",List.of(options("t",1,"throw",launch),
            options("t",1.15,"hurt",true),options("t",4,"at",new double[]{5,0,0})));
        var rope=options("from",options("actor",0,"bone","hand_r"),"to",new double[]{2,1,0},
            "sag",.25,"width",.1,"color","ff0000ff","keys",List.of(
                options("t",2,"width",.3,"color","0000ff00","to",new double[]{4,1,0})));
        var rail=options("from",new double[]{0,0,0},"to",new double[]{2,0,0},"width",.25,
            "texture","lanterns:entity/sprig","flat",true);
        Scene s=new Scene(assets,options("actors",List.of(actor),"strips",List.of(rope,rail)),options());
        near(V.read(s.state(actor,1.1).get("at")).x,.382);
        near(V.read(s.state(actor,1.2).get("at")).x,flight.positions.get(4).x);
        near(V.read(s.state(actor,2.5).get("at")).y,0);
        near(V.read(s.state(actor,4).get("at")).x,5);
        expect(V.read(s.state(actor,3.99).get("at")).x>4.99,"Ease into the next position");
        Camera camera=new Camera(options(),"front");
        var strips=s.geometry(1,false,camera).stream().filter(q->q.label.startsWith("strip")).toList();
        expect(strips.size()==17,"Sag segments and one flat quad");
        var q=strips.getFirst();
        near(q.a.sub(q.d).length(),3.2);
        near(q.mat.alpha(),128./255);
        expect(q.tint==0xff800080,"Interpolate strip color");
        V start=s.new Frame(1).actor(0).bones().get("hand_r").t();
        near(q.a.mix(q.d,.5).sub(start).length(),0);
        near(strips.get(15).b.mix(strips.get(15).c,.5).x,48);
        near(strips.get(8).a.mix(strips.get(8).d,.5).y,(start.y+16)/2-4);
        near(strips.getLast().normal.y,1);
        expect(strips.getLast().mat.skin().w==128,"Textured strip");
        near(q.d.sub(q.a).dot(camera.forward),0);
        snapshot("impact",options("scene","examples/counter.json","time",1.45,"framing","actors","yaw",-16,"pitch",12));
    }
    static void media() throws Exception {
        Film original=new Film(new Preview(assets,options("mob","sprig"),true));
        expect(original.format.equals("apng") && original.fps==12 && original.size==288,"Keep APNG defaults");
        var scene=options("scene","examples/detour.json","framing","actors","format","gif");
        Preview actors=new Preview(assets,scene,true);
        Camera tight=new Camera(scene,actors.view),wide=new Camera(scene,actors.view);
        actors.fit(tight,.1);
        wide.fit(actors.geometry(.1,wide));
        expect(tight.span()<wide.span(),"Exclude scenery when framing actors");
        Raster still=new Raster(tight,scene,200,200,tight.span()), moved=new Raster(tight,options("panX",.25,"panY",-.5),200,200,tight.span());
        near(still.cx-moved.cx,.25*.89*200);
        near(moved.cy-still.cy,-.5*.89*200);
        Film gif=new Film(actors);
        expect(gif.size==480 && gif.fps==16,"Chat defaults");
        var o=options("mob","sprig","format","gif","animation","flutter","size",224,"fps",16);
        Film film=new Film(new Preview(assets,o,true));
        String report=film.write();
        Path path=Path.of(report.lines().findFirst().orElseThrow());
        expect(report.contains("1.000 s | 224x224 | "+Files.size(path)+" bytes | silent"),"GIF details");
        byte[] data=Files.readAllBytes(path);
        expect(new String(data,784,11,java.nio.charset.StandardCharsets.US_ASCII).equals("NETSCAPE2.0")
            && data[797]==0 && data[798]==0,"GIF loops forever");
        var reader=ImageIO.getImageReadersByFormatName("gif").next();
        try(var input=ImageIO.createImageInputStream(path.toFile())) {
            reader.setInput(input);
            expect(reader.getNumImages(true)==16,"GIF frame count");
            BufferedImage canvas=new BufferedImage(224,224,BufferedImage.TYPE_INT_ARGB);
            var g=canvas.createGraphics();
            int ticks=0;
            for(int i=0;i<16;i++) {
                var meta=(javax.imageio.metadata.IIOMetadataNode)reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                var pos=meta.getElementsByTagName("ImageDescriptor").item(0).getAttributes();
                var control=meta.getElementsByTagName("GraphicControlExtension").item(0).getAttributes();
                ticks+=Integer.parseInt(control.getNamedItem("delayTime").getNodeValue());
                g.drawImage(reader.read(i),Integer.parseInt(pos.getNamedItem("imageLeftPosition").getNodeValue()),
                    Integer.parseInt(pos.getNamedItem("imageTopPosition").getNodeValue()),null);
                if(i==5) snapshot("gif-motion",canvas);
            }
            g.dispose();
            expect(ticks==100,"GIF timing compensates for centisecond rounding");
        } finally { reader.dispose(); Files.delete(path); }

        Path root=Files.createTempDirectory(assets.outputDirectory(),"sound-test-");
        Path mod=root.resolve("src/main/resources/assets/example");
        Files.createDirectories(mod.resolve("geckolib/models/entity"));
        Files.createDirectories(mod.resolve("sounds"));
        Files.writeString(mod.resolve("sounds/tap.ogg"),"fixture");
        Files.writeString(mod.resolve("sounds.json"),"""
            {"tap":{"sounds":["example:tap"]},
             "random":{"sounds":["example:tap",{"name":"example:tap","weight":9,"pitch":0.25}]},
             "bell":{"sounds":[{"name":"minecraft:bell","type":"event","pitch":1.5,"volume":0.5}]},
             "cycle":{"sounds":[{"name":"example:cycle","type":"event"}]}}
            """);
        Path index=root.resolve("indexes/1.json");
        Files.createDirectories(index.getParent());
        String one="1".repeat(40),two="2".repeat(40);
        Files.writeString(index,Json.encode(options("objects",options("minecraft/sounds.json",options("hash",one),
            "minecraft/sounds/bell.ogg",options("hash",two)))));
        Path store=root.resolve("objects");
        Files.createDirectories(store.resolve("11"));
        Files.createDirectories(store.resolve("22"));
        Files.writeString(store.resolve("11/"+one),"""
            {"bell":{"sounds":[{"name":"bell","volume":0.7,"pitch":2}]}}
            """);
        Files.writeString(store.resolve("22/"+two),"fixture");
        var fake=new Assets(root.toString(),"");
        Sounds sounds=new Sounds(fake,index);
        var sample=sounds.resolve("example:bell","example",1,1,0);
        near(sample.pitch(),2);
        near(sample.volume(),.35);
        expect(sample.path().equals(store.resolve("22/"+two)),"Resolve hashed sound through event");
        near(sounds.resolve("tap","example",1,.01,0).pitch(),.5);
        expect(sounds.resolve("cycle","example",1,1,0)==null,"Bound event recursion");
        Sounds a=new Sounds(fake,index),b=new Sounds(fake,index);
        Set<Double> pitches=new HashSet<>();
        for(int i=0;i<32;i++) {
            var chosen=a.resolve("random","example",1,1,0);
            if(!chosen.equals(b.resolve("random","example",1,1,0))) throw new AssertionError("Unstable sound");
            pitches.add(chosen.pitch());
        }
        expect(pitches.size()==2,"Weighted deterministic variants");
        Clip clip=Clip.load("clip",options("animation_length",1,"loop",true,
            "sound_effects",options("0.25",List.of(options("effect","example:bell"),options("effect","example:tap")))));
        sounds.clip(clip,0,2,.5,2);
        expect(sounds.cues.size()==4,"Looped animation cues and arrays");
        near(sounds.cues.get(0).t(),.75);
        near(sounds.cues.get(2).t(),1.75);
        sounds.explicit(options("sounds",List.of(options("sound","absent","t",.1))),film);
        sounds.resolve();
        expect(sounds.report().contains("Missing sounds: absent") && sounds.tracks.size()==4,"Report missing, keep valid cues");
        String command=String.join(" ",Video.command("ffmpeg",film,sounds,path));
        expect(command.contains("asetrate=96000") && command.contains("adelay=36000S") && command.contains("amix=inputs=4")
            && command.contains("alimiter") && command.contains("libx264") && command.contains("yuv420p")
            && command.contains("+faststart") && command.contains("aac"),"Timed, limited MP4 audio and video");
    }

    static void snapshot(String name,JsonObject o) throws Exception {
        o.addProperty("size",224);
        snapshot(name,new Preview(assets,o,false).picture());
    }
    static void snapshot(String name,BufferedImage actual) throws Exception {
        Path path=snapshots.resolve(name+".png");
        if(renew) {
            Files.createDirectories(snapshots);
            Files.write(path,Moblab.png(actual));
            return;
        }
        BufferedImage expected=ImageIO.read(path.toFile());
        int count=0;
        BufferedImage diff=new BufferedImage(224,224,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<224;y++) for(int x=0;x<224;x++) {
            int a=actual.getRGB(x,y),b=expected.getRGB(x,y),max=0;
            for(int n=0;n<32;n+=8) max=max(max,abs((a>>n&255)-(b>>n&255)));
            if(max>2) count++;
            diff.setRGB(x,y,max>2?0xff3c65:Raster.lit(a,55));
        }
        if(count>50) {
            Path output=assets.outputDirectory().resolve(name+"-diff.png");
            Files.write(output,Moblab.png(diff));
            throw new AssertionError(name+" differs at "+count+" pixels. See run/moblab/"+output.getFileName());
        }
        expect(true,"Snapshot "+name);
    }
    public static void main(String[] args) throws Exception {
        renew=Arrays.asList(args).contains("--renew");
        ImageIO.setUseCache(false);
        assets=new Assets(Path.of(".").toAbsolutePath().toString(),"");
        models();
        navigation();
        movement();
        posture();
        actors();
        fades();
        effects();
        media();
        snapshot("beetle",options("mob","sprig","animation","flutter","time",.25,"yaw",-35,"pitch",18));
        snapshot("hare",options("mob","puff","animation","listen","time",.5,"view","front"));
        snapshot("night",options("mob","sprig","dark",true,"yaw",155,"pitch",12));
        snapshot("detour",options("scene","examples/detour.json","time",1.4,"pitch",32,"yaw",-20));
        snapshot("sealed",options("scene","examples/sealed.json","time",1.1,"pitch",55,"yaw",-35));
        protocol();
        System.out.println(assertions+" assertions passed. Snapshots "+(renew?"renewed":"verified"));
    }
}
