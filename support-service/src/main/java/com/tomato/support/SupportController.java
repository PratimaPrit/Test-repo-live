package com.tomato.support;

import com.tomato.common.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;

@RestController
public class SupportController {
 private final OrderTools tools;private final AiSupport ai;private final TransactionTemplate tx;
 public SupportController(OrderTools tools,AiSupport ai,PlatformTransactionManager tm){this.tools=tools;this.ai=ai;tx=new TransactionTemplate(tm);}
 @PostMapping("/api/support/ask") Map<String,Object> ask(@RequestBody Map<String,Object> body,HttpServletRequest req){return ai.ask(Json.text(body,"order_id"),Json.text(body,"question"),Actor.from(req));}
 @PostMapping("/api/support/tickets") Map<String,Object> ticket(@RequestBody Map<String,Object> body,HttpServletRequest req){var actor=Actor.from(req);actor.require("customer");String order=Json.text(body,"order_id"),message=Json.text(body,"message");ApiException.require(message.length()<=2000,400,"INVALID_INPUT","Message is too long.");tools.execute("get_order",order,actor);String id=UUID.randomUUID().toString();tools.db.update("INSERT INTO tickets(id,order_id,customer_id,evaluation,message) VALUES (?::uuid,?::uuid,?::uuid,?,?)",id,order,actor.id(),actor.evaluation(),message);return Json.map("id",id,"order_id",order,"status","OPEN","message","Your request is recorded. This does not cancel or refund the order.");}
 @GetMapping("/api/support/tickets/{id}") Map<String,Object> ticket(@PathVariable String id,HttpServletRequest req){var actor=Actor.from(req);actor.require("customer","admin");var ticket=tools.db.one("SELECT * FROM tickets WHERE id=?::uuid AND evaluation=?",Json.id(id).toString(),actor.evaluation());actor.self(Json.str(ticket.get("customer_id")));return ticket;}
 @GetMapping("/api/admin/tickets") Map<String,Object> list(HttpServletRequest req){var a=Actor.from(req);a.require("admin");return Json.map("tickets",tools.db.rows("SELECT * FROM tickets WHERE evaluation=? ORDER BY created_at DESC LIMIT 100",a.evaluation()));}
 @PostMapping("/api/admin/tickets/{id}/status") Map<String,Object> update(@PathVariable String id,@RequestBody Map<String,Object> body,HttpServletRequest req){var a=Actor.from(req);a.require("admin");String status=Json.text(body,"status"),note=Json.text(body,"note");ApiException.require(Set.of("OPEN","IN_PROGRESS","RESOLVED").contains(status)&&note.length()<=2000,400,"INVALID_INPUT","Invalid ticket update.");return tx.execute(s->{var ticket=tools.db.one("SELECT * FROM tickets WHERE id=?::uuid AND evaluation=? FOR UPDATE",Json.id(id).toString(),a.evaluation());tools.db.update("UPDATE tickets SET status=?,resolution=?,updated_at=now() WHERE id=?::uuid",status,note,id);tools.db.update("INSERT INTO ticket_audit(id,ticket_id,actor_id,status,note) VALUES (?::uuid,?::uuid,?::uuid,?,?)",UUID.randomUUID().toString(),id,a.id(),status,note);ticket.put("status",status);ticket.put("resolution",note);return ticket;});}
}
