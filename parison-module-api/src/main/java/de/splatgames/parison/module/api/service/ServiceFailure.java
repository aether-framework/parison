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

package de.splatgames.parison.module.api.service;

import de.splatgames.parison.module.api.ModuleId;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A failure of a host's service while another module used it: which module publishes the service, which service,
 * what was called, and what went wrong.
 *
 * <p>The failure is always the host's: Parison reports it against {@link #provider()}, never against the module that
 * called. A provider or a method that throws a {@link RuntimeException} or a {@link LinkageError}, or returns
 * {@code null} where the interface promises a value, is a failure.
 *
 * <p>Instances are immutable and thread-safe as far as the cause is.
 *
 * @param provider the module that publishes the service
 * @param service  the id of the service, for example {@code acme.maps/spawns@1}
 * @param call     what was called: {@code open} for the provider, otherwise the method's name
 * @param cause    what the host threw, or a {@link NullPointerException} that says what returned {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServiceException
 */
public record ServiceFailure(@NotNull ModuleId provider,
                             @NotNull String service,
                             @NotNull String call,
                             @NotNull Throwable cause) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ServiceFailure {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(cause, "cause");
    }

    /**
     * Describes the failure in one sentence.
     *
     * @return for example {@code The service acme.maps/spawns@1 of acme.maps failed in spawns:
     *         java.lang.IllegalStateException: no map}
     */
    @NotNull
    public String message() {
        return "The service " + this.service + " of " + this.provider + " failed in " + this.call + ": " + this.cause;
    }
}
