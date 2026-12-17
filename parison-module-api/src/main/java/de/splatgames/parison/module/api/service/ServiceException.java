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

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Thrown to the caller of a service when the host failed in a method whose result has no empty value, such as an
 * {@code int} or a record.
 *
 * <p>A method that returns an {@link java.util.Optional}, a collection, a map or a stream answers a failure of the
 * host with an empty result instead, so most callers never see this exception. The failure itself has already been
 * reported against the host when it is thrown, so Parison does not blame the caller again: an export that leaves out
 * a contributed format or a contribution because of it names the host's service as what failed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServiceFailure
 */
public final class ServiceException extends RuntimeException {

    /**
     * The serialization version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The failure, reported against the host.
     */
    @NotNull
    private final transient ServiceFailure failure;

    /**
     * Creates the exception of a failure.
     *
     * @param failure the failure, already reported against the host
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    public ServiceException(@NotNull final ServiceFailure failure) {
        super(Objects.requireNonNull(failure, "failure").message(), failure.cause());
        this.failure = failure;
    }

    /**
     * Returns the failure.
     *
     * @return the host, the service, the call and the cause
     */
    @NotNull
    public ServiceFailure failure() {
        return this.failure;
    }
}
