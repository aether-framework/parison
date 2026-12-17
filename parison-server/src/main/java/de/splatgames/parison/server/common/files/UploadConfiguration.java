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

package de.splatgames.parison.server.common.files;

import jakarta.servlet.MultipartConfigElement;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spools multipart uploads into {@link TemporaryFiles#multipartDirectory()} instead of the servlet container's own
 * temporary directory.
 *
 * <p>The sizes stay those of {@code spring.servlet.multipart.*}; only the location is the server's, so an upload
 * that a crash interrupts is swept away at the next start like every other temporary file. The container writes
 * every part to disk, whatever its size, unless {@code spring.servlet.multipart.file-size-threshold} says otherwise.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemporaryFiles
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MultipartProperties.class)
public class UploadConfiguration {

    /**
     * Creates the configuration; Spring instantiates it while scanning components.
     */
    public UploadConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the multipart settings with the spool below the data directory.
     *
     * @param properties the multipart settings
     * @param temporary  the temporary files, whose multipart directory becomes the spool
     * @return the settings the servlet container applies to every multipart request
     */
    @NotNull
    @Bean
    public MultipartConfigElement multipartConfigElement(@NotNull final MultipartProperties properties,
                                                         @NotNull final TemporaryFiles temporary) {
        final MultipartConfigElement configured = properties.createMultipartConfig();
        return new MultipartConfigElement(temporary.multipartDirectory().toString(), configured.getMaxFileSize(),
                configured.getMaxRequestSize(), configured.getFileSizeThreshold());
    }
}
