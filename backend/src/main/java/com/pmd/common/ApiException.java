package com.pmd.common;

import org.springframework.http.HttpStatus;

/**
 * An error the browser should see as a clean JSON message, for example
 * {@code {"error":"NAME_TAKEN","message":"Something named \"Docs\" already exists in this folder"}}.
 * {@link GlobalExceptionHandler} turns it into the HTTP response.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    /** 400: the request itself is invalid (bad name, missing field, ...). */
    public static ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    /** 401: nobody is logged in. */
    public static ApiException unauthorized(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "NOT_LOGGED_IN", message);
    }

    /** 403: a project member without the needed role (viewer trying to write). */
    public static ApiException forbidden(String message) {
        return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }

    /** 404: doesn't exist, or the user isn't a member (we don't reveal which). */
    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }

    /** 409: valid request that clashes with the current state (name taken, bad move, ...). */
    public static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }

    /** 413: upload bigger than the limit. */
    public static ApiException tooLarge(String message) {
        return new ApiException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE", message);
    }

    /** 415: file type not on the allowed list (TC-07: "Non supported file type"). */
    public static ApiException unsupportedType(String message) {
        return new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_TYPE", message);
    }

    /** 423: the file belongs to a task someone else has In Progress (read-only rule). */
    public static ApiException locked(String message) {
        return new ApiException(HttpStatus.LOCKED, "FILE_LOCKED", message);
    }
}
