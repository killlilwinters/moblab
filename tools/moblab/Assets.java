package moblab;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Assets {
    static final String VANILLA=System.getenv("MOBLAB_VANILLA");
    final String base,geo,namespace;
    final JsonObject config;
    JsonObject gaits;
    String gaitStamp;
    static final int LIMIT = 2 << 20;
    static final Map<String, Rig> rigs = cache(48);
    static final Map<String, Skin> skins = cache(96);
    static ZipFile jar;
    final Path root;
    final String ref;
    final Map<String,byte[]> snapshot = new HashMap<>();
    final Blocks models=new Blocks(this);
    final Map<String,JsonObject> items=new HashMap<>();
    final Set<String> missingSprites=new LinkedHashSet<>();
    final Set<Path> checked=new HashSet<>();

    static <K,T> Map<K,T> cache(int limit) {
        return Collections.synchronizedMap(new LinkedHashMap<>(16, .75f, true) {
            protected boolean removeEldestEntry(Map.Entry<K,T> e) { return size() > limit; }
        });
    }

    static void require(boolean test, String reason) {
        if (!test) throw new IllegalArgumentException(reason);
    }
    static String id(String s) {
        require(s.matches("[a-z0-9_-]+(?:/[a-z0-9_-]+)*"), "Invalid asset name " + s);
        return s;
    }
    static String str(JsonObject o, String key, String def) {
        return o.has(key) ? o.get(key).getAsString() : def;
    }
    static double num(JsonObject o, String key, double def) {
        double v = o.has(key) ? o.get(key).getAsDouble() : def;
        require(Double.isFinite(v), "Invalid " + key);
        return v;
    }
    static boolean flag(JsonObject o,String key) { return o.has(key) && o.get(key).getAsBoolean(); }
    static int count(JsonObject o,String key,int def,int min,int max) {
        int n = (int)num(o,key,def);
        require(n>=min && n<=max,key+" must be "+min+".."+max);
        return n;
    }
    static JsonObject obj(JsonObject o,String key) {
        return o.has(key) ? o.getAsJsonObject(key) : new JsonObject();
    }
    static JsonArray arr(JsonObject o,String key) {
        return o.has(key) ? o.getAsJsonArray(key) : new JsonArray();
    }
    static JsonObject json(byte[] data) {
        return Json.parse(new String(data,UTF_8)).getAsJsonObject();
    }
    static String fmt(String pattern,Object... args) { return String.format(Locale.US,pattern,args); }

    Assets(String path, String ref) throws IOException {
        Path p = Path.of(path);
        require(p.isAbsolute() && !path.startsWith("\\\\") && !path.startsWith("//"),"Use a local absolute root");
        root = p.toRealPath();
        this.ref=ref;
        Path settings=file("moblab.json");
        if(!Files.isRegularFile(settings)) settings=file("tools/moblab/moblab.json");
        if(Files.isRegularFile(settings)) {
            try(var in=Files.newInputStream(settings)) { config=json(read(in)); }
        } else config=new JsonObject();
        String detected=str(config,"namespace","");
        String resources=str(config,"assets","src/main/resources/assets");
        if(detected.isEmpty()) {
            try(var dirs=Files.list(file(resources))) {
                for(Path child:dirs.toList()) {
                    String name=child.getFileName().toString();
                    if(Files.isDirectory(file(resources+"/"+name+"/geckolib/models/entity"))) {
                        require(detected.isEmpty(),"Multiple asset namespaces. Set namespace in moblab.json");
                        detected=name;
                    }
                }
            }
        }
        namespace=id(detected);
        base=resources+"/"+namespace+"/";
        geo=base+"geckolib/models/entity/";
        require(Files.isDirectory(file(geo)),"Expected a GeckoLib checkout");
    }
    Path file(String relative) throws IOException {
        require(relative.matches("[a-zA-Z0-9._/ -]+") && !relative.contains("..") && !relative.startsWith("/"), "Invalid relative path");
        Path p = root.resolve(relative);
        check(p);
        return p;
    }
    BasicFileAttributes check(Path p) throws IOException {
        if(p.equals(root)) return null;
        Path parent=p.getParent();
        if(!parent.equals(root) && !checked.contains(parent)) {
            var attributes=check(parent);
            if(attributes==null) return null;
            require(attributes.isDirectory(),"Expected directory "+parent);
            checked.add(parent);
        }
        try {
            var attrs=Files.readAttributes(p,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            require(!attrs.isSymbolicLink() && !attrs.isOther(),"Links are outside the asset contract");
            return attrs;
        } catch(NoSuchFileException absent) { return null; }
    }
    Path outputDirectory() throws IOException {
        Path out = root;
        for (String part : List.of("run","moblab")) {
            out = out.resolve(part);
            if(!Files.exists(out,LinkOption.NOFOLLOW_LINKS)) {
                try { Files.createDirectory(out); } catch (FileAlreadyExistsException ignored) {}
            }
            require(check(out).isDirectory() && out.toRealPath().equals(out), "Output directory must be local to checkout");
        }
        return out;
    }
    Path output(String suffix) throws IOException {
        return Files.createTempFile(outputDirectory(),"mob-",suffix);
    }
    List<String> names() throws IOException {
        Path base = file(geo);
        try (var files = Files.walk(base,6)) {
            return files.filter(p -> p.toString().endsWith(".geo.json"))
                .map(p -> base.relativize(p).toString().replace('\\','/').replace(".geo.json","")).sorted().toList();
        }
    }
    static byte[] read(InputStream in) throws IOException {
        byte[] data = in.readNBytes(LIMIT+1);
        require(data.length<=LIMIT,"File exceeds 2 MiB");
        return data;
    }
    byte[] bytes(String path) throws IOException {
        if (!ref.isEmpty()) return snapshot.get(path);
        Path file = file(path);
        if (!Files.exists(file)) return null;
        try (InputStream in=Files.newInputStream(file)) { return read(in); }
    }
    void git(List<String> paths) throws IOException {
        require(ref.matches("[a-zA-Z0-9_][a-zA-Z0-9_./~^-]{0,119}"), "Use a branch, tag or commit");
        Process proc = new ProcessBuilder("git","--no-optional-locks","--no-lazy-fetch","cat-file","--batch")
            .directory(root.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try (var in = new BufferedInputStream(proc.getInputStream()); var out = proc.getOutputStream()) {
            for (String path : paths) {
                out.write((ref+":"+path+"\n").getBytes(UTF_8));
                out.flush();
                StringBuilder line = new StringBuilder();
                for (int b; (b=in.read())!='\n';) {
                    require(b>=0 && line.length()<512,"Could not read Git ref " + ref);
                    line.append((char)b);
                }
                if (line.toString().endsWith(" missing")) continue;
                String[] fields = line.toString().split(" ");
                require(fields.length==3 && fields[1].equals("blob"),"Expected a Git blob");
                int len = Integer.parseInt(fields[2]);
                require(len>=0 && len<=LIMIT,"Oversized Git blob");
                snapshot.put(path,in.readNBytes(len));
                require(in.read()=='\n',"Incomplete Git output");
            }
        } finally { proc.destroy(); }
    }
    static boolean hasVanilla() { return VANILLA!=null && !VANILLA.isBlank(); }
    static synchronized byte[] vanilla(String path) throws IOException {
        require(hasVanilla(),"Set MOBLAB_VANILLA to the game jar to use game assets");
        if (jar==null) jar=new ZipFile(VANILLA);
        ZipEntry entry = jar.getEntry("assets/minecraft/"+path);
        if (entry==null) return null;
        try (var in=jar.getInputStream(entry)) { return read(in); }
    }
    String stamp(String relative) throws IOException {
        Path p=root.resolve(relative);
        var attrs=check(p);
        if(attrs==null) return p+"-";
        return p+":"+attrs.lastModifiedTime().to(java.util.concurrent.TimeUnit.NANOSECONDS)+":"+attrs.size();
    }
    Rig rig(String name,String variant) throws IOException {
        id(name);
        if (variant.isEmpty() && (name.equals("gift_mimic") || name.equals("runaway_parcel"))) variant="red";
        String texture=base+"textures/entity/"+name+(variant.isEmpty()?"":"_"+id(variant));
        List<String> paths=new ArrayList<>(List.of(geo+name+".geo.json",base+"geckolib/animations/entity/"+name+".animation.json",
                texture+".png",texture+"_glowmask.png"));
        if(config.has("gaits")) {
            String path=str(config,"gaits","");
            file(path);
            paths.add(path);
        }
        StringBuilder key=new StringBuilder();
        if (ref.isEmpty()) {
            for (String p:paths) key.append(stamp(p));
            Rig hit=rigs.get(key.toString());
            if(hit!=null) return hit;
        } else git(paths);
        byte[] geo=bytes(paths.get(0)), anim=bytes(paths.get(1)), tex=bytes(paths.get(2)), glow=bytes(paths.get(3));
        require(geo!=null,"Missing geometry for "+name+" "+ref);
        Gait gait=null;
        if(paths.size()>4) {
            String current=ref.isEmpty()?stamp(paths.get(4)):ref;
            if(!current.equals(gaitStamp)) {
                byte[] data=bytes(paths.get(4));
                require(data!=null || !ref.isEmpty(),"Missing gait file "+paths.get(4));
                gaits=data==null?new JsonObject():json(data);
                gaitStamp=current;
            }
            if(gaits.has(name)) gait=new Gait(obj(gaits,name));
        }
        Rig rig=new Rig(name,json(geo),anim==null?new JsonObject():json(anim),tex,glow,gait);
        if (ref.isEmpty() && rig.weight<800_000) rigs.put(key.toString(),rig);
        return rig;
    }
    Skin skin(String path) throws IOException {
        return skin(path,false);
    }
    Skin skin(String path,boolean itemSprite) throws IOException {
        boolean mod=path.startsWith(namespace+":");
        String rel="textures/"+id(path.substring(path.indexOf(':')+1))+".png";
        String key=mod?stamp(base+rel):rel;
        Skin skin=skins.get(key);
        if(skin==null) {
            byte[] data=mod?bytes(base+rel):vanilla(rel);
            if(data==null && itemSprite) {
                missingSprites.add(path);
                // The atlas substitutes a black and magenta checker for an absent sprite.
                return new Skin(2,2,new int[]{0xff000000,-524040,-524040,0xff000000});
            }
            require(data!=null,"Missing "+path);
            skin=new Skin(data);
            if(skin.pixels.length<=32768) skins.put(key,skin);
        }
        return skin;
    }
}

final class Skin {
    final int w,h;
    final int[] pixels;
    Skin(byte[] data) throws IOException {
        var header=java.nio.ByteBuffer.wrap(data);
        Assets.require(data.length>=24 && header.getInt(0)==0x89504e47,"Expected PNG");
        w=header.getInt(16);
        h=header.getInt(20);
        Assets.require(w>0 && h>0 && (long)w*h<=1048576, "Texture exceeds one megapixel");
        BufferedImage image=ImageIO.read(new ByteArrayInputStream(data));
        pixels=image.getRGB(0,0,w,h,null,0,w);
    }
    Skin(int w,int h,int[] pixels) { this.w=w; this.h=h; this.pixels=pixels; }
    Skin(int argb) { w=h=1; pixels=new int[]{argb}; }

    private Boolean sheer;
    /** Painted see-through: more than a stray texel is neither clear nor solid. */
    boolean sheer() {
        if(sheer==null) {
            int part=0,paint=0;
            for(int color:pixels) {
                int a=color>>>24;
                if(a>=26) paint++;
                if(a>=26 && a<250) part++;
            }
            sheer=part>=8 && part*100L>=paint;
        }
        return sheer;
    }
}
