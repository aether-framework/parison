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

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A service a module publishes: its reference, its version and the provider that creates it for each call.
 *
 * <p>{@link ModuleDefinition#services()} lists the services a module publishes with
 * {@link ModuleSpec#service(ServiceRef, String, ServiceProvider)}; a dependent's tests create one with
 * {@link #of(ServiceRef, String, ServiceProvider)} to hand its code a fake service through
 * {@link Services#of(ServiceCall, java.util.Collection)}.
 *
 * <h2>Version</h2>
 * The version is a {@link SemanticVersion} whose major is the reference's major: {@code 1.2.0} for a service whose
 * id ends in {@code @1}. The minor rises with every addition a caller may rely on, so a caller states the range it
 * needs, such as {@code ^1.2}, and finds nothing on a host whose service is older.
 *
 * <p>Instances are immutable and thread-safe as far as the provider is.
 *
 * @param <S> the interface of the service
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServiceRef
 */
public final class ServiceDefinition<S> {

    /**
     * The reference of the service.
     */
    @NotNull
    private final ServiceRef<S> ref;

    /**
     * The version of the service.
     */
    @NotNull
    private final SemanticVersion version;

    /**
     * Creates the service for each call.
     */
    @NotNull
    private final ServiceProvider<? extends S> provider;

    /**
     * Creates a definition from checked parts.
     *
     * @param ref      the reference
     * @param version  the checked version
     * @param provider the provider
     */
    private ServiceDefinition(@NotNull final ServiceRef<S> ref,
                              @NotNull final SemanticVersion version,
                              @NotNull final ServiceProvider<? extends S> provider) {
        this.ref = ref;
        this.version = version;
        this.provider = provider;
    }

    /**
     * Returns the definition of a service.
     *
     * @param <S>      the interface of the service
     * @param ref      the reference
     * @param version  the version, {@code MAJOR.MINOR} or {@code MAJOR.MINOR.PATCH}, whose major is the reference's
     * @param provider creates the service for each call; not called here
     * @return the definition
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code version} is not a version or its major is not the reference's
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <S> ServiceDefinition<S> of(@NotNull final ServiceRef<S> ref,
                                              @NotNull final String version,
                                              @NotNull final ServiceProvider<? extends S> provider) {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(provider, "provider");
        final SemanticVersion parsed = parse(version);
        if (parsed.major() != ref.major()) {
            throw new IllegalArgumentException("The service " + ref.id() + " is published in version " + version
                    + "; its version starts with its major, " + ref.major());
        }
        return new ServiceDefinition<>(ref, parsed, provider);
    }

    /**
     * Returns the reference of the service.
     *
     * @return the reference
     */
    @NotNull
    public ServiceRef<S> ref() {
        return this.ref;
    }

    /**
     * Returns the version of the service.
     *
     * @return the version, whose major is the reference's
     */
    @NotNull
    public SemanticVersion version() {
        return this.version;
    }

    /**
     * Creates the service for one call and guards it.
     *
     * <p>The provider runs once. When it throws a {@link RuntimeException}, a {@link LinkageError} or a
     * {@link StackOverflowError}, returns
     * {@code null} or returns an object that does not implement the interface, the failure goes to {@code failures}
     * and the result is empty. Otherwise the result is a guard that implements the interface, forwards every call to
     * the service and contains it: a failing call is reported to {@code failures} and answered with an empty value
     * where the return type has one, or with a {@link ServiceException}.
     *
     * @param call     the project, the caller and the host's documents the caller's person may see
     * @param failures receives every failure of the provider and of the service, on the calling thread, each blamed
     *                 on the publishing module; it must not throw
     * @return the guarded service, or empty if the provider failed
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<S> open(@NotNull final ServiceCall call, @NotNull final Consumer<? super ServiceFailure> failures) {
        return this.open(call, failures, () -> true);
    }

    /**
     * Creates the service for one call and guards it, for as long as the call is active.
     *
     * <p>As {@link #open(ServiceCall, Consumer)}, but the guard, and everything it hands out, works only while
     * {@code active} answers {@code true}, such as during the export the call belongs to and on its thread. After that
     * every call throws an {@link IllegalStateException}: a caller that kept the service gets no data of a call that
     * ended, such as another person's documents.
     *
     * @param call     the project, the caller and the host's documents the caller's person may see
     * @param failures receives every failure of the provider and of the service, on the calling thread, each blamed
     *                 on the publishing module; it must not throw
     * @param active   tells whether the call is still active; asked before every call of the guard
     * @return the guarded service, or empty if the provider failed
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<S> open(@NotNull final ServiceCall call,
                            @NotNull final Consumer<? super ServiceFailure> failures,
                            @NotNull final BooleanSupplier active) {
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(failures, "failures");
        Objects.requireNonNull(active, "active");
        final Object service;
        try {
            service = this.provider.open(call);
        } catch (final RuntimeException | LinkageError | StackOverflowError failure) {
            failures.accept(new ServiceFailure(this.ref.owner(), this.ref.id(), "open", failure));
            return Optional.empty();
        }
        if (service == null) {
            failures.accept(new ServiceFailure(this.ref.owner(), this.ref.id(), "open",
                    new NullPointerException("the provider returned null")));
            return Optional.empty();
        }
        if (!this.ref.type().isInstance(service)) {
            failures.accept(new ServiceFailure(this.ref.owner(), this.ref.id(), "open", new ClassCastException(
                    "the provider returned a " + service.getClass().getName() + ", not a "
                            + this.ref.type().getName())));
            return Optional.empty();
        }
        return Optional.of(ServiceGuard.guard(this.ref.type(), service, this.ref.owner(), this.ref.id(), failures,
                active));
    }

    /**
     * Describes the definition by its reference and version.
     *
     * @return for example {@code ServiceDefinition[acme.maps/spawns@1 1.2.0]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ServiceDefinition[" + this.ref.id() + " " + this.version + "]";
    }

    /**
     * Parses a service version, which may leave out the patch.
     *
     * @param version the text
     * @return the version
     * @throws IllegalArgumentException if the text is not a version
     */
    @NotNull
    private static SemanticVersion parse(@NotNull final String version) {
        final long dots = version.chars().filter(character -> character == '.').count();
        return SemanticVersion.parse(dots == 1 ? version + ".0" : version);
    }
}
