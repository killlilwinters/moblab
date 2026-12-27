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
        expect(str(Scene.pose(walker,.5),"animation","").equals("walk"),"Walk precedes then");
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
            options("walk_to",new double[]{1.5,0,.5},"patience",.25,"speed",1,
                "then",options("animation","wrong"),"otherwise",options("animation","listen"))));
        routes.prepare(actor,assets.rig("puff",""),3);
        expect(routes.report().contains("gave up after 0.25"),"Patience");
        JsonObject stopped=Scene.pose(actor,2);
        near(V.read(stopped.get("at")).sub(start).length(),.25);
        expect(str(stopped,"animation","").equals("listen"),"Never start then on timeout");
        var direct=options("mob","puff","at",new double[]{-.5,0,.5},
            "keys",List.of(options("t",1,"at",new double[]{1.5,0,.5})));
        routes.prepare(direct,assets.rig("puff",""),3);
        expect(routes.report().contains("Overlap puff with wall") && routes.report().contains("0.100 s"),"Collision time");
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
        } finally { server.stop(0); Moblab.workers.shutdown(); }
    }

    static void snapshot(String name,JsonObject o) throws Exception {
        o.addProperty("size",224);
        BufferedImage actual=new Preview(assets,o,false).picture();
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
        snapshot("beetle",options("mob","sprig","animation","flutter","time",.25,"yaw",-35,"pitch",18));
        snapshot("hare",options("mob","puff","animation","listen","time",.5,"view","front"));
        snapshot("night",options("mob","sprig","dark",true,"yaw",155,"pitch",12));
        snapshot("detour",options("scene","examples/detour.json","time",1.4,"pitch",32,"yaw",-20));
        snapshot("sealed",options("scene","examples/sealed.json","time",1.1,"pitch",55,"yaw",-35));
        protocol();
        System.out.println(assertions+" assertions passed. Snapshots "+(renew?"renewed":"verified"));
    }
}
