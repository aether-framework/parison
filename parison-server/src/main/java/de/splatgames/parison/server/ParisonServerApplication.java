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

package de.splatgames.parison.server;

import de.splatgames.parison.server.platform.host.HostCli;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Starts the Parison server.
 *
 * <p>Component scanning starts at this package, so every Spring component of the server lives in it or below it.
 * Configuration comes from {@code application.properties} on the class path and from the usual Spring Boot sources
 * (environment variables, command-line arguments), which override it. The server listens on port 8080 unless
 * {@code server.port} says otherwise.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootApplication(proxyBeanMethods = false)
public class ParisonServerApplication {

    /**
     * Creates the application class; Spring instantiates it as the root configuration.
     */
    public ParisonServerApplication() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Starts the server and blocks until it is shut down, or runs a recovery command when the first argument is
     * {@code admin} and exits with its code.
     *
     * @param args the command-line arguments, passed to Spring Boot; {@code --name=value} arguments override
     *             configuration properties; {@code admin ...} runs a recovery command (see {@link HostCli})
     */
    public static void main(@NotNull final String[] args) {
        if (HostCli.handles(args)) {
            System.exit(HostCli.run(ParisonServerApplication.class, args, System.out, System.err));
        }
        SpringApplication.run(ParisonServerApplication.class, args);
    }
}
