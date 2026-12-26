package com.processVisualisation.virtualKitchen.common.web;

import com.mongodb.MongoSocketException;
import com.mongodb.MongoTimeoutException;
import com.processVisualisation.virtualKitchen.common.logging.FailureLogger;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Global exception handler for all REST controllers ({@code @RestControllerAdvice}).
 * Centralizes translation of both framework exceptions (Mongo duplicate keys,
 * bean-validation failures, rejected arguments, unreadable bodies) and this application's own
 * {@link ApiException}s into a consistent {@link ErrorResponse} JSON body with
 * an appropriate HTTP status and {@link ErrorCode}. Feature exceptions carry their own status, so
 * this class needs no knowledge of individual features.
 * <p>
 * Messages sent to clients are always ones this application wrote for users: exception internals, provider
 * errors and stack traces stay in the log.
 * <p>
 * This is also the one place a failed synchronous request is logged, once: client errors (400/404) at INFO,
 * rejected requests (403/409/422/429, auth) at WARN, AI/provider failures at ERROR without a stack (the type
 * and message say what happened, and the AI client has already logged the call), and anything unexpected at
 * ERROR with the full stack trace. The request ID comes from the MDC.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    static final String VALIDATION_FALLBACK = "Some of the information sent isn't valid. Please check it and try again.";
    static final String UNREADABLE_BODY = "We couldn't read that request. Please refresh the page and try again.";
    static final String NOT_FOUND = "We couldn't find what you were looking for.";
    static final String INVALID_PARAMETER = "Part of that request isn't valid. Please check the link and try again.";
    static final String DATABASE_UNAVAILABLE = "We can't reach our database right now. Please try again in a moment.";
    /** Seconds a client should wait before trying again while the database is unreachable. */
    private static final String DATABASE_RETRY_AFTER = "5";

    /**
     * Catches a MongoDB unique-index violation and reports it as a conflict.
     *
     * @param ex the duplicate-key exception thrown by the Mongo driver
     * @return an {@link ErrorResponse} with a generic "duplicate entry" message, at HTTP 409 Conflict
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ErrorResponse> handleDuplicateKey(DuplicateKeyException ex) {
        // No message: a duplicate-key error quotes the duplicated value (e.g. a user's email).
        log.warn("event=request_rejected status=409 {} errorType={}", route(), ex.getClass().getSimpleName());
        return respond(HttpStatus.CONFLICT, "Conflict", "This record already exists.", ErrorCode.CONFLICT);
    }

    /**
     * The database can't be reached, is electing a new primary, or took too long. Nothing is wrong with the request,
     * so it is a 503 with a wait instead of a generic 500: the editor keeps the changes and tries again by itself.
     */
    @ExceptionHandler({DataAccessResourceFailureException.class, TransientDataAccessException.class,
            MongoTimeoutException.class, MongoSocketException.class})
    public ResponseEntity<ErrorResponse> handleDatabaseUnavailable(Exception ex) {
        // One line, no stack: during an outage every request ends here. The driver's message names servers, so it stays out.
        log.error("event=request_failed status=503 {} reason=database_unavailable errorType={}", route(),
                ex.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, DATABASE_RETRY_AFTER)
                .body(ErrorResponse.of(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", DATABASE_UNAVAILABLE,
                        ErrorCode.SERVICE_UNAVAILABLE));
    }

    /**
     * Catches bean-validation failures on {@code @Valid} request bodies (field or class-level constraints) and
     * reports every error's message (which the DTO's annotations wrote for users), so a form with several mistakes
     * learns about all of them at once.
     *
     * @param ex the validation exception raised by Spring's method argument binding
     * @return an {@link ErrorResponse} with all validation messages, at HTTP 400 Bad Request
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        logClientError(ex);
        return respond(HttpStatus.BAD_REQUEST, "Validation Failed", bindingMessages(ex), ErrorCode.VALIDATION_FAILED);
    }

    /** Request parameters bound to an object ({@code @ModelAttribute}) that failed binding or validation. */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ErrorResponse> handleBind(BindException ex) {
        logClientError(ex);
        return respond(HttpStatus.BAD_REQUEST, "Validation Failed", bindingMessages(ex), ErrorCode.VALIDATION_FAILED);
    }

    /**
     * Catches constraint failures on controller method parameters ({@code @RequestParam}, path variables,
     * {@code @Valid} lists).
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponse> handleMethodValidation(HandlerMethodValidationException ex) {
        logClientError(ex);
        String msg = joinMessages(ex.getAllErrors().stream().map(MessageSourceResolvable::getDefaultMessage));
        return respond(HttpStatus.BAD_REQUEST, "Validation Failed", msg, ErrorCode.VALIDATION_FAILED);
    }

    /** Catches constraint failures raised by programmatic or service-level ({@code @Validated}) validation. */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraintViolation(ConstraintViolationException ex) {
        logClientError(ex);
        String msg = joinMessages(ex.getConstraintViolations().stream()
                .sorted(Comparator.comparing(v -> String.valueOf(v.getPropertyPath())))
                .map(v -> v.getMessage()));
        return respond(HttpStatus.BAD_REQUEST, "Validation Failed", msg, ErrorCode.VALIDATION_FAILED);
    }

    /**
     * A path variable or request parameter of the wrong type, e.g. {@code /recipes/abc} where an id is a number.
     * The exception's message names the Java type and value, so the client gets a generic one.
     */
    @ExceptionHandler(TypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(TypeMismatchException ex) {
        logClientError(ex);
        return respond(HttpStatus.BAD_REQUEST, "Bad Request", INVALID_PARAMETER, ErrorCode.BAD_REQUEST);
    }

    /** A required request parameter, header or cookie is missing ({@code @RequestParam} without a value, ...). */
    @ExceptionHandler(ServletRequestBindingException.class)
    public ResponseEntity<ErrorResponse> handleRequestBinding(ServletRequestBindingException ex) throws Exception {
        if (!ex.getStatusCode().is4xxClientError()) {
            // e.g. MissingPathVariableException: a mapping bug on our side, not the caller's mistake.
            return handleUnexpected(new IllegalStateException(ex.getMessage(), ex));
        }
        logClientError(ex);
        return respond(HttpStatus.BAD_REQUEST, "Bad Request", INVALID_PARAMETER, ErrorCode.BAD_REQUEST);
    }

    /** Malformed JSON, a wrong type in a field, or an empty body where one is required. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadable(HttpMessageNotReadableException ex) {
        // The JSON reader wraps the size filter's IOException; that one is a 413, not a malformed body.
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof RequestSizeLimitFilter.PayloadTooLargeException tooLarge) {
                return handlePayloadTooLarge(tooLarge);
            }
        }
        logClientError(ex);
        return respond(HttpStatus.BAD_REQUEST, "Bad Request", UNREADABLE_BODY, ErrorCode.BAD_REQUEST);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaType(HttpMediaTypeNotSupportedException ex) {
        logClientError(ex);
        return respond(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported Media Type",
                "This kind of request isn't supported.", ErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    /** An uploaded file over {@code spring.servlet.multipart.max-file-size}. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleUploadTooLarge(MaxUploadSizeExceededException ex) {
        logClientError(ex);
        return respond(HttpStatus.CONTENT_TOO_LARGE, "Payload Too Large", "That file is too large.",
                ErrorCode.PAYLOAD_TOO_LARGE);
    }

    /** A multipart request without a part the endpoint needs. */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ErrorResponse> handleMissingPart(MissingServletRequestPartException ex) {
        logClientError(ex);
        return respond(HttpStatus.BAD_REQUEST, "Bad Request", UNREADABLE_BODY, ErrorCode.BAD_REQUEST);
    }

    /** A request body over the size limit, detected while it was being read (see {@link RequestSizeLimitFilter}). */
    @ExceptionHandler(RequestSizeLimitFilter.PayloadTooLargeException.class)
    public ResponseEntity<ErrorResponse> handlePayloadTooLarge(RequestSizeLimitFilter.PayloadTooLargeException ex) {
        logClientError(ex);
        return respond(HttpStatus.CONTENT_TOO_LARGE, "Payload Too Large", RequestSizeLimitFilter.MESSAGE,
                ErrorCode.PAYLOAD_TOO_LARGE);
    }

    /**
     * Answers any of the application's own {@link ApiException}s with the status, error title, code and client
     * message the exception carries, logged at the level its {@link ApiException.Outcome} calls for.
     *
     * @param ex the application exception
     * @return an {@link ErrorResponse} with {@code ex}'s client message, sent with {@code ex.getStatus()}
     */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException ex) {
        switch (ex.getOutcome()) {
            case CLIENT_ERROR -> logClientError(ex);
            case REJECTED -> logRejected(ex);
            case UPSTREAM_FAILURE -> logUpstreamFailure(ex);
        }
        return respond(ex.getStatus(), ex.getError(), ex.getClientMessage(), ex.getCode());
    }

    /**
     * Catches a lookup that found no matching entity (e.g. an unknown recipe or process id). The exception's
     * message names internal ids, so it is logged, and the client gets a generic message.
     *
     * @param ex the not-found exception
     * @return an {@link ErrorResponse} with a generic message, at HTTP 404 Not Found
     */
    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(NoSuchElementException ex) {
        logClientError(ex);
        return respond(HttpStatus.NOT_FOUND, "Not Found", NOT_FOUND, ErrorCode.NOT_FOUND);
    }

    /**
     * Catches an argument a service rejected as invalid (an unknown id in a request body, a negative quantity,
     * ...). Services throw {@link IllegalArgumentException} with messages written for users, so they are the
     * caller's mistake rather than a server failure.
     *
     * @param ex the rejected-argument exception
     * @return an {@link ErrorResponse} with {@code ex}'s message, at HTTP 400 Bad Request
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgument(IllegalArgumentException ex) {
        logClientError(ex);
        return respond(HttpStatus.BAD_REQUEST, HttpStatus.BAD_REQUEST.getReasonPhrase(),
                ex.getMessage() != null ? ex.getMessage() : VALIDATION_FALLBACK, ErrorCode.VALIDATION_FAILED);
    }

    /**
     * Last-resort handler for anything not mapped above. Exceptions Spring MVC or Spring Security already know
     * how to answer (unknown path, wrong method, {@code @ResponseStatus} types, ...) are
     * rethrown untouched, which hands them back to Spring's default resolvers so their usual 4xx statuses are
     * kept. Everything else is a bug: logged with its stack trace and answered with a generic 500 that does not
     * leak the exception message.
     *
     * @param ex the unhandled exception
     * @return an {@link ErrorResponse} with a generic message, at HTTP 500 Internal Server Error
     * @throws Exception {@code ex} itself, when it is a framework exception with its own status mapping
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex) throws Exception {
        if (isHandledByFramework(ex)) {
            log.debug("event=request_rejected {} errorType={} error=\"{}\"", route(), ex.getClass().getSimpleName(), FailureLogger.oneLine(ex.getMessage()));
            throw ex;
        }
        log.error("event=request_failed status=500 {} errorType={}", route(), ex.getClass().getSimpleName(), ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                "Something went wrong on our side. Please try again.", ErrorCode.INTERNAL);
    }

    /**
     * Every message of a failed binding: field errors first (by field name, so the order is stable), then
     * class-level (e.g. {@code @AssertTrue}) errors, which a request can have on their own.
     */
    private static String bindingMessages(BindException ex) {
        return joinMessages(Stream.concat(
                ex.getBindingResult().getFieldErrors().stream()
                        .sorted(Comparator.comparing(org.springframework.validation.FieldError::getField)),
                ex.getBindingResult().getGlobalErrors().stream())
                .map(DefaultMessageSourceResolvable::getDefaultMessage));
    }

    /**
     * Distinct user-facing messages as one readable text: "Email is required. Password is required." Each ends with
     * a full stop so they read as sentences; a single message is returned as written.
     */
    static String joinMessages(Stream<String> messages) {
        List<String> distinct = messages.filter(Objects::nonNull).map(String::trim).filter(m -> !m.isEmpty())
                .distinct().toList();
        if (distinct.isEmpty()) {
            return VALIDATION_FALLBACK;
        }
        if (distinct.size() == 1) {
            return distinct.get(0);
        }
        return distinct.stream()
                .map(m -> m.endsWith(".") || m.endsWith("!") || m.endsWith("?") ? m : m + ".")
                .collect(Collectors.joining(" "));
    }

    private static ResponseEntity<ErrorResponse> respond(HttpStatus status, String error, String message, ErrorCode code) {
        return new ResponseEntity<>(ErrorResponse.of(status, error, message, code), status);
    }

    private static boolean isHandledByFramework(Exception ex) {
        return ex instanceof org.springframework.web.ErrorResponse
                || ex instanceof jakarta.servlet.ServletException
                || ex instanceof TypeMismatchException
                || ex instanceof HttpMessageNotWritableException
                || ex instanceof BindException
                || ex instanceof AccessDeniedException
                || ex instanceof AuthenticationException
                || AnnotatedElementUtils.hasAnnotation(ex.getClass(), ResponseStatus.class);
    }

    /**
     * 400/404: the caller's mistake; INFO, so the operation log still says why a request did nothing. Only safe
     * detail is logged: validation errors list the offending field names (their messages echo the rejected values,
     * which can be personal data), lookups give their message (ids), and anything else just its type.
     */
    private static void logClientError(Exception ex) {
        String detail;
        if (ex instanceof BindException invalid) { // MethodArgumentNotValidException included
            detail = "fields=" + invalid.getBindingResult().getFieldErrors().stream()
                    .map(org.springframework.validation.FieldError::getField).distinct().toList();
        } else if (ex instanceof NoSuchElementException) {
            detail = "error=\"" + FailureLogger.oneLine(ex.getMessage()) + "\"";
        } else {
            detail = "";
        }
        log.info("event=request_rejected {} errorType={} {}", route(), ex.getClass().getSimpleName(), detail);
    }

    /** Handled, expected-but-unwanted outcomes: forbidden, conflict, invalid AI output, capacity. */
    private static void logRejected(Exception ex) {
        log.warn("event=request_rejected {} errorType={} error=\"{}\"", route(), ex.getClass().getSimpleName(),
                FailureLogger.oneLine(ex.getMessage()));
    }

    /** A dependency (AI provider, model routing) failed; needs attention but the stack adds nothing. */
    private static void logUpstreamFailure(Exception ex) {
        log.error("event=request_failed {} errorType={} error=\"{}\"", route(), ex.getClass().getSimpleName(),
                FailureLogger.oneLine(ex.getMessage()));
    }

    /** {@code method=.. path=..} of the request being handled, so a rejection says which call it was. */
    private static String route() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return "method=" + request.getMethod() + " path=" + request.getRequestURI();
        }
        return "method=- path=-";
    }
}
