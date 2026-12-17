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

import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.version.VersionRange;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The services of other modules that the calling code may use in the project at hand.
 *
 * <p>Module code gets a {@code Services} from the context Parison passes it, such as
 * {@link FormatContext#services()} when a document is exported, and asks it for a service each time it needs one,
 * stating the versions it was written for:
 * {@snippet lang=java id=findService :
 * final Optional<Spawns> spawns = context.services().find(MapsApi.SPAWNS, "^1.0");
 * final int count = spawns.map(service -> service.ofKind("NPC").size()).orElse(0);
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li><b>Absence is normal.</b> {@link #find(ServiceRef, String)} is empty when the publishing module is not
 *       installed, is turned off in the project, publishes no service of that id, publishes it with another
 *       interface class (one bundled instead of depended on with {@code provided} scope), in a version outside the
 *       range, or when creating the service failed. A caller works on without it.</li>
 *   <li><b>Bound to the call.</b> The service answers for the project of the context and for the person on whose
 *       behalf the code runs: documents the person may not see behave as if they did not exist. Ask again for every
 *       use instead of keeping a service beyond the context.</li>
 *   <li><b>Contained.</b> The result is a guard, not the host's object. A failure of the host is reported against the
 *       host and answered with an empty value, or with a {@link ServiceException} where the return type has none;
 *       what the host returns is copied before the caller sees it.</li>
 *   <li><b>Code that names the host's API.</b> The reference is a constant of the host's API, which is missing when
 *       the host is not installed. Name it only in code that runs when the host is there, such as code an integration
 *       with the host creates, as for any use of another module's API.</li>
 * </ul>
 *
 * <p>Implementations are thread-safe. Parison implements the interface; a dependent's tests use
 * {@link #of(ServiceCall, Collection)} or {@link #none()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServiceRef
 * @see ServiceDefinition
 */
@ApiStatus.NonExtendable
public interface Services {

    /**
     * Returns a service in a version the caller accepts.
     *
     * @param <S>   the interface of the service
     * @param ref   the service, a constant of the host's API
     * @param range the versions the caller works with, in the syntax of
     *              {@link VersionRange}, for example {@code ^1.2} for 1.2 or any later 1.x
     * @return the guarded service, or empty as the class comment describes
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code range} is not a version range
     */
    @NotNull
    <S> Optional<S> find(@NotNull final ServiceRef<S> ref, @NotNull final String range);

    /**
     * Returns a service in any version of the reference's major.
     *
     * @param <S> the interface of the service
     * @param ref the service, a constant of the host's API
     * @return the guarded service, or empty as the class comment describes
     * @throws NullPointerException if {@code ref} is {@code null}
     */
    @NotNull
    default <S> Optional<S> find(@NotNull final ServiceRef<S> ref) {
        Objects.requireNonNull(ref, "ref");
        return this.find(ref, "^" + ref.major() + ".0.0");
    }

    /**
     * Returns services without any service.
     *
     * @return services whose {@link #find(ServiceRef, String)} is always empty
     */
    @NotNull
    @Contract(pure = true)
    static Services none() {
        return new HeldServices(null, List.of(), HeldServices::log);
    }

    /**
     * Returns services that open the given definitions for one call, for a dependent's tests: a fake service of the
     * host the code under test asks for.
     *
     * <p>The services behave as Parison's: a version outside the range or another interface class finds nothing, the
     * provider runs on every {@link #find(ServiceRef, String)}, and its failures and those of the service are written
     * to {@link System#getLogger(String) the platform logger}.
     *
     * @param call        the call every provider receives
     * @param definitions the services, each id once; copied
     * @return the services
     * @throws NullPointerException if an argument is {@code null} or {@code definitions} contains {@code null}
     * @throws IllegalArgumentException if two definitions share an id
     */
    @NotNull
    @Contract("_, _ -> new")
    static Services of(@NotNull final ServiceCall call,
                       @NotNull final Collection<? extends ServiceDefinition<?>> definitions) {
        return of(call, definitions, HeldServices::log);
    }

    /**
     * Returns services that open the given definitions for one call and report their failures.
     *
     * @param call        the call every provider receives
     * @param definitions the services, each id once; copied
     * @param failures    receives the failures of the providers and the services, on the calling thread; it must not
     *                    throw
     * @return the services
     * @throws NullPointerException if an argument is {@code null} or {@code definitions} contains {@code null}
     * @throws IllegalArgumentException if two definitions share an id
     */
    @NotNull
    @Contract("_, _, _ -> new")
    static Services of(@NotNull final ServiceCall call,
                       @NotNull final Collection<? extends ServiceDefinition<?>> definitions,
                       @NotNull final Consumer<? super ServiceFailure> failures) {
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(failures, "failures");
        return new HeldServices(call, List.copyOf(Objects.requireNonNull(definitions, "definitions")), failures);
    }
}
