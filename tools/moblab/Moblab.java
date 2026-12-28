package moblab;

import com.sun.net.httpserver.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import static java.nio.charset.StandardCharsets.UTF_8;
import static moblab.Assets.*;

public final class Moblab {
    static final String VERSION="1.2";
    static final String INSTANCE=UUID.randomUUID().toString();
    static final CountDownLatch retiring=new CountDownLatch(1);
    static int port;
    static final ThreadPoolExecutor workers=new ThreadPoolExecutor(3,3,30,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(32),Thread.ofPlatform().priority(Thread.MIN_PRIORITY+1).name("moblab-",1).factory());
    static volatile long last=System.nanoTime();
    static final Map<String,JsonObject> tools=new LinkedHashMap<>();
    static final String POSE=" animation time walk stride lookYaw lookPitch baby scale item hand candy thread variant laden chested redNose saddled tamed unarmored rear phased busy raw replace translucent";
    static final String CAMERA=" view yaw pitch size zoom panX panY background player grid dark light";
    static final String SHEET=" duration frames angles columns";
    static final String STAGE="scene framing"+CAMERA+SHEET;
    static {
        tool("list","List rigs and clips in seconds (* loops). Give mob for bone names.","mob","");
        tool("texture","Label atlas islands. Gray is unused, pink is clear inside a face.","mob variant","mob");
        tool("window","Open the shared live viewer on the host desktop. For a person at the computer.","mob animation","");
        tool("scene","Storyboard a scene from a checkout-relative JSON file. Set frames=1 for a single moment.","time "+STAGE,"scene");
        tool("film","Write APNG (default), looping GIF or MP4 with sound and return a contact sheet. Supply mob or scene. fps controls motion, frames controls the sheet.","mob fps format sounds "+STAGE+POSE,"");
        tool("check","Inspect UVs, texture, pose and motion. Optionally select one animation, give walking speed in blocks/s, or request details.","mob"+POSE+" speed samples details","mob");
        tool("picture","Render a pose. Use animation=walk+attack.swing@0.8 for layers, time in seconds, view=front/side/back/top/three_quarter or yaw and pitch in degrees.","mob"+POSE+CAMERA,"mob");
        tool("pick","Repeat picture arguments with x,y from its top left to identify the visible bone, cube, face and atlas texel.","mob"+POSE+CAMERA+" x y","mob x y");
        tool("sheet","Compare poses at a fixed scale. Comma-separated angles, or comma-separated mobs together. ref compares Git to disk. size is per tile.","mob"+POSE+CAMERA+SHEET+" ref","mob");
    }
    static void tool(String name,String desc,String keys,String required) {
        JsonObject fields=new JsonObject();
        for(String key:("root "+keys).split(" ")) {
            String type=switch(key) {
                case "frames","columns","size","x","y","fps","samples" -> "integer";
                case "yaw","pitch","zoom","panX","panY","time","walk","stride","scale","lookYaw","lookPitch","thread","duration","light","rear","speed" -> "number";
                case "player","grid","dark","baby","raw","replace","busy","laden","chested","redNose","saddled","tamed","unarmored","phased","details","translucent" -> "boolean";
                default -> "string";
            };
            fields.add(key,Json.tree(Map.of("type",type)));
        }
        fields.getAsJsonObject("root").addProperty("description","Absolute path to your mod checkout");
        if(fields.has("scene")) fields.getAsJsonObject("scene").addProperty("description",
            "Checkout-relative JSON file or inline JSON string. A player actor accepts item (right), offhand (left), crouch, "
            +"swing, hurt, dies, sit, swim, lie, fallFlying, skin, slim, use and useHand. "
            +"Use block, bow, charge, charged, rocket, trident, spear, spyglass, horn, brush, eat, drink, cast or none. "
            +"Set arms.right or arms.left to pitch or [pitch,yaw,roll] in degrees (-90 reaches forward). "
            +"Keys ease each arm. Set it to null to resume automatic motion.");
        if(fields.has("framing")) fields.getAsJsonObject("framing").addProperty("enum",List.of("all","actors"));
        if(name.equals("film")) {
            fields.getAsJsonObject("format").addProperty("enum",List.of("apng","gif","mp4"));
            fields.add("sounds",Json.tree(Map.of("type","array","items",Map.of("type","object","required",List.of("t","sound"),
                "properties",Map.of("t",Map.of("type","number"),"sound",Map.of("type","string"),
                "volume",Map.of("type","number"),"pitch",Map.of("type","number"))))));
        }
        var schema=Map.of("type","object","properties",fields,"required",("root "+required).trim().split(" "),"additionalProperties",false);
        tools.put(name,Json.tree(Map.of("name",name,"description",desc,"inputSchema",schema)).getAsJsonObject());
    }

    static void validate(String name,JsonObject o) {
        require(tools.containsKey(name),"Unknown tool "+name);
        JsonObject schema=obj(tools.get(name),"inputSchema");
        for(JsonElement key:arr(schema,"required")) require(o.has(key.getAsString()),"Missing "+key.getAsString());
        for(String key:o.keySet()) require(obj(schema,"properties").has(key),"Unknown argument "+key);
    }
    static JsonObject call(String name,JsonObject o) throws Exception {
        validate(name,o);
        Assets assets=new Assets(str(o,"root",""),"");
        String message=str(o,"mob",name);
        BufferedImage image=null;
        switch(name) {
            case "list" -> message=Preview.list(assets,o);
            case "window" -> message=Viewer.show(assets,o);
            case "check" -> message=new Check().run(assets,o);
            case "scene","film" -> {
                if(name.equals("film") && !o.has("frames")) o.addProperty("frames",6);
                Preview p=new Preview(assets,o,true);
                image=p.sheet();
                if(p.scene!=null && !p.scene.routes.events.isEmpty()) message+="\n"+p.scene.routes.report();
                if(p.scene!=null && !p.scene.transitions.report.isEmpty())
                    message+="\n"+String.join("\n",p.scene.transitions.report);
                if(name.equals("film")) message+="\n"+new Film(p).write();
            }
            case "texture" -> {
                Atlas atlas=new Atlas(assets.rig(message,str(o,"variant","")),new Check());
                image=atlas.image(); message=atlas.summary();
            }
            case "picture","pick","sheet" -> {
                Preview p=new Preview(assets,o,name.equals("sheet"));
                image=name.equals("sheet")?p.sheet():p.picture();
                if(name.equals("pick")) { message=p.hit; image=null; }
                for(Rig rig:p.rigs) if(rig.missing) message+=" | missing texture for "+rig.name;
            }
            default -> throw new IllegalArgumentException("Unknown tool "+name);
        }
        if(!assets.missingSprites.isEmpty()) message+="\nMissing item textures: "+String.join(", ",assets.missingSprites);
        return result(assets,message,image);
    }
    static JsonObject result(Assets assets,String message,BufferedImage image) throws IOException {
        JsonArray contents=new JsonArray();
        if(image!=null) {
            Path path=assets.output(".png");
            byte[] data=png(image);
            Files.write(path,data);
            message+="\n"+image.getWidth()+"x"+image.getHeight()+"\n"+path;
            int edge=Math.max(image.getWidth(),image.getHeight());
            if(edge>1600 || data.length>1500000) {
                double k=Math.min(1,1440./edge);
                BufferedImage small=new BufferedImage((int)(k*image.getWidth()),(int)(k*image.getHeight()),BufferedImage.TYPE_INT_ARGB);
                var g=small.createGraphics();
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image,0,0,small.getWidth(),small.getHeight(),null); g.dispose();
                data=png(small);
            }
            contents.add(Json.tree(Map.of("type","text","text",message)));
            contents.add(Json.tree(Map.of("type","image","mimeType","image/png","data",Base64.getEncoder().encodeToString(data))));
        } else contents.add(Json.tree(Map.of("type","text","text",message)));
        JsonObject result=new JsonObject(); result.add("content",contents);
        return result;
    }
    static byte[] png(BufferedImage img) throws IOException {
        var out=new ByteArrayOutputStream();
        try(Png png=new Png(out,img.getWidth(),img.getHeight(),1,1)) { png.frame(img); }
        return out.toByteArray();
    }
    static Object error(int code,String msg,JsonElement id) {
        return Map.of("jsonrpc","2.0","error",Map.of("code",code,"message",msg),"id",id);
    }
    static String reason(Throwable e) {
        String msg=e.getMessage();
        return msg==null?e.getClass().getSimpleName():msg.substring(0,Math.min(400,msg.length()));
    }
    static Object rpc(JsonObject request) {
        JsonElement id=request.get("id");
        if(!"2.0".equals(str(request,"jsonrpc","")) || !request.has("method"))
            return error(-32600,"Invalid request",JsonValue.NULL);
        if(id==null) return null;
        String method=str(request,"method","");
        JsonObject p=obj(request,"params");
        Object response;
        switch(method) {
            case "initialize" -> {
                String ver=str(p,"protocolVersion","");
                if(!Set.of("2025-03-26","2025-06-18","2025-11-25").contains(ver)) ver="2025-11-25";
                response=Map.of("protocolVersion",ver,"capabilities",Map.of("tools",Map.of()),
                    "serverInfo",Map.of("name","moblab","version",VERSION));
            }
            case "ping" -> response=Map.of();
            case "tools/list" -> response=Map.of("tools",tools.values());
            case "tools/call" -> {
                try { response=call(str(p,"name",""),obj(p,"arguments")); }
                catch(Exception | StackOverflowError e) {
                    response=Map.of("isError",true,"content",List.of(Map.of("type","text","text",reason(e))));
                }
            }
            default -> { return error(-32601,"Method not found",id); }
        }
        return Map.of("jsonrpc","2.0","id",id,"result",response);
    }
    static void handle(HttpExchange x) throws IOException {
        try(x) {
            Headers headers=x.getRequestHeaders();
            String host=headers.getFirst("Host"),origin=headers.getFirst("Origin");
            if(host==null || !Set.of("127.0.0.1:"+port,"localhost:"+port).contains(host) ||
                (origin!=null && (!origin.equals("http://"+host) || headers.get("Origin").size()!=1))) {
                x.sendResponseHeaders(403,-1); return;
            }
            if(x.getRequestURI().getPath().equals("/mcp/replace")) {
                if(origin!=null || !"POST".equals(x.getRequestMethod()) || !INSTANCE.equals(headers.getFirst("X-Moblab-Replace"))) {
                    x.sendResponseHeaders(403,-1);
                    return;
                }
                x.sendResponseHeaders(202,-1);
                retiring.countDown();
                return;
            }
            if(!x.getRequestURI().getPath().equals("/mcp")) { x.sendResponseHeaders(404,-1); return; }
            x.getResponseHeaders().set("X-Moblab-Instance",INSTANCE);
            if(retiring.getCount()==0) {
                x.getResponseHeaders().set("Retry-After","1");
                x.sendResponseHeaders(503,-1);
                return;
            }
            if(!x.getRequestMethod().equals("POST")) {
                x.getResponseHeaders().set("Allow","POST"); x.sendResponseHeaders(405,-1); return;
            }
            String type=headers.getFirst("Content-Type");
            if(type==null || !type.split(";")[0].trim().equalsIgnoreCase("application/json")) {
                x.sendResponseHeaders(415,-1); return;
            }
            byte[] body=x.getRequestBody().readNBytes(262145);
            if(body.length>262144) { x.sendResponseHeaders(413,-1); return; }
            last=System.nanoTime();
            Object result;
            try { result=rpc(json(body)); }
            catch(Exception | StackOverflowError e) { result=error(-32700,"Invalid JSON-RPC request",JsonValue.NULL); }
            if(result==null) { x.sendResponseHeaders(202,-1); return; }
            byte[] data=Json.encode(result).getBytes(UTF_8);
            x.getResponseHeaders().set("Content-Type","application/json");
            x.sendResponseHeaders(200,data.length);
            x.getResponseBody().write(data);
        }
    }
    static HttpServer start(int requestedPort) throws IOException {
        ImageIO.setUseCache(false);
        System.setProperty("sun.net.httpserver.maxReqTime","15");
        System.setProperty("sun.net.httpserver.maxRspTime",System.getProperty("moblab.answerSeconds","180"));
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",requestedPort),32);
        port=server.getAddress().getPort();
        workers.allowCoreThreadTimeOut(true);
        server.setExecutor(workers);
        server.createContext("/mcp",Moblab::handle);
        server.start();
        return server;
    }
    // The successor is already compiled and running before the current process drains.
    static void replace(int port,String instance) throws IOException,InterruptedException {
        URI uri=URI.create("http://127.0.0.1:"+port+"/mcp/replace");
        HttpURLConnection old=(HttpURLConnection)uri.toURL().openConnection(Proxy.NO_PROXY);
        try {
            old.setRequestMethod("POST");
            old.setRequestProperty("X-Moblab-Replace",instance);
            old.setConnectTimeout(3000);
            old.setReadTimeout(180000);
            require(old.getResponseCode()==202,"Server declined replacement");
        } finally { old.disconnect(); }
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(190);
        while(System.nanoTime()<deadline) {
            Thread.sleep(75);
            try(Socket probe=new Socket()) {
                probe.connect(new InetSocketAddress("127.0.0.1",port),500);
            } catch(ConnectException done) { return; }
        }
        throw new IOException("Previous server is still running");
    }
    public static void main(String[] args) throws Exception {
        int requested=Integer.getInteger("moblab.port",47321);
        if(args.length==2 && args[0].equals("--replace")) replace(requested,args[1]);
        HttpServer server;
        try { server=start(requested); }
        catch(BindException busy) { return; }
        while(!retiring.await(60,TimeUnit.SECONDS)) {
            if(System.nanoTime()-last>=TimeUnit.HOURS.toNanos(3) && workers.getActiveCount()==0) break;
        }
        while(workers.getActiveCount()>0 || !workers.getQueue().isEmpty()) Thread.sleep(25);
        server.stop(2);
        workers.shutdown();
        if(retiring.getCount()==0) System.exit(0);
    }
}
