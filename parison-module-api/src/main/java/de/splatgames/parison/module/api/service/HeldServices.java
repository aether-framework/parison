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

import de.splatgames.parison.module.api.version.VersionRange;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The services of {@link Services#of(ServiceCall, java.util.Collection)} and {@link Services#none()}: fixed
 * definitions opened for one call, which answers the same services from {@link ServiceCall#services()}, called for the
 * same person as the publishing module, so a service built on another one finds it.
 *
 * <p>An opened service asks {@link ServiceCall#elsewhere} only about its publisher's own types, as it does on the
 * server: a type of another module is refused with an {@link IllegalArgumentException}.
 *
 * <p>Instances are immutable and thread-safe as far as the definitions and the listener are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HeldServices implements Services {

    /**
     * Writes the failures of services whose caller set no listener.
     */
    private static final System.Logger LOG = System.getLogger(Services.class.getName());

    /**
     * The call every provider receives, or {@code null} when there are no definitions.
     */
    @Nullable
    private final ServiceCall call;

    /**
     * The definitions.
     */
    @NotNull
    private final List<ServiceDefinition<?>> definitions;

    /**
     * Receives the failures.
     */
    @NotNull
    private final Consumer<? super ServiceFailure> failures;

    /**
     * Creates the services.
     *
     * @param call        the call, or {@code null} when {@code definitions} is empty
     * @param definitions the definitions
     * @param failures    receives the failures
     * @throws IllegalArgumentException if two definitions share an id
     */
    HeldServices(@Nullable final ServiceCall call,
                 @NotNull final List<ServiceDefinition<?>> definitions,
                 @NotNull final Consumer<? super ServiceFailure> failures) {
        final Set<String> ids = new HashSet<>();
        for (final ServiceDefinition<?> definition : definitions) {
            if (!ids.add(definition.ref().id())) {
                throw new IllegalArgumentException("The service " + definition.ref().id() + " is given twice");
            }
        }
        this.call = call;
        this.definitions = List.copyOf(definitions);
        this.failures = failures;
    }

    /**
     * Finds and opens a definition.
     *
     * @param <S>   the interface
     * @param ref   the service
     * @param range the accepted versions
     * @return the guarded service, or empty
     * @throws IllegalArgumentException if {@code range} is not a version range
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked")
    public <S> Optional<S> find(@NotNull final ServiceRef<S> ref, @NotNull final String range) {
        Objects.requireNonNull(ref, "ref");
        final VersionRange accepted = VersionRange.parse(Objects.requireNonNull(range, "range"));
        if (this.call == null) {
            return Optional.empty();
        }
        for (final ServiceDefinition<?> definition : this.definitions) {
            if (definition.ref().equals(ref) && accepted.matches(definition.version())) {
                final HeldServiceCall.Elsewhere asked = new HeldServiceCall.Owned(ref.owner(),
                        this.call::elsewhere);
                final ServiceCall own = new HeldServiceCall(this.call.project(),
                        new ServiceCaller(this.call.caller().person(), ref.owner()), this.call.documents(),
                        this.call.extensions(), Services.none(), asked);
                return ((ServiceDefinition<S>) definition).open(new HeldServiceCall(this.call.project(),
                        this.call.caller(), this.call.documents(), this.call.extensions(),
                        new HeldServices(own, this.definitions, this.failures), asked), this.failures);
            }
        }
        return Optional.empty();
    }

    /**
     * Describes the services by their definitions.
     *
     * @return for example {@code Services[ServiceDefinition[acme.maps/spawns@1 1.0.0]]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Services" + this.definitions;
    }

    /**
     * Writes a failure to the platform logger.
     *
     * @param failure the failure
     */
    static void log(@NotNull final ServiceFailure failure) {
        LOG.log(System.Logger.Level.WARNING, failure.message(), failure.cause());
    }
}
