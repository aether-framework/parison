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

package de.splatgames.parison.server.common.config;

import de.splatgames.parison.server.platform.system.service.SystemVersion;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Describes the Parison API as a whole in the OpenAPI document.
 *
 * <p>springdoc builds the paths and schemas from the controllers; this configuration contributes the title, the
 * description, the version and the license shown at the top of {@code /v3/api-docs} and the Swagger UI. The version is
 * the server's build version, or {@value SystemVersion#UNKNOWN} when the server runs without build information, for
 * example straight from an IDE without a Maven build.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SystemVersion
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

    /**
     * Creates the configuration; Spring instantiates it while scanning components.
     */
    public OpenApiConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the top-level description of the Parison API.
     *
     * @param buildProperties the build information, absent when the server runs without a Maven build
     * @return the OpenAPI document skeleton that springdoc completes with paths and schemas
     */
    @NotNull
    @Bean
    public OpenAPI parisonOpenApi(@NotNull final ObjectProvider<BuildProperties> buildProperties) {
        return new OpenAPI().info(new Info()
                .title("Parison API")
                .description("The REST API of a Parison server: projects, modules and their data. Real-time editing "
                        + "uses a WebSocket protocol that this document does not describe. A browser client names the "
                        + "person a request is made for in the header X-Parison-Person, the login name "
                        + "percent-encoded as UTF-8; when the session belongs to somebody else, every endpoint "
                        + "answers 401 with the problem type urn:parison:problem:other-person and does nothing. "
                        + "Requests without the header and requests with a bearer token are not checked.")
                .version(SystemVersion.of(buildProperties.getIfAvailable()))
                .license(new License()
                        .name("Apache License 2.0")
                        .url("https://www.apache.org/licenses/LICENSE-2.0")));
    }
}
