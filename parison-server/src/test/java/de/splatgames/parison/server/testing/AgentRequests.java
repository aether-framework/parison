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

package de.splatgames.parison.server.testing;

import de.splatgames.parison.server.common.actor.AgentCarrier;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Lets a test send a request as an agent of the signed-in person, the way the agents' endpoint signs one in.
 *
 * <p>Imported into a server test, it adds a filter behind the security chain: a request that carries the header
 * {@value #HEADER}, or the query parameter {@value #PARAMETER} for uploads, with the value
 * {@code <connection id>;<agent name>;<call id or ->}, runs with an authentication whose details are an
 * {@link AgentCarrier} for the signed-in person. Everything after the security chain then sees the agent exactly as
 * it sees the agent of a real connection; the session keeps the person's own sign-in.
 *
 * <pre>{@code
 * owner.send("PUT", document + "/content", body, AgentRequests.as(AgentFixtures.agent("Claude"), call));
 * }</pre>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestConfiguration(proxyBeanMethods = false)
public class AgentRequests {

    /**
     * The header that names the agent.
     */
    @NotNull
    public static final String HEADER = "Parison-Test-Agent";

    /**
     * The query parameter that names the agent, for requests whose headers a test cannot set.
     */
    @NotNull
    public static final String PARAMETER = "parisonTestAgent";

    /**
     * Creates the configuration.
     */
    public AgentRequests() {
    }

    /**
     * Returns the headers of a request an agent makes.
     *
     * @param agent the agent
     * @return the headers
     */
    @NotNull
    public static Map<String, String> as(@NotNull final AgentRef agent) {
        return Map.of(HEADER, value(agent));
    }

    /**
     * Returns the query parameter of a request an agent makes, with its leading {@code ?} or {@code &} left out.
     *
     * @param agent the agent
     * @return the parameter, as {@code name=value}
     */
    @NotNull
    public static String parameter(@NotNull final AgentRef agent) {
        return PARAMETER + "=" + URLEncoder.encode(value(agent), StandardCharsets.UTF_8);
    }

    /**
     * Writes the value that names an agent.
     *
     * @param agent the agent
     * @return the value
     */
    @NotNull
    private static String value(@NotNull final AgentRef agent) {
        return agent.connectionId() + ";" + agent.name() + ";" + (agent.callId() == null ? "-" : agent.callId());
    }

    /**
     * Registers the filter behind the security chain.
     *
     * @param users the accounts, to find the signed-in person's id
     * @return the registration
     */
    @Bean
    @NotNull
    public FilterRegistrationBean<Filter> agentRequestFilter(@NotNull final UserRepository users) {
        final FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>((request, response,
                chain) -> {
            final String named = named((HttpServletRequest) request);
            final Authentication signedIn = SecurityContextHolder.getContext().getAuthentication();
            if (named == null || signedIn == null || !signedIn.isAuthenticated()) {
                chain.doFilter(request, response);
                return;
            }
            final Optional<UserEntity> person = users.findByUsername(signedIn.getName());
            if (person.isEmpty()) {
                chain.doFilter(request, response);
                return;
            }
            final String[] parts = named.split(";", 3);
            final AgentRef agent = new AgentRef(UUID.fromString(parts[0]), parts[1], false, AgentFixtures.CLIENT_ID,
                    parts[2].equals("-") ? null : UUID.fromString(parts[2]));
            final UUID personId = person.get().id();
            final UsernamePasswordAuthenticationToken token = UsernamePasswordAuthenticationToken.authenticated(
                    signedIn.getPrincipal(), null, signedIn.getAuthorities());
            token.setDetails(new Carrier(personId, agent));
            final SecurityContext before = SecurityContextHolder.getContext();
            final SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(token);
            SecurityContextHolder.setContext(context);
            try {
                chain.doFilter(request, response);
            } finally {
                SecurityContextHolder.setContext(before);
            }
        });
        registration.setOrder(0);
        return registration;
    }

    /**
     * Reads the agent a request names, from the header or the query string.
     *
     * @param request the request
     * @return the value, or {@code null} if the request names none
     */
    @Nullable
    private static String named(@NotNull final HttpServletRequest request) {
        final String header = request.getHeader(HEADER);
        if (header != null) {
            return header;
        }
        final String query = request.getQueryString();
        if (query == null) {
            return null;
        }
        for (final String pair : query.split("&", -1)) {
            if (pair.startsWith(PARAMETER + "=")) {
                return URLDecoder.decode(pair.substring(PARAMETER.length() + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    /**
     * The details that carry the agent.
     *
     * @param personId the signed-in person
     * @param agent    the agent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Carrier(@NotNull UUID personId, @NotNull AgentRef agent) implements AgentCarrier {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Carrier {
            Objects.requireNonNull(personId, "personId");
            Objects.requireNonNull(agent, "agent");
        }
    }
}
