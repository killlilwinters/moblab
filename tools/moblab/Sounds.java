package moblab;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

final class Sounds {
    record Cue(double t,String name,double volume,double pitch) {}
    record Sample(Path path,double volume,double pitch) {}
    record Play(Cue cue,Sample sample) {}
    final Assets assets;
    final Path index;
    final Random random=new Random(0);
    final Map<String,JsonObject> events=new HashMap<>();
    final List<Cue> cues=new ArrayList<>();
    final List<Play> tracks=new ArrayList<>();
    final Set<String> missing=new LinkedHashSet<>();
    JsonObject objects;
    Sounds(Assets assets,Path index) {
        this.assets=assets;
        this.index=index;
    }

    void cue(double t,JsonElement value,double duration) {
        if(t<0 || t>=duration) return;
        JsonObject o=value.isJsonObject()?value.getAsJsonObject():new JsonObject();
        String name=value.isJsonPrimitive()?value.getAsString():str(o,"sound",str(o,"effect",""));
        require(!name.isBlank() && name.length()<=200,"Expected a sound event name");
        require(cues.size()<64,"At most 64 sound cues per video");
        cues.add(new Cue(t,name,num(o,"volume",1),num(o,"pitch",1)));
    }
    void explicit(JsonObject o,Film f) {
        for(JsonElement e:arr(o,"sounds")) cue(num(e.getAsJsonObject(),"t",0)-f.preview.time,e,f.duration);
    }
    void clip(Clip clip,double from,double until,double local,double duration) {
        double period=clip.loop().equals("true")?clip.length():0;
        for(var key:clip.sounds().entrySet()) {
            double t=from+Double.parseDouble(key.getKey())-local;
            if(period>0 && t<from) t+=ceil((from-t)/period)*period;
            for(;t<until && t>=from-1e-9;) {
                JsonElement v=key.getValue();
                if(v.isJsonArray()) {
                    if(v.getAsJsonArray().isEmpty()) break;
                    for(JsonElement e:v.getAsJsonArray()) cue(max(0,t),e,duration);
                } else cue(max(0,t),v,duration);
                if(period<=0) break;
                t+=period;
            }
        }
    }
    void layers(Rig rig,JsonObject o,double from,double until,double local,double duration) {
        for(String token:rig.animation(o).split("\\+")) {
            String[] spec=token.split("@");
            if(spec[0].equals("rest") || (spec[0].equals("walk") && !rig.clips.containsKey("move.walk"))
                || (spec.length>1 && Double.parseDouble(spec[1])==0)) continue;
            clip(rig.clip(spec[0]),from,until,local,duration);
        }
    }
    void timeline(Film f) {
        Preview p=f.preview;
        explicit(p.o,f);
        if(p.scene==null) {
            for(Rig r:p.rigs) layers(r,p.o,0,f.duration,p.time,f.duration);
        } else {
            explicit(p.scene.data,f);
            for(JsonElement e:arr(p.scene.data,"actors")) {
                JsonObject actor=e.getAsJsonObject();
                if(!actor.has("mob")) continue;
                double begin=max(p.time,num(actor,"start",0)),end=min(p.time+f.duration,num(actor,"end",Double.MAX_VALUE));
                if(begin>=end) continue;
                var cuts=new TreeSet<Double>();
                for(JsonElement k:arr(actor,"keys")) {
                    JsonObject key=k.getAsJsonObject();
                    double t=num(key,"t",0);
                    if(t>begin && t<end && (key.has("animation") || key.has("hidden") || key.has("offset"))) cuts.add(t);
                    if(flag(key,"dies") && t+1>begin && t+1<end) cuts.add(t+1);
                }
                double gone=num(actor,"start",0)+1;
                if(flag(actor,"dies") && gone>begin && gone<end) cuts.add(gone);
                cuts.add(end);
                for(double until:cuts) {
                    JsonObject state=Scene.pose(actor,begin);
                    if(state!=null && !flag(state,"hidden")) {
                        Rig r=p.scene.rigs.get(str(state,"mob","")+":"+str(state,"variant",""));
                        double start=begin+num(state,"_delay",0);
                        if(start<until) layers(r,state,start-p.time,until-p.time,num(state,"local",0),f.duration);
                    }
                    begin=until;
                }
            }
        }
        cues.sort(Comparator.comparingDouble(Cue::t));
    }
    Path vanillaFile(String key) throws IOException {
        if(index==null) return null;
        if(objects==null) {
            try(var in=Files.newInputStream(index)) { objects=obj(json(read(in)),"objects"); }
        }
        String hash=str(obj(objects,"minecraft/"+key),"hash","");
        if(!hash.matches("[a-f0-9]{40}")) return null;
        Path root=index.getParent().getParent().resolve("objects");
        Path file=root.resolve(hash.substring(0,2)).resolve(hash);
        return Files.isRegularFile(file) && file.toRealPath().startsWith(root.toRealPath())?file:null;
    }
    Path file(String namespace,String name) throws IOException {
        if(namespace.equals("minecraft")) return vanillaFile(name);
        String resources=str(assets.config,"assets","src/main/resources/assets");
        Path path=assets.file(resources+"/"+id(namespace)+"/"+name);
        return Files.isRegularFile(path)?path:null;
    }
    JsonObject events(String namespace) throws IOException {
        if(!events.containsKey(namespace)) {
            require(events.size()<8,"Too many sound namespaces");
            Path path=file(namespace,"sounds.json");
            JsonObject data=new JsonObject();
            if(path!=null) try(var in=Files.newInputStream(path)) { data=json(read(in)); }
            events.put(namespace,data);
        }
        return events.get(namespace);
    }
    static String[] parts(String name,String namespace) {
        String[] pair=name.contains(":")?name.split(":",2):new String[]{namespace,name};
        require(pair[1].matches("[a-z0-9_./-]+") && !pair[1].contains("..") && !pair[1].startsWith("/"),"Invalid sound name");
        return pair;
    }
    Sample resolve(String name,String namespace,double volume,double pitch,int depth) throws IOException {
        if(depth>12) return null;
        String[] id=parts(name,namespace);
        JsonArray list=arr(obj(events(id[0]),id[1]),"sounds");
        if(list.isEmpty()) return null;
        long total=0;
        for(JsonElement e:list) total+=weight(e);
        long choice=random.nextLong(total);
        for(JsonElement e:list) {
            choice-=weight(e);
            if(choice>=0) continue;
            String target;
            if(e.isJsonObject()) {
                JsonObject entry=e.getAsJsonObject();
                target=str(entry,"name","");
                volume*=num(entry,"volume",1);
                pitch*=num(entry,"pitch",1);
                if(str(entry,"type","file").equals("event")) return resolve(target,"minecraft",volume,pitch,depth+1);
            } else target=e.getAsString();
            String[] file=parts(target,"minecraft");
            Path path=file(file[0],"sounds/"+file[1]+".ogg");
            if(path==null) return null;
            return new Sample(path,Math.clamp(volume,0,1),Math.clamp(pitch,.5,2));
        }
        return null;
    }
    static int weight(JsonElement e) {
        return e.isJsonObject()?count(e.getAsJsonObject(),"weight",1,1,1000000):1;
    }
    void resolve() {
        for(Cue cue:cues) {
            Sample sample=null;
            try { sample=resolve(cue.name,assets.namespace,cue.volume,cue.pitch,0); }
            catch(IOException | IllegalArgumentException ignored) {}
            if(sample==null) missing.add(cue.name);
            else tracks.add(new Play(cue,sample));
        }
    }
    String report() {
        Set<String> used=new LinkedHashSet<>();
        for(Play play:tracks) used.add(play.cue.name);
        return (used.isEmpty()?"silent":tracks.size()+(tracks.size()==1?" cue: ":" cues: ")+String.join(", ",used))+
            (missing.isEmpty()?"":"\nMissing sounds: "+String.join(", ",missing)+" (check sounds.json and MOBLAB_ASSET_INDEX)");
    }
}
