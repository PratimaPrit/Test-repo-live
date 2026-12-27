package com.tomato.common;

public class ApiException extends RuntimeException {
    public final int status;
    public final String code;
    /** The request field or header at fault, if there is one. */
    public final String field;

    public ApiException(int status, String code, String message) {
        this(status, code, message, null);
    }

    private ApiException(int status, String code, String message, String field) {
        super(message);
        this.status = status;
        this.code = code;
        this.field = field;
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(409, code, message);
    }

    public static ApiException notFound() {
        return new ApiException(404, "NOT_FOUND", "Resource not found.");
    }

    public static ApiException invalid(String field, String code, String message) {
        return new ApiException(400, code, message, field);
    }

    public static void require(boolean ok, int status, String code, String message) {
        if (!ok) throw new ApiException(status, code, message);
    }
}
