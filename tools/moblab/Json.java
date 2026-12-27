package moblab;

import java.util.*;
import java.util.regex.*;

// JSON trees for assets and the wire protocol. Keep token values and the order of object members.
sealed interface JsonElement permits JsonArray,JsonObject,JsonValue {
    default boolean isJsonArray() { return this instanceof JsonArray; }
    default boolean isJsonObject() { return this instanceof JsonObject; }
    default boolean isJsonNull() { return this==JsonValue.NULL; }
    default boolean isJsonPrimitive() { return this instanceof JsonValue && !isJsonNull(); }
    default JsonObject getAsJsonObject() {
        if(this instanceof JsonObject o) return o;
        throw new IllegalArgumentException("Expected an object");
    }
    default JsonArray getAsJsonArray() {
        if(this instanceof JsonArray a) return a;
        throw new IllegalArgumentException("Expected an array");
    }
    default String getAsString() {
        if(this instanceof JsonValue v && v.value()!=null) return v.value().toString();
        throw new IllegalArgumentException("Expected a value");
    }
    default double getAsDouble() {
        if(this instanceof JsonValue v && v.value() instanceof Number n) return n.doubleValue();
        return Double.parseDouble(getAsString());
    }
    default boolean getAsBoolean() { return Boolean.parseBoolean(getAsString()); }
    default JsonElement deepCopy() { return this; }
}

record JsonValue(Object value) implements JsonElement {
    static final JsonValue NULL=new JsonValue(null);
}

final class JsonObject implements JsonElement {
    final Map<String,JsonElement> fields=new LinkedHashMap<>();
    void add(String name,JsonElement value) { fields.put(name,value); }
    void addProperty(String name,Object value) { add(name,Json.tree(value)); }
    void remove(String name) { fields.remove(name); }
    boolean has(String name) { return fields.containsKey(name); }
    boolean isEmpty() { return fields.isEmpty(); }
    JsonElement get(String name) { return fields.get(name); }
    Set<String> keySet() { return fields.keySet(); }
    Set<Map.Entry<String,JsonElement>> entrySet() { return fields.entrySet(); }
    JsonObject getAsJsonObject(String name) { return get(name).getAsJsonObject(); }
    JsonArray getAsJsonArray(String name) { return get(name).getAsJsonArray(); }
    public JsonObject deepCopy() {
        JsonObject copy=new JsonObject();
        fields.forEach((k,v)->copy.add(k,v.deepCopy()));
        return copy;
    }
}
final class JsonArray extends ArrayList<JsonElement> implements JsonElement {
    public JsonArray deepCopy() {
        JsonArray copy=new JsonArray();
        for(JsonElement value:this) copy.add(value.deepCopy());
        return copy;
    }
}

final class Json {
    static final Pattern NUMBER=Pattern.compile("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[Ee][+-]?[0-9]+)?");
    final String text;
    int pos,nodes;
    Json(String text) { this.text=text; }
    static JsonElement parse(String input) {
        Json p=new Json(input);
        if(input.startsWith("\ufeff")) p.pos++;
        JsonElement node=p.value(0);
        p.space();
        if(p.pos!=input.length()) throw p.invalid();
        return node;
    }
    IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid JSON at character "+pos); }
    void space() { while(pos<text.length() && " \r\n\t".indexOf(text.charAt(pos))>=0) pos++; }
    boolean take(char c) {
        space();
        if(pos>=text.length() || text.charAt(pos)!=c) return false;
        pos++; return true;
    }
    String string() {
        if(!take('"')) throw invalid();
        int mark=pos;
        StringBuilder result=null;
        while(pos<text.length()) {
            char c=text.charAt(pos++);
            if(c=='"') return result==null?text.substring(mark,pos-1):result.append(text,mark,pos-1).toString();
            if(c<' ') throw invalid();
            if(c=='\\') {
                if(pos==text.length()) throw invalid();
                if(result==null) result=new StringBuilder();
                result.append(text,mark,pos-1);
                char e=text.charAt(pos++);
                result.append(switch(e) {
                    case '\\','"','/' -> e;
                    case 't' -> '\t';
                    case 'r' -> '\r';
                    case 'n' -> '\n';
                    case 'b' -> '\b';
                    case 'f' -> '\f';
                    case 'u' -> {
                        if(pos+4>text.length()) throw invalid();
                        pos+=4;
                        yield (char)Integer.parseInt(text,pos-4,pos,16);
                    }
                    default -> throw invalid();
                });
                mark=pos;
            }
        }
        throw invalid();
    }
    JsonElement value(int depth) {
        space();
        if(depth>96 || ++nodes>150000 || pos>=text.length()) throw invalid();
        if(take('{')) {
            JsonObject result=new JsonObject();
            if(take('}')) return result;
            do {
                String k=string();
                if(!take(':')) throw invalid();
                result.add(k,value(depth+1));
            } while(take(','));
            if(!take('}')) throw invalid();
            return result;
        }
        if(take('[')) {
            JsonArray result=new JsonArray();
            if(take(']')) return result;
            do { result.add(value(depth+1)); } while(take(','));
            if(!take(']')) throw invalid();
            return result;
        }
        if(text.charAt(pos)=='"') return new JsonValue(string());
        if(text.startsWith("true",pos)) { pos+=4; return new JsonValue(true); }
        if(text.startsWith("false",pos)) { pos+=5; return new JsonValue(false); }
        if(text.startsWith("null",pos)) { pos+=4; return JsonValue.NULL; }
        Matcher match=NUMBER.matcher(text).region(pos,text.length());
        if(!match.lookingAt()) throw invalid();
        pos=match.end();
        String raw=match.group();
        try { return new JsonValue(Long.parseLong(raw)); }
        catch(NumberFormatException ignored) {
            double n=Double.parseDouble(raw);
            if(!Double.isFinite(n)) throw invalid();
            return new JsonValue(n);
        }
    }
    static JsonElement tree(Object obj) {
        if(obj==null) return JsonValue.NULL;
        if(obj instanceof JsonElement node) return node;
        if(obj instanceof Map<?,?> map) {
            JsonObject o=new JsonObject();
            map.forEach((k,v)->o.add(k.toString(),tree(v)));
            return o;
        }
        if(obj instanceof Object[] array) obj=Arrays.asList(array);
        if(obj instanceof double[] array) {
            JsonArray a=new JsonArray();
            for(double n:array) a.add(new JsonValue(n));
            return a;
        }
        if(obj instanceof Iterable<?> items) {
            JsonArray a=new JsonArray();
            for(Object item:items) a.add(tree(item));
            return a;
        }
        return new JsonValue(obj);
    }
    static String encode(Object obj) {
        StringBuilder out=new StringBuilder();
        write(out,tree(obj));
        return out.toString();
    }
    static void quote(StringBuilder out,String value) {
        out.append('"');
        int start=0;
        for(int i=0;i<value.length();i++) {
            char c=value.charAt(i);
            if(c=='"' || c=='\\' || c<' ') {
                out.append(value,start,i);
                if(c<' ') out.append(String.format("\\u%04x",(int)c));
                else out.append('\\').append(c);
                start=i+1;
            }
        }
        out.append(value,start,value.length()).append('"');
    }
    static void write(StringBuilder out,JsonElement node) {
        switch(node) {
            case JsonValue v -> {
                if(v.value() instanceof String s) quote(out,s);
                else out.append(v.value());
            }
            case JsonArray a -> {
                out.append('[');
                for(int i=0;i<a.size();i++) {
                    if(i>0) out.append(',');
                    write(out,a.get(i));
                }
                out.append(']');
            }
            case JsonObject o -> {
                out.append('{');
                boolean comma=false;
                for(var e:o.entrySet()) {
                    if(comma) out.append(',');
                    quote(out,e.getKey());
                    out.append(':');
                    write(out,e.getValue());
                    comma=true;
                }
                out.append('}');
            }
        }
    }
}
