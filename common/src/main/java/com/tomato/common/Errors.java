package com.tomato.common;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.dao.*;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import java.util.Map;

@RestControllerAdvice
public class Errors {
    public static Map<String,Object> body(String code,String message,String requestId) { return body(code,message,null,requestId); }
    /** The one error format. {@code details.field} names the field or header at fault, if there is one. */
    public static Map<String,Object> body(String code,String message,String field,String requestId) {
        return Json.map("error",Json.map("code",code,"message",message,"details",field==null?Map.of():Map.of("field",field),"request_id",requestId));
    }
    private static ResponseEntity<?> invalid(String field,String message,HttpServletRequest r) { return ResponseEntity.badRequest().body(body("INVALID_INPUT",message,field,(String)r.getAttribute("request_id"))); }
    @ExceptionHandler(ApiException.class) ResponseEntity<?> expected(ApiException e,HttpServletRequest r) { return ResponseEntity.status(e.status).body(body(e.code,e.getMessage(),e.field,(String)r.getAttribute("request_id"))); }
    @ExceptionHandler(MissingRequestHeaderException.class) ResponseEntity<?> header(MissingRequestHeaderException e,HttpServletRequest r) { return invalid(e.getHeaderName(),e.getHeaderName()+" header is required.",r); }
    @ExceptionHandler(MissingServletRequestParameterException.class) ResponseEntity<?> parameter(MissingServletRequestParameterException e,HttpServletRequest r) { return invalid(e.getParameterName(),e.getParameterName()+" is required.",r); }
    @ExceptionHandler(MethodArgumentTypeMismatchException.class) ResponseEntity<?> mismatch(MethodArgumentTypeMismatchException e,HttpServletRequest r) { return invalid(e.getName(),e.getName()+" has the wrong type.",r); }
    @ExceptionHandler(HttpMessageNotReadableException.class) ResponseEntity<?> unreadable(Exception e,HttpServletRequest r) { return invalid(null,"Request body must be a valid JSON object.",r); }
    @ExceptionHandler(EmptyResultDataAccessException.class) ResponseEntity<?> missing(Exception e,HttpServletRequest r) { return ResponseEntity.status(404).body(body("NOT_FOUND","Resource not found.",(String)r.getAttribute("request_id"))); }
    @ExceptionHandler(NoResourceFoundException.class) ResponseEntity<?> route(Exception e,HttpServletRequest r) { return ResponseEntity.status(404).body(body("NOT_FOUND","Endpoint not found.",(String)r.getAttribute("request_id"))); }
    @ExceptionHandler(DataIntegrityViolationException.class) ResponseEntity<?> conflict(Exception e,HttpServletRequest r) { return ResponseEntity.status(409).body(body("CONFLICT","The operation conflicts with existing data.",(String)r.getAttribute("request_id"))); }
    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    ResponseEntity<?> method(Exception e,HttpServletRequest r){return ResponseEntity.status(405).body(body("METHOD_NOT_ALLOWED","HTTP method is not supported.",(String)r.getAttribute("request_id")));}
    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    ResponseEntity<?> media(Exception e,HttpServletRequest r){return ResponseEntity.status(415).body(body("UNSUPPORTED_MEDIA_TYPE","Unsupported content type.",(String)r.getAttribute("request_id")));}
    @ExceptionHandler(Exception.class) ResponseEntity<?> unexpected(Exception e,HttpServletRequest r) {
        LoggerFactory.getLogger(Errors.class).error("Request failed [{}]: {}",r.getAttribute("request_id"),e.getClass().getName());
        return ResponseEntity.status(503).body(body("SERVICE_UNAVAILABLE","The service could not complete this request. Retry later.",(String)r.getAttribute("request_id")));
    }
}
