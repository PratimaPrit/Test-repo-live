package com.tomato.common.web;

import com.tomato.common.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.slf4j.*;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.*;
import org.springframework.web.bind.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class ErrorHandler {
    private static final Logger log = LoggerFactory.getLogger(ErrorHandler.class);

    /** The error of a request that was refused before it reached a controller. */
    static ResponseEntity<ErrorResponse> refused(int status) {
        var reason = HttpStatus.valueOf(status);
        return ResponseEntity.status(reason)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ErrorResponse.of(
                        reason.name(),
                        reason.getReasonPhrase() + ".",
                        UUID.randomUUID().toString()));
    }

    private static String requestId(HttpServletRequest r) {
        return (String) r.getAttribute("request_id");
    }

    private static ResponseEntity<ErrorResponse> answer(
            HttpStatus status, String code, String message, HttpServletRequest r) {
        return ResponseEntity.status(status).body(ErrorResponse.of(code, message, requestId(r)));
    }

    @ExceptionHandler
    ResponseEntity<ErrorResponse> expected(ApiException e, HttpServletRequest r) {
        return ResponseEntity.status(e.status).body(ErrorResponse.of(e, requestId(r)));
    }

    @ExceptionHandler
    ResponseEntity<ErrorResponse> header(MissingRequestHeaderException e, HttpServletRequest r) {
        String header = e.getHeaderName();
        return expected(ApiException.invalid(header, "INVALID_INPUT", header + " header is required."), r);
    }

    /** Nothing has an ID that can't be read. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> unknownId(HttpServletRequest r) {
        return missing(r);
    }

    @ExceptionHandler
    ResponseEntity<ErrorResponse> unreadable(HttpMessageNotReadableException e, HttpServletRequest r) {
        for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof ApiException refused) return expected(refused, r);
            var refusal = Json.refusal(cause);
            if (refusal.isPresent()) return expected(refusal.get(), r);
        }
        return answer(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "Request body must be a valid JSON object.", r);
    }

    @ExceptionHandler(RequestRejectedException.class)
    ResponseEntity<ErrorResponse> rejected(HttpServletRequest r) {
        return answer(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "A header contains a character that is not allowed.", r);
    }

    @ExceptionHandler(EmptyResultDataAccessException.class)
    ResponseEntity<ErrorResponse> missing(HttpServletRequest r) {
        return answer(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found.", r);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ErrorResponse> route(HttpServletRequest r) {
        return answer(HttpStatus.NOT_FOUND, "NOT_FOUND", "Endpoint not found.", r);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ErrorResponse> conflict(HttpServletRequest r) {
        return answer(HttpStatus.CONFLICT, "CONFLICT", "The operation conflicts with existing data.", r);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorResponse> method(HttpServletRequest r) {
        return answer(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "HTTP method is not supported.", r);
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    ResponseEntity<ErrorResponse> unacceptable() {
        return refused(406);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ErrorResponse> media(HttpServletRequest r) {
        return answer(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "Unsupported content type.", r);
    }

    /** PostgreSQL or Redis can't be reached. The same request may work in a moment. */
    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ErrorResponse> outage(Exception e, HttpServletRequest r) {
        log.warn("Request failed [{}], storage unavailable: {}", requestId(r), e.toString());
        return answer(
                HttpStatus.SERVICE_UNAVAILABLE,
                "SERVICE_UNAVAILABLE",
                "The service could not complete this request. Retry later.",
                r);
    }

    /** A mistake in our code, which includes queries the database can't run. The details go to the log only. */
    @ExceptionHandler({
        Exception.class,
        InvalidDataAccessApiUsageException.class,
        InvalidDataAccessResourceUsageException.class
    })
    ResponseEntity<ErrorResponse> bug(Exception e, HttpServletRequest r) {
        log.error("Request failed [{}]", requestId(r), e);
        return answer(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "Something went wrong on our side. Quote the request_id if you report it.",
                r);
    }
}
