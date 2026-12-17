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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the {@link LegalGate} right after Spring Security's filter chain, so it sees who signed in on the API and
 * on the agent endpoint alike without either security chain naming it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class LegalGateConfiguration {

    /**
     * The order of the gate: one after Spring Security's filter chain, which runs at {@code -100}.
     */
    public static final int ORDER = -99;

    /**
     * Creates the configuration.
     */
    public LegalGateConfiguration() {
        // Only declares the filter registration.
    }

    /**
     * Registers the gate.
     *
     * @param state what the gate needs to know
     * @return the registration
     * @throws NullPointerException if {@code state} is {@code null}
     */
    @Bean
    @NotNull
    public FilterRegistrationBean<LegalGate> legalGate(@NotNull final LegalGateState state) {
        Objects.requireNonNull(state, "state");
        final FilterRegistrationBean<LegalGate> registration =
                new FilterRegistrationBean<>(new LegalGate(state::pending, state::gateTokens));
        registration.setOrder(ORDER);
        registration.addUrlPatterns("/api/*", "/mcp", "/mcp/*");
        registration.setName("legalGate");
        return registration;
    }
}
