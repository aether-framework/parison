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

import jakarta.servlet.MultipartConfigElement;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Registers the limits every HTTP request is held to, ahead of every other filter.
 *
 * <p>The request body limit runs first, before the session is loaded and before Spring Security, so a body above the
 * limit costs the server neither a database query nor memory, whoever sends it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RequestBodyLimit
 */
@Configuration(proxyBeanMethods = false)
public class HttpLimitsConfiguration {

    /**
     * Creates the configuration; Spring instantiates it while scanning components.
     */
    public HttpLimitsConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the registration of the request body limit for every path.
     *
     * <p>Multipart bodies are held to the largest multipart request the servlet container accepts; a setting of no
     * limit there ({@code -1}) leaves them unbounded here too, as the administrator asked for.
     *
     * @param maxBytes  the limit in bytes, from {@value RequestBodyLimit#PROPERTY}
     * @param multipart the multipart settings, whose largest request is the limit of multipart bodies
     * @return the registration, ordered before every other filter
     * @throws IllegalArgumentException if the limit is not positive
     */
    @NotNull
    @Bean
    public FilterRegistrationBean<RequestBodyLimit> requestBodyLimit(
            @Value("${" + RequestBodyLimit.PROPERTY + ":" + RequestBodyLimit.DEFAULT_MAX_BYTES + "}")
            final long maxBytes,
            @NotNull final MultipartConfigElement multipart) {
        final long multipartMax = multipart.getMaxRequestSize() < 1 ? Long.MAX_VALUE : multipart.getMaxRequestSize();
        final FilterRegistrationBean<RequestBodyLimit> registration =
                new FilterRegistrationBean<>(new RequestBodyLimit(maxBytes, multipartMax));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.addUrlPatterns("/*");
        return registration;
    }
}
