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

package de.splatgames.parison.server.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Checks that a request made for one person never runs under another person's session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PersonGateTest {

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @CsvSource({"anna, anna", "j%C3%B6rg, jörg", "a%2Bb, a+b"})
    @DisplayName("a request of the signed-in person passes")
    void passesTheSamePerson(@NotNull final String header, @NotNull final String username) throws Exception {
        signIn(username);
        assertThat(run("GET", header, null).getStatus()).isEqualTo(200);
        assertThat(run("POST", header, null).getStatus()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"anna", "Ben", "ben%20", "", "%", "%zz"})
    @DisplayName("a request for anybody else is refused with 401 and its own problem type, reads too")
    void refusesEverybodyElse(@NotNull final String header) throws Exception {
        signIn("ben");
        for (final String method : List.of("GET", "POST", "PUT", "DELETE")) {
            final MockHttpServletResponse response = run(method, header, null);
            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getContentType()).isEqualTo("application/problem+json");
            assertThat(response.getContentAsString()).contains("\"urn:parison:problem:other-person\"",
                    "Someone else is signed in").doesNotContain("ben");
        }
    }

    @Test
    @DisplayName("a request without the header, without a login or with a token is left to the other checks")
    void leavesTheRest() throws Exception {
        assertThat(run("POST", "anna", null).getStatus()).isEqualTo(200);
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymous",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
        assertThat(run("POST", "anna", null).getStatus()).isEqualTo(200);
        signIn("ben");
        assertThat(run("POST", null, null).getStatus()).isEqualTo(200);
        assertThat(run("POST", "anna", "Bearer par_x").getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("the live channel's handshake names the person in the query, which no other path reads")
    void readsTheQueryOfTheHandshake() throws Exception {
        signIn("ben");
        assertThat(open("/api/v1/live", "ben")).isEqualTo(200);
        assertThat(open("/api/v1/live", "anna")).isEqualTo(401);
        assertThat(open("/api/v1/projects", "anna")).isEqualTo(200);
    }

    /**
     * Opens a path with a person in the query.
     *
     * @param path   the path
     * @param person the value of the query parameter
     * @return the status; 200 when the filter let the request through
     * @throws Exception if the filter fails
     */
    private static int open(@NotNull final String path, @NotNull final String person) throws Exception {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setServletPath(path);
        request.setParameter("person", person);
        final MockHttpServletResponse response = new MockHttpServletResponse();
        new PersonGate().doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    /**
     * Signs somebody in.
     *
     * @param username the login name
     */
    private static void signIn(@NotNull final String username) {
        final Authentication login = UsernamePasswordAuthenticationToken.authenticated(username, null, List.of());
        SecurityContextHolder.getContext().setAuthentication(login);
    }

    /**
     * Sends a request through the filter.
     *
     * @param method        the method
     * @param person        the value of the header, or {@code null} for none
     * @param authorization the value of the Authorization header, or {@code null} for none
     * @return the answer; 200 when the filter let the request through
     * @throws Exception if the filter fails
     */
    @NotNull
    private static MockHttpServletResponse run(@NotNull final String method, @Nullable final String person,
                                               @Nullable final String authorization) throws Exception {
        final MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/v1/projects");
        if (person != null) {
            request.addHeader("X-Parison-Person", person);
        }
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        final MockHttpServletResponse response = new MockHttpServletResponse();
        final MockFilterChain chain = new MockFilterChain();
        new PersonGate().doFilter(request, response, chain);
        assertThat(chain.getRequest() == null).isEqualTo(response.getStatus() == 401);
        return response;
    }
}
