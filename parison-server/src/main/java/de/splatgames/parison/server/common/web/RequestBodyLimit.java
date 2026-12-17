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

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Limits the size of request bodies, so no request makes the server hold more than the limit in memory or on
 * disk.
 *
 * <p>Every request body is limited to {@link #maxBytes()}, {@value #DEFAULT_MAX_BYTES} bytes (16 MiB) unless the
 * setting {@value #PROPERTY} says otherwise; the JSON endpoints read whole bodies into memory before a service checks
 * them, and a body of a hundred megabytes would otherwise be parsed in full. A request that announces a larger body
 * in {@code Content-Length} is answered with {@code 413} before anything reads it. A body without a length, or with
 * a false one, is cut off while it is read: reading past the limit fails, the request is marked with
 * {@link #EXCEEDED}, and {@link ApiProblemHandler} answers {@code 413} too. Both answers are problem documents.
 *
 * <p>Multipart bodies ({@value #MULTIPART_TYPE}) are parsed by the servlet container from its own input, which no
 * wrapper sees, so they are bounded before the parse. A {@code POST} of the import of files or of an upload of files
 * ({@link #isLargeUpload(HttpServletRequest)}) may have up to {@link #multipartMaxBytes()}, the largest multipart
 * request of {@code spring.servlet.multipart.max-request-size}, which the container enforces itself while it spools
 * the parts to disk; the security filters refuse such a request from somebody who is not signed in before anything
 * reads it. Every other multipart body is held to {@link #maxBytes()} by its announced length, and one without a
 * length is refused with {@code 411}, since the container would read it to its own, larger limit.
 *
 * <p>Bodies of type {@value #ARCHIVE_TYPE} are exempt. Only the archive import accepts them, and it streams its body
 * into a temporary file itself, up to its own, larger limit; every other endpoint refuses that type with {@code 415}
 * before reading the body.
 *
 * <p>The filter is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ApiProblemHandler
 */
public final class RequestBodyLimit extends OncePerRequestFilter {

    /**
     * The setting that overrides the limit, in bytes.
     */
    public static final String PROPERTY = "parison.http.max-body-bytes";

    /**
     * The limit without the setting, in bytes: 16 MiB.
     */
    public static final long DEFAULT_MAX_BYTES = 16L << 20;

    /**
     * The request attribute set when a body was cut off at the limit; its value is the limit as a {@link Long}.
     */
    public static final String EXCEEDED = RequestBodyLimit.class.getName() + ".EXCEEDED";

    /**
     * The media type whose bodies the archive import limits itself.
     */
    static final String ARCHIVE_TYPE = "application/zip";

    /**
     * The media type whose bodies are held to the multipart limit.
     */
    static final String MULTIPART_TYPE = "multipart/form-data";

    /**
     * The endpoints that accept large multipart bodies, with {@code POST}: the import of files and its preview, and
     * the uploads of a project's files, which are one file, several files, and a new revision of a file.
     */
    @NotNull
    private static final EndpointPaths LARGE_UPLOADS = EndpointPaths.of("/api/v1/projects/import-files",
            "/api/v1/projects/import-files/preview",
            "/api/v1/projects/{project:[0-9a-fA-F-]{36}}/assets",
            "/api/v1/projects/{project:[0-9a-fA-F-]{36}}/assets/many",
            "/api/v1/projects/{project:[0-9a-fA-F-]{36}}/assets/{asset:[0-9a-fA-F-]{36}}/revisions");

    /**
     * Writes the problem documents of refused requests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The most bytes a request body may have.
     */
    private final long maxBytes;

    /**
     * The most bytes a multipart request body may have.
     */
    private final long multipartMaxBytes;

    /**
     * Creates the filter.
     *
     * @param maxBytes          the most bytes a request body may have
     * @param multipartMaxBytes the most bytes a multipart request body may have
     * @throws IllegalArgumentException if a limit is not positive
     */
    public RequestBodyLimit(final long maxBytes, final long multipartMaxBytes) {
        if (maxBytes < 1) {
            throw new IllegalArgumentException(PROPERTY + " must be positive; it is " + maxBytes);
        }
        if (multipartMaxBytes < 1) {
            throw new IllegalArgumentException("The multipart limit must be positive; it is " + multipartMaxBytes);
        }
        this.maxBytes = maxBytes;
        this.multipartMaxBytes = multipartMaxBytes;
    }

    /**
     * Returns the limit.
     *
     * @return the most bytes a request body may have
     */
    public long maxBytes() {
        return this.maxBytes;
    }

    /**
     * Returns the limit of multipart bodies.
     *
     * @return the most bytes a multipart request body may have
     */
    public long multipartMaxBytes() {
        return this.multipartMaxBytes;
    }

    /**
     * Tells whether a request is a multipart upload to an endpoint that accepts large ones.
     *
     * @param request the request
     * @return {@code true} for a multipart {@code POST} to the import of files or its preview, or to an upload of a
     *         project's files
     */
    public static boolean isLargeUpload(@NotNull final HttpServletRequest request) {
        return "POST".equals(request.getMethod()) && isMultipart(request.getContentType())
                && LARGE_UPLOADS.contains(request);
    }

    /**
     * Tells whether a content type is multipart form data.
     *
     * @param type the content type, or {@code null}
     * @return {@code true} for {@value #MULTIPART_TYPE}, in any letter case
     */
    private static boolean isMultipart(@Nullable final String type) {
        return type != null && type.regionMatches(true, 0, MULTIPART_TYPE, 0, MULTIPART_TYPE.length());
    }

    /**
     * Returns the detail sentence of a refused body.
     *
     * @param maxBytes the limit
     * @return the sentence
     */
    @NotNull
    static String detail(final long maxBytes) {
        return "The request body is larger than " + maxBytes + " bytes; send less at once";
    }

    /**
     * Refuses a body that announces more than its limit and limits the reading of every other body.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the rest of the filter chain
     * @throws ServletException if a later filter fails
     * @throws IOException if a later filter fails or the refusal cannot be written
     */
    @Override
    protected void doFilterInternal(@NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final FilterChain chain) throws ServletException, IOException {
        final String type = request.getContentType();
        if (type != null && type.regionMatches(true, 0, ARCHIVE_TYPE, 0, ARCHIVE_TYPE.length())) {
            chain.doFilter(request, response);
            return;
        }
        final boolean large = isLargeUpload(request);
        final long limit = large ? this.multipartMaxBytes : this.maxBytes;
        if (request.getContentLengthLong() > limit) {
            refuse(request, response, HttpStatus.CONTENT_TOO_LARGE, detail(limit));
            return;
        }
        if (!large && isMultipart(type) && request.getContentLengthLong() < 0) {
            refuse(request, response, HttpStatus.LENGTH_REQUIRED, "A multipart body must announce its length here, "
                    + "and have at most " + limit + " bytes");
            return;
        }
        chain.doFilter(new LimitedRequest(request, limit), response);
    }

    /**
     * Answers a refused request with a problem document before anything reads its body, and closes the connection.
     *
     * @param request  the request
     * @param response the response
     * @param status   the status
     * @param detail   the detail sentence
     * @throws IOException if the answer cannot be written
     */
    private static void refuse(@NotNull final HttpServletRequest request,
                               @NotNull final HttpServletResponse response,
                               @NotNull final HttpStatus status,
                               @NotNull final String detail) throws IOException {
        final Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "about:blank");
        problem.put("title", status.getReasonPhrase());
        problem.put("status", status.value());
        problem.put("detail", detail);
        problem.put("instance", request.getRequestURI());
        response.setStatus(status.value());
        response.setHeader("Connection", "close");
        response.setContentType("application/problem+json");
        response.getOutputStream().write(MAPPER.writeValueAsBytes(problem));
    }

    /**
     * A request whose body can be read only up to the limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LimitedRequest extends HttpServletRequestWrapper {

        /**
         * The most bytes the body may have.
         */
        private final long maxBytes;

        /**
         * The limited body, created on first use.
         */
        @Nullable
        private LimitedInputStream input;

        /**
         * Wraps a request.
         *
         * @param request  the request
         * @param maxBytes the most bytes the body may have
         */
        LimitedRequest(@NotNull final HttpServletRequest request, final long maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        /**
         * Returns the body, which fails once more than the limit is read.
         *
         * @return the limited body
         * @throws IOException if the body cannot be opened
         */
        @NotNull
        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (this.input == null) {
                this.input = new LimitedInputStream(super.getInputStream(), this.maxBytes, this);
            }
            return this.input;
        }

        /**
         * Returns the body as text in the request's character encoding, limited like {@link #getInputStream()}.
         *
         * @return the limited body as text
         * @throws IOException if the body cannot be opened
         */
        @NotNull
        @Override
        public BufferedReader getReader() throws IOException {
            final String encoding = this.getCharacterEncoding();
            final Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(this.getInputStream(), charset));
        }
    }

    /**
     * A body that fails with {@link BodyTooLargeException} once more bytes than the limit are read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LimitedInputStream extends ServletInputStream {

        /**
         * The body.
         */
        @NotNull
        private final ServletInputStream body;

        /**
         * The most bytes that may be read.
         */
        private final long maxBytes;

        /**
         * The request to mark when the limit is exceeded.
         */
        @NotNull
        private final HttpServletRequest request;

        /**
         * The bytes read so far.
         */
        private long read;

        /**
         * Wraps a body.
         *
         * @param body     the body
         * @param maxBytes the most bytes that may be read
         * @param request  the request to mark when the limit is exceeded
         */
        LimitedInputStream(@NotNull final ServletInputStream body,
                           final long maxBytes,
                           @NotNull final HttpServletRequest request) {
            this.body = body;
            this.maxBytes = maxBytes;
            this.request = request;
        }

        /**
         * Reads one byte.
         *
         * @return the byte, or {@code -1} at the end of the body
         * @throws IOException if the body cannot be read or exceeds the limit
         */
        @Override
        public int read() throws IOException {
            final int value = this.body.read();
            if (value >= 0) {
                this.count(1);
            }
            return value;
        }

        /**
         * Reads bytes into an array.
         *
         * @param buffer the array
         * @param offset where to put the first byte
         * @param length the most bytes to read
         * @return the number of bytes read, or {@code -1} at the end of the body
         * @throws IOException if the body cannot be read or exceeds the limit
         */
        @Override
        public int read(@NotNull final byte[] buffer, final int offset, final int length) throws IOException {
            final int count = this.body.read(buffer, offset, length);
            if (count > 0) {
                this.count(count);
            }
            return count;
        }

        /**
         * Tells whether the whole body has been read.
         *
         * @return {@code true} at the end of the body
         */
        @Override
        public boolean isFinished() {
            return this.body.isFinished();
        }

        /**
         * Tells whether data can be read without blocking.
         *
         * @return {@code true} if a read would not block
         */
        @Override
        public boolean isReady() {
            return this.body.isReady();
        }

        /**
         * Registers the listener of non-blocking reads with the body.
         *
         * @param listener the listener
         */
        @Override
        public void setReadListener(@NotNull final ReadListener listener) {
            this.body.setReadListener(listener);
        }

        /**
         * Closes the body.
         *
         * @throws IOException if the body cannot be closed
         */
        @Override
        public void close() throws IOException {
            this.body.close();
        }

        /**
         * Counts bytes read and fails once they exceed the limit.
         *
         * @param bytes the bytes just read
         * @throws BodyTooLargeException if the body now exceeds the limit
         */
        private void count(final int bytes) throws BodyTooLargeException {
            this.read += bytes;
            if (this.read > this.maxBytes) {
                this.request.setAttribute(EXCEEDED, this.maxBytes);
                throw new BodyTooLargeException(this.maxBytes);
            }
        }
    }

    /**
     * Signals that a request body exceeds the limit while it is read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class BodyTooLargeException extends IOException {

        /**
         * The serialization version.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception.
         *
         * @param maxBytes the limit
         */
        BodyTooLargeException(final long maxBytes) {
            super(detail(maxBytes));
        }
    }
}
