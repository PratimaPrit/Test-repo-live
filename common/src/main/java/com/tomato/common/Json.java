package com.tomato.common;

import tools.jackson.databind.json.JsonMapper;
import java.util.*;

public final class Json {
    public static final JsonMapper MAPPER = JsonMapper.builder().findAndAddModules().build();
    private Json() {}
    public static String write(Object value) { return MAPPER.writeValueAsString(value); }
    @SuppressWarnings("unchecked") public static Map<String,Object> read(String text) {
        try { return object(MAPPER.readValue(text, Map.class)); }
        catch (Exception e) { throw new ApiException(400,"INVALID_JSON","Request body must be a JSON object."); }
    }
    @SuppressWarnings("unchecked") public static Map<String,Object> object(Object value) {
        if (!(value instanceof Map<?,?>)) throw new ApiException(400,"INVALID_INPUT","Expected an object.");
        return (Map<String,Object>) value;
    }
    public static Map<String,Object> object(Map<String,Object> map,String key) {
        if (!(map.get(key) instanceof Map<?,?> value)) throw ApiException.invalid(key,"INVALID_INPUT",key+" must be an object.");
        return object(value);
    }
    public static Map<String,Object> map(Object... pairs) {
        var result = new LinkedHashMap<String,Object>();
        for (int i=0;i<pairs.length;i+=2) result.put((String)pairs[i],pairs[i+1]);
        return result;
    }
    public static String text(Map<String,Object> map,String key) {
        Object v=map.get(key);
        if (!(v instanceof String s) || s.isBlank()) throw ApiException.invalid(key,"INVALID_INPUT",key+" is required.");
        return s;
    }
    public static String optionalText(Map<String,Object> body,String key,String fallback,int max) {
        if(!body.containsKey(key)) return fallback;
        Object value=body.get(key);
        if(!(value instanceof String text)) throw ApiException.invalid(key,"INVALID_INPUT",key+" must be a string.");
        if(text.length()>max) throw ApiException.invalid(key,"INVALID_INPUT",key+" must be at most "+max+" characters.");
        return text;
    }
    public static boolean bool(Map<String,Object> body,String key,boolean fallback) {
        if(!body.containsKey(key))return fallback;
        Object value=body.get(key);
        if(!(value instanceof Boolean flag)) throw ApiException.invalid(key,"INVALID_INPUT",key+" must be a boolean.");
        return flag;
    }
    public static String str(Object value) { return value == null ? null : value.toString(); }
    public static UUID id(String value) {
        try { return UUID.fromString(value); } catch (Exception e) { throw new ApiException(400,"INVALID_ID","Invalid identifier."); }
    }
    /** A required field holding an identifier. */
    public static String id(Map<String,Object> map,String key) {
        String value=text(map,key);
        try { UUID.fromString(value); return value; } catch (Exception e) { throw ApiException.invalid(key,"INVALID_ID",key+" must be a UUID."); }
    }
    public static int integer(Map<String,Object> body,String key,int defaultValue,int min,int max) {
        Object value=body.get(key); if (value==null) return defaultValue;
        try { int n=new java.math.BigDecimal(value.toString()).intValueExact();
            if(n<min||n>max) throw new ArithmeticException(); return n;
        } catch(Exception e) { throw ApiException.invalid(key,"INVALID_INPUT",key+" must be a whole number from "+min+" to "+max+"."); }
    }
    public static double number(Map<String,Object> body,String key,double min,double max) {
        try { double n=Double.parseDouble(body.get(key).toString());
            if(!Double.isFinite(n)||n<min||n>max) throw new ArithmeticException(); return n;
        } catch(Exception e) { throw ApiException.invalid(key,"INVALID_INPUT",key+" must be a number from "+min+" to "+max+"."); }
    }
}
