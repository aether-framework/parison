/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.server.common.web;

import java.io.Serial;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.http.HttpStatus;

/**
 * A request the server refuses, with the HTTP status and a sentence that tells the client what to change.
 *
 * <p>The message is sent to the client as the problem's detail, so it must never contain internals such as stack
 * traces or SQL; it names the resource and the rule it breaks. A refusal of the document protocol also carries a
 * {@link ProblemType}, which becomes the problem's {@code type}, so clients can react to it without reading the
 * sentence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ApiProblemHandler
 */
public final class ApiException extends RuntimeException {

    /**
     * The serialization version of the exception.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The members every problem document has, which {@link #with(String, Object)} must not replace.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> STANDARD = Set.of("type", "title", "status", "detail", "instance");

    /**
     * The HTTP status of the response.
     */
    @NotNull
    private final HttpStatus status;

    /**
     * The typed problem, or {@code null} for a refusal that its status describes alone.
     */
    @Nullable
    private final ProblemType type;

    /**
     * How long the client has to wait before it tries again, or {@code null}; set only by the factory that creates
     * the exception, before it is thrown.
     */
    @Nullable
    private transient Duration retryAfter;

    /**
     * The extension members of the problem document, in the order they were added; empty for none.
     */
    @NotNull
    private final transient Map<String, Object> properties = new LinkedHashMap<>();

    /**
     * Creates an untyped exception.
     *
     * @param status the HTTP status of the response
     * @param detail the sentence sent to the client
     * @throws NullPointerException if an argument is {@code null}
     */
    private ApiException(@NotNull final HttpStatus status, @NotNull final String detail) {
        this(status, null, detail);
    }

    /**
     * Creates the exception.
     *
     * @param status the HTTP status of the response
     * @param type   the typed problem, or {@code null}
     * @param detail the sentence sent to the client
     * @throws NullPointerException if {@code status} or {@code detail} is {@code null}
     */
    private ApiException(@NotNull final HttpStatus status,
                         @Nullable final ProblemType type,
                         @NotNull final String detail) {
        super(Objects.requireNonNull(detail, "detail"));
        this.status = Objects.requireNonNull(status, "status");
        this.type = type;
    }

    /**
     * Returns an exception for a request without valid credentials: {@code 401 Unauthorized}.
     *
     * @param detail what is missing, for example {@code Log in first}
     * @return the exception
     */
    @NotNull
    public static ApiException unauthorized(@NotNull final String detail) {
        return new ApiException(HttpStatus.UNAUTHORIZED, detail);
    }

    /**
     * Returns an exception for a request the user is not allowed to make: {@code 403 Forbidden}.
     *
     * @param detail what is not allowed and who may do it
     * @return the exception
     */
    @NotNull
    public static ApiException forbidden(@NotNull final String detail) {
        return new ApiException(HttpStatus.FORBIDDEN, detail);
    }

    /**
     * Returns an exception for a request that is not allowed until the client does something first, with the type
     * that says what: {@code 403 Forbidden}.
     *
     * @param type   what the client has to do first
     * @param detail what is not allowed yet and why
     * @return the exception
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    public static ApiException forbidden(@NotNull final ProblemType type, @NotNull final String detail) {
        return new ApiException(HttpStatus.FORBIDDEN, Objects.requireNonNull(type, "type"), detail);
    }

    /**
     * Returns an exception for a resource that does not exist: {@code 404 Not Found}.
     *
     * @param detail what was not found, for example {@code Project 0193... does not exist}
     * @return the exception
     */
    @NotNull
    public static ApiException notFound(@NotNull final String detail) {
        return new ApiException(HttpStatus.NOT_FOUND, detail);
    }

    /**
     * Returns an exception for a missing resource the client must tell apart from others: {@code 404 Not Found} with
     * a problem {@code type}.
     *
     * @param type   what kind of resource is missing
     * @param detail what was not found
     * @return the exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ApiException notFound(@NotNull final ProblemType type, @NotNull final String detail) {
        return new ApiException(HttpStatus.NOT_FOUND, Objects.requireNonNull(type, "type"), detail);
    }

    /**
     * Returns an exception for a request that conflicts with the current state: {@code 409 Conflict}.
     *
     * @param detail the conflict and how to resolve it
     * @return the exception
     */
    @NotNull
    public static ApiException conflict(@NotNull final String detail) {
        return new ApiException(HttpStatus.CONFLICT, detail);
    }

    /**
     * Returns an exception for a request that conflicts with the current state in a way the client must tell apart:
     * {@code 409 Conflict} with a problem {@code type}.
     *
     * @param type   the kind of conflict
     * @param detail the conflict and how to resolve it
     * @return the exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ApiException conflict(@NotNull final ProblemType type, @NotNull final String detail) {
        return new ApiException(HttpStatus.CONFLICT, Objects.requireNonNull(type, "type"), detail);
    }

    /**
     * Returns an exception for a request that cannot be followed as sent, such as a missing or invalid token:
     * {@code 400 Bad Request}.
     *
     * @param detail what is wrong with the request
     * @return the exception
     */
    @NotNull
    public static ApiException badRequest(@NotNull final String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, detail);
    }

    /**
     * Returns an exception for a well-formed request with invalid content: {@code 422 Unprocessable Content}.
     *
     * @param detail the rule the content breaks
     * @return the exception
     */
    @NotNull
    public static ApiException invalid(@NotNull final String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, detail);
    }

    /**
     * Returns an exception for a well-formed request with invalid content, with a problem type that tells clients the
     * reason: {@code 422 Unprocessable Content}.
     *
     * @param type   the problem type
     * @param detail the rule the content breaks
     * @return the exception
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public static ApiException invalid(@NotNull final ProblemType type, @NotNull final String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, Objects.requireNonNull(type, "type"), detail);
    }

    /**
     * Returns an exception for a request body above a limit: {@code 413 Content Too Large}.
     *
     * @param detail the limit and what exceeded it
     * @return the exception
     */
    @NotNull
    public static ApiException tooLarge(@NotNull final String detail) {
        return new ApiException(HttpStatus.CONTENT_TOO_LARGE, detail);
    }

    /**
     * Returns an exception for content above a limit, with a problem type that tells clients which limit:
     * {@code 413 Content Too Large}.
     *
     * @param type   the problem type
     * @param detail the limit and what exceeded it
     * @return the exception
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public static ApiException tooLarge(@NotNull final ProblemType type, @NotNull final String detail) {
        return new ApiException(HttpStatus.CONTENT_TOO_LARGE, Objects.requireNonNull(type, "type"), detail);
    }

    /**
     * Returns an exception for something that existed and no longer works, such as a used or expired link:
     * {@code 410 Gone}.
     *
     * @param detail why it no longer works and what to do instead
     * @return the exception
     */
    @NotNull
    public static ApiException gone(@NotNull final String detail) {
        return new ApiException(HttpStatus.GONE, detail);
    }

    /**
     * Returns an exception for something that existed and no longer works in a way the client must tell apart, such
     * as a used or an expired link: {@code 410 Gone} with a problem {@code type}.
     *
     * @param type   why it no longer works
     * @param detail why it no longer works and what to do instead
     * @return the exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ApiException gone(@NotNull final ProblemType type, @NotNull final String detail) {
        return new ApiException(HttpStatus.GONE, Objects.requireNonNull(type, "type"), detail);
    }

    /**
     * Returns an exception for a request that has to name a precondition and named none: {@code 428 Precondition
     * Required} (RFC 6585).
     *
     * @param detail which header is missing and how to get its value
     * @return the exception
     */
    @NotNull
    public static ApiException preconditionRequired(@NotNull final String detail) {
        return new ApiException(HttpStatus.PRECONDITION_REQUIRED, detail);
    }

    /**
     * Returns an exception for a request whose precondition does not hold: {@code 412 Precondition Failed}.
     *
     * @param detail which precondition failed and how to repair it
     * @return the exception
     */
    @NotNull
    public static ApiException preconditionFailed(@NotNull final String detail) {
        return new ApiException(HttpStatus.PRECONDITION_FAILED, detail);
    }

    /**
     * Returns an exception for a server Parison depends on that refused or could not be reached, such as the email
     * server: {@code 502 Bad Gateway}.
     *
     * @param detail what failed, with the other server's answer where it helps, and what to check
     * @return the exception
     */
    @NotNull
    public static ApiException badGateway(@NotNull final String detail) {
        return new ApiException(HttpStatus.BAD_GATEWAY, detail);
    }

    /**
     * Returns an exception for a client that has as many requests or streams of one kind open as allowed:
     * {@code 429 Too Many Requests}.
     *
     * @param detail the limit that was reached and when to try again
     * @return the exception
     */
    @NotNull
    public static ApiException tooManyRequests(@NotNull final String detail) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, detail);
    }

    /**
     * Returns an exception for a client that has to wait before it tries again: {@code 429 Too Many Requests} with a
     * {@code Retry-After} header.
     *
     * @param detail     what was refused and when to try again, in words
     * @param retryAfter how long to wait; sent in whole seconds, rounded up, at least one
     * @return the exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ApiException tooManyRequests(@NotNull final String detail, @NotNull final Duration retryAfter) {
        final ApiException exception = new ApiException(HttpStatus.TOO_MANY_REQUESTS, detail);
        exception.retryAfter = Objects.requireNonNull(retryAfter, "retryAfter");
        return exception;
    }

    /**
     * Returns an exception for work the server cannot take on right now because it is busy: {@code 503 Service
     * Unavailable} with a {@code Retry-After} header.
     *
     * @param detail     what was refused and when to try again, in words
     * @param retryAfter how long to wait; sent in whole seconds, rounded up, at least one
     * @return the exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ApiException unavailable(@NotNull final String detail, @NotNull final Duration retryAfter) {
        final ApiException exception = new ApiException(HttpStatus.SERVICE_UNAVAILABLE, detail);
        exception.retryAfter = Objects.requireNonNull(retryAfter, "retryAfter");
        return exception;
    }

    /**
     * Adds an extension member to the problem document, beside {@code type}, {@code title} and {@code detail}, for
     * clients that act on the refusal or say it in their own words (RFC 9457, section 3.2).
     *
     * @param name  the member's name; not one of the standard members
     * @param value the value, serialized as JSON
     * @return this exception
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is a standard member
     * @since 0.1.0
     */
    @NotNull
    public ApiException with(@NotNull final String name, @NotNull final Object value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        if (STANDARD.contains(name)) {
            throw new IllegalArgumentException("The member " + name + " is a standard member of a problem document");
        }
        this.properties.put(name, value);
        return this;
    }

    /**
     * Returns the extension members of the problem document.
     *
     * @return the members by name, in the order they were added; empty for none
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    public Map<String, Object> properties() {
        return Collections.unmodifiableMap(this.properties);
    }

    /**
     * Returns how long the client has to wait before it tries again.
     *
     * @return the wait, or {@code null} if the refusal names none
     */
    @Nullable
    public Duration retryAfter() {
        return this.retryAfter;
    }

    /**
     * Returns the HTTP status of the response.
     *
     * @return the status
     */
    @NotNull
    public HttpStatus status() {
        return this.status;
    }

    /**
     * Returns the typed problem.
     *
     * @return the type, or {@code null} for a refusal that its status describes alone
     */
    @Nullable
    public ProblemType type() {
        return this.type;
    }
}
