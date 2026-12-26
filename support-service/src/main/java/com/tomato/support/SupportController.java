package com.tomato.support;

import com.tomato.common.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;

@RestController
public class SupportController {
 private final OrderTools tools;private final AiSupport ai;private final TransactionTemplate tx;
 public SupportController(OrderTools tools,AiSupport ai,PlatformTransactionManager tm){this.tools=tools;this.ai=ai;tx=new TransactionTemplate(tm);}
 @Operation(summary="Ask about an order: where it is, or why it is late")
 @ApiResponse(responseCode="200",description="An answer made of verified facts",content=@Content(schema=@Schema(implementation=ApiSchemas.Answer.class)))
 @PostMapping("/api/support/ask") Map<String,Object> ask(@RequestBody @Schema(implementation=ApiSchemas.Question.class) Map<String,Object> body,HttpServletRequest req){return ai.ask(Json.id(body,"order_id"),Json.text(body,"question"),Actor.from(req));}
 @Operation(summary="Open a customer-care ticket")
 @ApiResponse(responseCode="200",description="Ticket recorded",content=@Content(schema=@Schema(implementation=ApiSchemas.TicketOpened.class)))
 @PostMapping("/api/support/tickets") Map<String,Object> ticket(@RequestBody @Schema(implementation=ApiSchemas.NewTicket.class) Map<String,Object> body,HttpServletRequest req){var actor=Actor.from(req);actor.require("customer");String order=Json.id(body,"order_id"),message=Json.text(body,"message");ApiException.require(message.length()<=2000,400,"INVALID_INPUT","Message is too long.");tools.execute("get_order",order,actor);String id=UUID.randomUUID().toString();tools.db.update("INSERT INTO tickets(id,order_id,customer_id,evaluation,message) VALUES (?::uuid,?::uuid,?::uuid,?,?)",id,order,actor.id(),actor.evaluation(),message);return Json.map("id",id,"order_id",order,"status","OPEN","message","Your request is recorded. This does not cancel or refund the order.");}
 @Operation(summary="Read a ticket")
 @ApiResponse(responseCode="200",description="The ticket",content=@Content(schema=@Schema(implementation=ApiSchemas.Ticket.class)))
 @GetMapping("/api/support/tickets/{id}") Map<String,Object> ticket(@PathVariable String id,HttpServletRequest req){var actor=Actor.from(req);actor.require("customer","admin");var ticket=tools.db.one("SELECT * FROM tickets WHERE id=?::uuid AND evaluation=?",Json.id(id).toString(),actor.evaluation());actor.self(Json.str(ticket.get("customer_id")));return ticket;}
 @Operation(summary="Latest 100 tickets")
 @ApiResponse(responseCode="200",description="The tickets",content=@Content(schema=@Schema(implementation=ApiSchemas.Tickets.class)))
 @GetMapping("/api/admin/tickets") Map<String,Object> list(HttpServletRequest req){var a=Actor.from(req);a.require("admin");return Json.map("tickets",tools.db.rows("SELECT * FROM tickets WHERE evaluation=? ORDER BY created_at DESC LIMIT 100",a.evaluation()));}
 @Operation(summary="Update a ticket")
 @ApiResponse(responseCode="200",description="The ticket",content=@Content(schema=@Schema(implementation=ApiSchemas.Ticket.class)))
 @PostMapping("/api/admin/tickets/{id}/status") Map<String,Object> update(@PathVariable String id,@RequestBody @Schema(implementation=ApiSchemas.TicketUpdate.class) Map<String,Object> body,HttpServletRequest req){var a=Actor.from(req);a.require("admin");String status=Json.text(body,"status"),note=Json.text(body,"note");ApiException.require(Set.of("OPEN","IN_PROGRESS","RESOLVED").contains(status)&&note.length()<=2000,400,"INVALID_INPUT","Invalid ticket update.");return tx.execute(s->{var ticket=tools.db.one("SELECT * FROM tickets WHERE id=?::uuid AND evaluation=? FOR UPDATE",Json.id(id).toString(),a.evaluation());tools.db.update("UPDATE tickets SET status=?,resolution=?,updated_at=now() WHERE id=?::uuid",status,note,id);tools.db.update("INSERT INTO ticket_audit(id,ticket_id,actor_id,status,note) VALUES (?::uuid,?::uuid,?::uuid,?,?)",UUID.randomUUID().toString(),id,a.id(),status,note);ticket.put("status",status);ticket.put("resolution",note);return ticket;});}
}
