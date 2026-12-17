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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Holds every request body to its limit: multipart bodies to the multipart limit, everything else to the general
 * one, announced or not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RequestBodyLimitTest {

    /**
     * The filter of the tests: 100 bytes in general, 1,000 for multipart bodies.
     */
    @NotNull
    private static final RequestBodyLimit LIMIT = new RequestBodyLimit(100, 1_000);

    @Test
    @DisplayName("a multipart body beyond the general limit passes up to the multipart limit, and is read in full")
    void letsMultipartBodiesUseTheirOwnLimit() throws ServletException, IOException {
        final MockHttpServletResponse response = new MockHttpServletResponse();
        final AtomicReference<Integer> read = new AtomicReference<>();

        LIMIT.doFilter(request("multipart/form-data; boundary=x", 1_000), response,
                (request, answer) -> read.set(((HttpServletRequest) request).getInputStream().readAllBytes().length));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(read.get()).isEqualTo(1_000);
    }

    @Test
    @DisplayName("a multipart body that announces more than the multipart limit is refused with 413 before it is read")
    void refusesAnnouncedMultipartBodiesBeyondTheirLimit() throws ServletException, IOException {
        final MockHttpServletResponse response = new MockHttpServletResponse();
        final AtomicReference<Boolean> reached = new AtomicReference<>(false);

        LIMIT.doFilter(request("Multipart/Form-Data; boundary=x", 1_001), response,
                (request, answer) -> reached.set(true));

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentAsString()).contains("larger than 1000 bytes");
        assertThat(reached.get()).isFalse();
    }

    @Test
    @DisplayName("a multipart body without a length is cut off once more than the multipart limit is read")
    void cutsUnsizedMultipartBodiesAtTheirLimit() throws ServletException, IOException {
        final HttpServletRequest unsized = unsized(request("multipart/form-data; boundary=x", 1_001));
        final AtomicReference<HttpServletRequest> seen = new AtomicReference<>();

        LIMIT.doFilter(unsized, new MockHttpServletResponse(), (request, answer) -> {
            seen.set((HttpServletRequest) request);
            assertThatThrownBy(() -> ((HttpServletRequest) request).getInputStream().readAllBytes())
                    .isInstanceOf(IOException.class).hasMessageContaining("larger than 1000 bytes");
        });

        assertThat(seen.get().getAttribute(RequestBodyLimit.EXCEEDED)).isEqualTo(1_000L);
    }

    @Test
    @DisplayName("a multipart body anywhere but a POST to the imports keeps the general limit, and needs a length")
    void holdsOtherMultipartBodiesToTheGeneralLimit() throws ServletException, IOException {
        final MockHttpServletResponse elsewhere = new MockHttpServletResponse();
        final MockHttpServletResponse unsized = new MockHttpServletResponse();
        final MockHttpServletResponse notPost = new MockHttpServletResponse();
        final MockHttpServletRequest put = request("multipart/form-data; boundary=x", 101);
        put.setMethod("PUT");

        LIMIT.doFilter(request("multipart/form-data; boundary=x", 101, "/api/v1/projects"), elsewhere,
                (request, answer) -> {
                });
        LIMIT.doFilter(unsized(request("multipart/form-data; boundary=x", 10, "/api/v1/projects")), unsized,
                (request, answer) -> {
                });
        LIMIT.doFilter(put, notPost, (request, answer) -> {
        });

        assertThat(elsewhere.getStatus()).isEqualTo(413);
        assertThat(unsized.getStatus()).isEqualTo(411);
        assertThat(unsized.getContentAsString()).contains("must announce its length");
        assertThat(notPost.getStatus()).isEqualTo(413);
        assertThat(RequestBodyLimit.isLargeUpload(request("multipart/form-data; boundary=x", 1,
                "/api/v1/projects/import-files/preview"))).isTrue();
        assertThat(RequestBodyLimit.isLargeUpload(request("application/zip", 1, "/api/v1/projects/import-files")))
                .isFalse();
    }

    @Test
    @DisplayName("an upload is recognized however the client escapes its path, as the endpoint behind it is")
    void recognizesEscapedPaths() {
        final String project = "/api/v1/projects/0b0e7c7e-0000-4000-8000-000000000001/assets";
        final String type = "multipart/form-data; boundary=x";

        assertThat(RequestBodyLimit.isLargeUpload(request(type, 1, "/%61pi/v1/projects/import-files"))).isTrue();
        assertThat(RequestBodyLimit.isLargeUpload(request(type, 1, project))).isTrue();
        assertThat(RequestBodyLimit.isLargeUpload(request(type, 1, project + "/m%61ny"))).isTrue();
        assertThat(RequestBodyLimit.isLargeUpload(request(type, 1, project
                + "/0b0e7c7e-0000-4000-8000-000000000002/revisions"))).isTrue();
        assertThat(RequestBodyLimit.isLargeUpload(request(type, 1, project + "/other"))).isFalse();
        assertThat(RequestBodyLimit.isLargeUpload(request(type, 1, "/api/v1/projects/short/assets"))).isFalse();
    }

    @Test
    @DisplayName("every other body stays held to the general limit, announced or not")
    void keepsOtherBodiesBounded() throws ServletException, IOException {
        final MockHttpServletResponse announced = new MockHttpServletResponse();
        LIMIT.doFilter(request("application/json", 101), announced, (request, answer) -> {
        });
        final HttpServletRequest unsized = unsized(request("application/json", 101));

        LIMIT.doFilter(unsized, new MockHttpServletResponse(), (request, answer) ->
                assertThatThrownBy(() -> ((HttpServletRequest) request).getInputStream().readAllBytes())
                        .isInstanceOf(IOException.class).hasMessageContaining("larger than 100 bytes"));

        assertThat(announced.getStatus()).isEqualTo(413);
        assertThat(LIMIT.maxBytes()).isEqualTo(100);
        assertThat(LIMIT.multipartMaxBytes()).isEqualTo(1_000);
        assertThatThrownBy(() -> new RequestBodyLimit(100, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Hides the length of a request's body, as a chunked upload does.
     *
     * @param request the request
     * @return the request without a length
     */
    @NotNull
    private static HttpServletRequest unsized(@NotNull final HttpServletRequest request) {
        return new Unsized(request);
    }

    /**
     * Returns a POST request with a body of zeros.
     *
     * @param type   the content type
     * @param length the body's length, announced in {@code Content-Length}
     * @return the request
     */
    @NotNull
    private static MockHttpServletRequest request(@NotNull final String type, final int length) {
        return request(type, length, "/api/v1/projects/import-files");
    }

    /**
     * Returns a POST request with a body of zeros to a path.
     *
     * @param type   the content type
     * @param length the body's length, announced in {@code Content-Length}
     * @param path   the request's path
     * @return the request
     */
    @NotNull
    private static MockHttpServletRequest request(@NotNull final String type,
                                                  final int length,
                                                  @NotNull final String path) {
        final MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setContentType(type);
        request.setContent(new byte[length]);
        return request;
    }

    /**
     * A request whose body has no announced length, as with a chunked upload.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Unsized extends HttpServletRequestWrapper {

        /**
         * Wraps a request.
         *
         * @param request the request
         */
        Unsized(@NotNull final HttpServletRequest request) {
            super(request);
        }

        /**
         * Tells that the length is unknown.
         *
         * @return {@code -1}
         */
        @Override
        public long getContentLengthLong() {
            return -1;
        }

        /**
         * Tells that the length is unknown.
         *
         * @return {@code -1}
         */
        @Override
        public int getContentLength() {
            return -1;
        }
    }
}
