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
package de.splatgames.parison.server.platform.legal.agreement.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.common.actor.AgentCarrier;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.io.Serial;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Checks whom the agreement gate stops: browser sessions with something pending, outside the legal, sign-in and
 * session paths; API tokens and agents only when the operator switched that on; nobody while nothing is pending.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LegalGateTest {

    /**
     * What the gate reports as pending for the person {@code pia}.
     */
    private static final List<LegalGate.PendingLabel> PENDING = List.of(new LegalGate.PendingLabel("terms", "v2"));

    /**
     * Whether API tokens and agents are gated.
     */
    private final AtomicBoolean gateTokens = new AtomicBoolean();

    /**
     * How often the pending lookup ran.
     */
    private final AtomicInteger lookups = new AtomicInteger();

    /**
     * Clears the security context after each test.
     */
    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("a session with something pending is refused with the typed problem outside the open paths")
    void sessionIsGated() throws ServletException, IOException {
        SecurityContextHolder.getContext().setAuthentication(session(null));
        final MockHttpServletResponse refused = this.run("GET", "/api/v1/projects");
        assertThat(refused.getStatus()).isEqualTo(403);
        assertThat(refused.getContentType()).isEqualTo("application/problem+json");
        assertThat(refused.getContentAsString()).contains("urn:parison:problem:legal-agreement-required", "terms",
                "v2");
        for (final String open : List.of("/api/v1/legal", "/api/v1/legal/agreements", "/api/v1/session",
                "/api/v1/session/confirm", "/api/v1/sign-in", "/api/v1/me", "/api/v1/system",
                "/api/v1/server/legal/documents")) {
            assertThat(this.run("GET", open).getStatus()).as(open).isEqualTo(200);
        }
        assertThat(this.run("DELETE", "/api/v1/me").getStatus()).as("only reading the account is open")
                .isEqualTo(403);
        assertThat(this.run("POST", "/api/v1/me/tokens").getStatus()).isEqualTo(403);
        assertThat(this.run("POST", "/mcp").getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("what the gate sees is refused unless it is named as open, however the path is written")
    void closedUnlessOpen() throws ServletException, IOException {
        SecurityContextHolder.getContext().setAuthentication(session(null));
        for (final String closed : List.of("/%61pi/v1/projects", "/api/v2/anything", "/api", "/mcp/", "/%6dcp",
                "/api/v1/legalese", "/api/v1/systems", "/api/v1/system/x", "//api/v1/legal", "/api/v1/%zz")) {
            assertThat(this.run("GET", closed).getStatus()).as(closed).isEqualTo(403);
        }
        assertThat(this.run("GET", "/api/v1/%6cegal").getStatus()).isEqualTo(200);
        assertThat(this.run("HEAD", "/api/v1/me").getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("API tokens and agents pass unless the operator gates them")
    void tokensAndAgentsPassUnlessSwitchedOn() throws ServletException, IOException {
        SecurityContextHolder.getContext().setAuthentication(session(new CurrentUser.ApiTokenDetails("CI")));
        assertThat(this.run("GET", "/api/v1/projects").getStatus()).isEqualTo(200);
        SecurityContextHolder.getContext().setAuthentication(new AgentLogin());
        assertThat(this.run("POST", "/mcp").getStatus()).isEqualTo(200);
        assertThat(this.lookups.get()).as("no lookup for a request that is not gated").isZero();

        this.gateTokens.set(true);
        assertThat(this.run("POST", "/mcp").getStatus()).isEqualTo(403);
        SecurityContextHolder.getContext().setAuthentication(session(new CurrentUser.ApiTokenDetails("CI")));
        assertThat(this.run("GET", "/api/v1/projects").getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("nobody signed in and nothing pending both pass")
    void anonymousAndClearPass() throws ServletException, IOException {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymous",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        assertThat(this.run("GET", "/api/v1/projects").getStatus()).isEqualTo(200);
        SecurityContextHolder.clearContext();
        assertThat(this.run("GET", "/api/v1/projects").getStatus()).isEqualTo(200);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "quinn", null, List.of()));
        assertThat(this.run("GET", "/api/v1/projects").getStatus()).isEqualTo(200);
    }

    /**
     * Sends one request through the gate.
     *
     * @param method the method
     * @param path   the path
     * @return the response; 200 when the request reached the rest of the chain
     * @throws ServletException if the chain fails
     * @throws IOException      if the chain fails
     */
    @NotNull
    private MockHttpServletResponse run(@NotNull final String method, @NotNull final String path)
            throws ServletException, IOException {
        final LegalGate gate = new LegalGate(username -> {
            this.lookups.incrementAndGet();
            return "pia".equals(username) ? PENDING : List.of();
        }, this.gateTokens::get);
        final MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        final MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(200);
        gate.doFilter(request, response, new MockFilterChain());
        return response;
    }

    /**
     * Returns a login of {@code pia}, as a session or, with token details, as an API token.
     *
     * @param details the details, or {@code null} for a browser session
     * @return the login
     */
    @NotNull
    private static Authentication session(@Nullable final Object details) {
        final UsernamePasswordAuthenticationToken login = UsernamePasswordAuthenticationToken.authenticated("pia",
                null, List.of());
        login.setDetails(details);
        return login;
    }

    /**
     * An agent's login for {@code pia}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AgentLogin extends UsernamePasswordAuthenticationToken implements AgentCarrier {

        /**
         * The serialization version.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Creates the login.
         */
        AgentLogin() {
            super("pia", null, List.of());
        }

        /**
         * Returns a fixed id; the gate goes by the name.
         *
         * @return the id
         */
        @NotNull
        @Override
        public UUID personId() {
            return new UUID(0, 1);
        }

        /**
         * Not used by the gate.
         *
         * @return never
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public AgentRef agent() {
            throw new UnsupportedOperationException("the gate never asks for the agent");
        }
    }
}
