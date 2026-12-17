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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Checks that a set of endpoint paths compares the decoded path, the way the controllers are matched.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EndpointPathsTest {

    /**
     * One endpoint and one tree.
     */
    private static final EndpointPaths PATHS = EndpointPaths.of("/api/v1/me", "/api/v1/legal/**");

    @Test
    @DisplayName("an endpoint is found however its path is written, and a tree with everything below it")
    void findsEverySpelling() {
        for (final String path : List.of("/api/v1/me", "/%61pi/v1/me", "/api/v1/%6D%65", "/api/v1/me;x=1",
                "/api/v1/legal", "/api/v1/legal/documents/terms", "/api/v1/%6cegal/agreements")) {
            assertThat(PATHS.contains(request("", path))).as(path).isTrue();
        }
    }

    @Test
    @DisplayName("another endpoint is never found, nor is a path that cannot be decoded")
    void findsNothingElse() {
        for (final String path : List.of("/", "/api/v1/me/tokens", "/api/v1/ME", "/api/v1/legalese", "//api/v1/me",
                "/api/v1/%256de", "/api/v1/%zz", "/api/v1/me%2flegal", "/api%2fv1%2fme")) {
            assertThat(PATHS.contains(request("", path))).as(path).isFalse();
        }
    }

    @Test
    @DisplayName("the context path is left out")
    void leavesTheContextPathOut() {
        assertThat(PATHS.contains(request("/parison", "/parison/api/v1/me"))).isTrue();
        assertThat(PATHS.contains(request("/parison", "/parison/v1/me"))).isFalse();
    }

    @Test
    @DisplayName("null is refused")
    void refusesNull() {
        assertThatNullPointerException().isThrownBy(() -> EndpointPaths.of((String) null));
        assertThatNullPointerException().isThrownBy(() -> PATHS.contains(null));
    }

    /**
     * Makes a request.
     *
     * @param context the context path
     * @param path    the path as written, with the context path
     * @return the request
     */
    @NotNull
    private static MockHttpServletRequest request(@NotNull final String context, @NotNull final String path) {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setContextPath(context);
        return request;
    }
}
