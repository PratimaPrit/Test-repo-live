package com.tomato.common;

import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.sql.*;

public class Db {
    public final JdbcTemplate jdbc;
    public Db(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public List<Map<String,Object>> rows(String sql,Object...args){return jdbc.query(sql,(rs,n)->{
        var result=new LinkedHashMap<String,Object>();var meta=rs.getMetaData();
        for(int i=1;i<=meta.getColumnCount();i++){Object v=rs.getObject(i);if(v instanceof Timestamp ts)v=ts.toInstant();else if(v instanceof java.time.OffsetDateTime odt)v=odt.toInstant();else if(v instanceof UUID)v=v.toString();else if(v!=null&&(meta.getColumnTypeName(i).equals("jsonb")||meta.getColumnTypeName(i).equals("json")))v=Json.read(v.toString());result.put(meta.getColumnLabel(i),v);}return result;
    },args);}
    public Map<String,Object> one(String sql,Object...args){var rows=rows(sql,args);if(rows.isEmpty())throw new ApiException(404,"NOT_FOUND","Resource not found.");return rows.getFirst();}
    public int update(String sql,Object...args){return jdbc.update(sql,args);}
    public void outbox(String type,String aggregate,Object payload){update("INSERT INTO outbox(id,event_type,aggregate_id,payload) VALUES (?::uuid,?,?,?::jsonb)",UUID.randomUUID().toString(),type,aggregate,Json.write(payload));}
}
