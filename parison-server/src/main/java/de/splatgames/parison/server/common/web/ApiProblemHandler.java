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

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

/**
 * Turns {@link ApiException}s into RFC 9457 problem documents.
 *
 * <p>A response has the exception's status, the status phrase as {@code title}, the exception's message as
 * {@code detail} and the request's path as {@code instance}, with the media type {@code application/problem+json}.
 * A typed exception adds its {@linkplain ProblemType#uri() type} and uses the type's
 * {@linkplain ProblemType#title() title} instead of the status phrase:
 * <pre>{@code
 * {"type":"urn:parison:problem:version-conflict","title":"Version conflict","status":409,
 *  "detail":"The document was changed in the meantime (version 4, expected 3); reload it and try again",
 *  "instance":"/api/v1/projects/0193.../documents/0193.../content"}
 * }</pre>
 * A body that cannot be read is a problem document too: {@code 413} if {@link RequestBodyLimit} cut it off, and
 * {@code 400} if it is no valid JSON or does not fit the endpoint's body, without the parser's internal message. A
 * multipart body is {@code 413} if it or one of its parts is larger than its limit, and {@code 400} if it cannot be
 * parsed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@RestControllerAdvice
public class ApiProblemHandler {

    /**
     * Creates the handler; Spring instantiates it while scanning components.
     */
    public ApiProblemHandler() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Answers a refused request.
     *
     * @param exception the refusal
     * @param request   the refused request
     * @return the problem document with the exception's status
     */
    @NotNull
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handle(@NotNull final ApiException exception,
                                                @NotNull final HttpServletRequest request) {
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.status(), exception.getMessage());
        problem.setInstance(URI.create(request.getRequestURI()));
        final ProblemType type = exception.type();
        if (type == null) {
            problem.setTitle(exception.status().getReasonPhrase());
        } else {
            problem.setType(type.uri());
            problem.setTitle(type.title());
        }
        exception.properties().forEach(problem::setProperty);
        final Duration retryAfter = exception.retryAfter();
        if (retryAfter != null) {
            final long seconds = Math.max(1, retryAfter.plusMillis(999).toSeconds());
            return ResponseEntity.status(exception.status()).header(HttpHeaders.RETRY_AFTER, Long.toString(seconds))
                    .body(problem);
        }
        return ResponseEntity.status(exception.status()).body(problem);
    }

    /**
     * Answers a change that lost a race against a concurrent change of the same resource.
     *
     * @param exception the failed optimistic lock
     * @param request   the refused request
     * @return a {@code 409 Conflict} problem document that asks the client to reload
     */
    @NotNull
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleConcurrentChange(
            @NotNull final ObjectOptimisticLockingFailureException exception,
            @NotNull final HttpServletRequest request) {
        return this.handle(ApiException.conflict("The resource was changed by someone else at the same time; reload "
                + "it and try again"), request);
    }

    /**
     * Answers a request whose body could not be read.
     *
     * @param exception the failure of reading the body
     * @param request   the refused request
     * @return a {@code 413} problem document if the body exceeded {@link RequestBodyLimit}, otherwise a {@code 400}
     *         problem document
     */
    @NotNull
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadable(@NotNull final HttpMessageNotReadableException exception,
                                                         @NotNull final HttpServletRequest request) {
        if (request.getAttribute(RequestBodyLimit.EXCEEDED) instanceof final Long limit) {
            return this.handle(ApiException.tooLarge(RequestBodyLimit.detail(limit)), request);
        }
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "The request body is "
                + "missing, is not valid JSON, or has a value of the wrong type for this endpoint");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setTitle(HttpStatus.BAD_REQUEST.getReasonPhrase());
        return ResponseEntity.badRequest().body(problem);
    }

    /**
     * Answers a change that a database constraint refused, such as a name another request took at the same time.
     *
     * @param exception the refused change
     * @param request   the refused request
     * @return a {@code 409 Conflict} problem document without database details
     */
    @NotNull
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraint(@NotNull final DataIntegrityViolationException exception,
                                                          @NotNull final HttpServletRequest request) {
        return this.handle(ApiException.conflict("The change conflicts with another change made at the same time; "
                + "reload and try again"), request);
    }

    /**
     * Answers a request that waited too long for a row another request holds locked, such as many second-factor
     * codes for one account at once: the request changed nothing and may be sent again in a moment.
     *
     * @param exception the lock that could not be taken
     * @param request   the refused request
     * @return a {@code 429 Too Many Requests} problem document with a one-second {@code Retry-After}
     */
    @NotNull
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleBusy(@NotNull final PessimisticLockingFailureException exception,
                                                    @NotNull final HttpServletRequest request) {
        return this.handle(ApiException.tooManyRequests("Another request is busy with the same thing; try again in "
                + "a moment", Duration.ofSeconds(1)), request);
    }

    /**
     * Answers a multipart request whose parts could not be read.
     *
     * @param exception the failure of reading the parts
     * @param request   the refused request
     * @return a {@code 413} problem document if the body exceeded {@link RequestBodyLimit} or a part exceeded the
     *         multipart limits, otherwise a {@code 400} problem document
     */
    @NotNull
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ProblemDetail> handleMultipart(@NotNull final MultipartException exception,
                                                         @NotNull final HttpServletRequest request) {
        if (request.getAttribute(RequestBodyLimit.EXCEEDED) instanceof final Long limit) {
            return this.handle(ApiException.tooLarge(RequestBodyLimit.detail(limit)), request);
        }
        if (exception instanceof MaxUploadSizeExceededException) {
            return this.handle(ApiException.tooLarge("An uploaded file or the whole upload is larger than the "
                    + "server accepts; send less at once"), request);
        }
        return this.handle(ApiException.badRequest("The multipart body cannot be read; send it as "
                + "multipart/form-data with the parts this endpoint describes"), request);
    }
}
