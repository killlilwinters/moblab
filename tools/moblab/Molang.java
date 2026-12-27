package moblab;

import java.util.*;
import java.util.regex.*;
import static java.lang.Math.*;
import static moblab.Assets.*;

// Small, side-effect-free subset for time-driven bones. Unsupported queries fail explicitly.
final class Molang {
    record Query(double life,double pos,double speed,double yaw,double pitch) {}
    interface Number { double eval(double time,Query query); }
    record Vector(Number x,Number y,Number z) {
        V at(double time,double life) { return at(time,new Query(life,0,0,0,0)); }
        V at(double time,Query query) {
            V value=new V(x.eval(time,query),y.eval(time,query),z.eval(time,query));
            require(Double.isFinite(value.dot(value)),"Nonfinite Molang result");
            return value;
        }
    }
    static Vector vector(JsonElement json) {
        if(json.isJsonPrimitive()) {
            Number n=parse(json.getAsString());
            return new Vector(n,n,n);
        }
        var a=json.getAsJsonArray();
        return new Vector(parse(a.get(0).getAsString()),parse(a.get(1).getAsString()),parse(a.get(2).getAsString()));
    }
    static final Pattern TOKEN=Pattern.compile("\\s*([0-9]*\\.?[0-9]+(?:e[+-]?[0-9]+)?|[a-z_][a-z_0-9.]*|[-+*/(),%])");
    final List<String> tokens=new ArrayList<>();
    int index;
    static Number parse(String input) {
        Molang parser=new Molang();
        String text=input.strip().toLowerCase(Locale.ROOT);
        require(text.length()<=512,"Molang expression too long");
        Matcher m=TOKEN.matcher(text);
        int end=0;
        while(m.find()) {
            require(m.start()==end,"Unsupported Molang: "+text);
            parser.tokens.add(m.group(1));
            end=m.end();
        }
        require(end==text.length(),"Unsupported Molang: "+text);
        Number result=parser.expression();
        require(parser.index==parser.tokens.size(),"Unexpected Molang token in "+text);
        return result;
    }
    boolean take(String value) {
        if(index==tokens.size() || !tokens.get(index).equals(value)) return false;
        index++; return true;
    }
    Number expression() {
        Number left=product();
        while(true) {
            Number a=left;
            if(take("+")) { Number b=product(); left=(t,l)->a.eval(t,l)+b.eval(t,l); }
            else if(take("-")) { Number b=product(); left=(t,l)->a.eval(t,l)-b.eval(t,l); }
            else return left;
        }
    }
    Number product() {
        Number left=atom();
        while(true) {
            Number a=left;
            if(take("*")) { Number b=atom(); left=(t,l)->a.eval(t,l)*b.eval(t,l); }
            else if(take("/")) { Number b=atom(); left=(t,l)->b.eval(t,l)==0?0:a.eval(t,l)/b.eval(t,l); }
            else if(take("%")) { Number b=atom(); left=(t,l)->a.eval(t,l)%b.eval(t,l); }
            else return left;
        }
    }
    Number atom() {
        if(take("-")) { Number n=atom(); return (t,l)->-n.eval(t,l); }
        if(take("+")) return atom();
        if(take("(")) { Number n=expression(); require(take(")"),"Missing )"); return n; }
        require(index<tokens.size(),"Incomplete Molang");
        String name=tokens.get(index++);
        if(name.equals("query.anim_time") || name.equals("q.anim_time")) return (t,l)->t;
        if(name.equals("query.life_time") || name.equals("q.life_time")) return (t,l)->l.life;
        if(name.equals("query.walk_pos") || name.equals("q.walk_pos")) return (t,l)->l.pos;
        if(name.equals("query.walk_speed") || name.equals("q.walk_speed")) return (t,l)->l.speed;
        if(name.equals("query.head_yaw") || name.equals("q.head_yaw")) return (t,l)->l.yaw;
        if(name.equals("query.head_pitch") || name.equals("q.head_pitch")) return (t,l)->l.pitch;
        if(name.equals("math.pi")) return (t,l)->PI;
        if(!name.startsWith("math.")) {
            try { double value=Double.parseDouble(name); return (t,l)->value; }
            catch(NumberFormatException e) { throw new IllegalArgumentException("Unsupported Molang query "+name); }
        }
        require(take("("),"Expected ( after "+name);
        Number a=expression(),b=take(",")?expression():null,c=take(",")?expression():null;
        require(take(")"),"Missing ) after "+name);
        int arity=switch(name) {
            case "math.min","math.max","math.pow","math.mod" -> 2;
            case "math.clamp","math.lerp" -> 3;
            default -> 1;
        };
        require(arity==(c!=null?3:b!=null?2:1),"Wrong argument count for "+name);
        return switch(name) {
            case "math.sin" -> (t,l)->sin(toRadians(a.eval(t,l)));
            case "math.cos" -> (t,l)->cos(toRadians(a.eval(t,l)));
            case "math.abs" -> (t,l)->abs(a.eval(t,l));
            case "math.sqrt" -> (t,l)->sqrt(a.eval(t,l));
            case "math.floor" -> (t,l)->floor(a.eval(t,l));
            case "math.ceil" -> (t,l)->ceil(a.eval(t,l));
            case "math.round" -> (t,l)->round(a.eval(t,l));
            case "math.min" -> (t,l)->min(a.eval(t,l),b.eval(t,l));
            case "math.max" -> (t,l)->max(a.eval(t,l),b.eval(t,l));
            case "math.pow" -> (t,l)->pow(a.eval(t,l),b.eval(t,l));
            case "math.mod" -> (t,l)->a.eval(t,l)%b.eval(t,l);
            case "math.clamp" -> (t,l)->clamp(a.eval(t,l),b.eval(t,l),c.eval(t,l));
            case "math.lerp" -> (t,l)->a.eval(t,l)+(b.eval(t,l)-a.eval(t,l))*c.eval(t,l);
            default -> throw new IllegalArgumentException("Unsupported Molang function "+name);
        };
    }
}
