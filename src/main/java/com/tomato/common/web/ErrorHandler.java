package com.tomato.common.web;

import com.tomato.common.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.web.bind.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class ErrorHandler {
    public static Map<String, Object> body(String code, String message, String requestId) {
        return body(code, message, null, requestId);
    }

    /** The error format of the API. */
    public static Map<String, Object> body(String code, String message, String field, String requestId) {
        return Json.map(
                "error",
                Json.map(
                        "code",
                        code,
                        "message",
                        message,
                        "details",
                        field == null ? Map.of() : Map.of("field", field),
                        "request_id",
                        requestId));
    }

    /** The error of a request that was refused before it reached a controller. */
    static ResponseEntity<Map<String, Object>> refused(int status) {
        var reason = HttpStatus.valueOf(status);
        return ResponseEntity.status(reason)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body(
                        reason.name(),
                        reason.getReasonPhrase() + ".",
                        UUID.randomUUID().toString()));
    }

    private static ResponseEntity<?> invalid(String field, String message, HttpServletRequest r) {
        return ResponseEntity.badRequest()
                .body(body("INVALID_INPUT", message, field, (String) r.getAttribute("request_id")));
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<?> expected(ApiException e, HttpServletRequest r) {
        return ResponseEntity.status(e.status)
                .body(body(e.code, e.getMessage(), e.field, (String) r.getAttribute("request_id")));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<?> header(MissingRequestHeaderException e, HttpServletRequest r) {
        return invalid(e.getHeaderName(), e.getHeaderName() + " header is required.", r);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<?> parameter(MissingServletRequestParameterException e, HttpServletRequest r) {
        return invalid(e.getParameterName(), e.getParameterName() + " is required.", r);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<?> mismatch(MethodArgumentTypeMismatchException e, HttpServletRequest r) {
        return invalid(e.getName(), e.getName() + " has the wrong type.", r);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<?> unreadable(Exception e, HttpServletRequest r) {
        for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause())
            if (cause instanceof ApiException refused) return expected(refused, r);
        return invalid(null, "Request body must be a valid JSON object.", r);
    }

    @ExceptionHandler(RequestRejectedException.class)
    ResponseEntity<?> rejected(Exception e, HttpServletRequest r) {
        return invalid(null, "A header contains a character that is not allowed.", r);
    }

    @ExceptionHandler(EmptyResultDataAccessException.class)
    ResponseEntity<?> missing(Exception e, HttpServletRequest r) {
        return ResponseEntity.status(404)
                .body(body("NOT_FOUND", "Resource not found.", (String) r.getAttribute("request_id")));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<?> route(Exception e, HttpServletRequest r) {
        return ResponseEntity.status(404)
                .body(body("NOT_FOUND", "Endpoint not found.", (String) r.getAttribute("request_id")));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<?> conflict(Exception e, HttpServletRequest r) {
        return ResponseEntity.status(409).body(body("CONFLICT", "The operation conflicts with existing data.", (String)
                r.getAttribute("request_id")));
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    ResponseEntity<?> method(Exception e, HttpServletRequest r) {
        return ResponseEntity.status(405).body(body("METHOD_NOT_ALLOWED", "HTTP method is not supported.", (String)
                r.getAttribute("request_id")));
    }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotAcceptableException.class)
    ResponseEntity<?> unacceptable() {
        return refused(406);
    }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    ResponseEntity<?> media(Exception e, HttpServletRequest r) {
        return ResponseEntity.status(415).body(body("UNSUPPORTED_MEDIA_TYPE", "Unsupported content type.", (String)
                r.getAttribute("request_id")));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> unexpected(Exception e, HttpServletRequest r) {
        LoggerFactory.getLogger(ErrorHandler.class)
                .error(
                        "Request failed [{}]: {}",
                        r.getAttribute("request_id"),
                        e.getClass().getName());
        return ResponseEntity.status(503)
                .body(body("SERVICE_UNAVAILABLE", "The service could not complete this request. Retry later.", (String)
                        r.getAttribute("request_id")));
    }
}
