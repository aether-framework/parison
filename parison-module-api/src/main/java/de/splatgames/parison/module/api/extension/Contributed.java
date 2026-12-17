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

package de.splatgames.parison.module.api.extension;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.service.ServiceException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * One contribution to an extension point, with the module that contributed it, as its host sees it.
 *
 * <p>A host gets contributions from {@link Extensions#of(ExtensionPoint)} and calls them through
 * {@link #call(Function)}, which contains a failing contributor: what the extension throws is reported against the
 * contributor and turns into an empty result, so the host goes on with the other contributions. {@link #extension()}
 * gives the extension itself for a host that handles failures on its own.
 *
 * <h2>Failures</h2>
 * {@link #call(Function)} catches every {@link RuntimeException} and every {@link LinkageError}, such as the
 * {@link NoClassDefFoundError} of a contributor built against another version of the host's API, and passes it to
 * the contribution's listener. The default listener writes a warning that names the contributor and the point to
 * {@link System#getLogger(String) the platform logger}; a host that reports failures to people sets its own with
 * {@link #reportingTo(Consumer)}. Other errors, such as {@link OutOfMemoryError}, are not caught. A
 * {@link ServiceException} also gives an empty result, but is not passed to the listener: it means a service of another
 * module failed while the extension used it, and that failure has already been reported against the module that
 * publishes the service.
 *
 * <p>Instances are immutable and thread-safe as far as the extension and the listener are.
 *
 * @param <T> the type of the extension point
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Extensions
 * @see ContributionFailure
 */
public final class Contributed<T> {

    /**
     * Writes the failures of contributions that have no listener of their own.
     */
    private static final System.Logger LOG = System.getLogger(Contributed.class.getName());

    /**
     * The point the extension is contributed to.
     */
    @NotNull
    private final ExtensionPoint<T> point;

    /**
     * The module that contributed the extension.
     */
    @NotNull
    private final ModuleId contributor;

    /**
     * The extension.
     */
    @NotNull
    private final T extension;

    /**
     * Receives the failures of {@link #call(Function)}.
     */
    @NotNull
    private final Consumer<? super ContributionFailure> listener;

    /**
     * Creates a contribution.
     *
     * @param point       the point
     * @param contributor the contributing module
     * @param extension   the extension, checked to be of the point's type
     * @param listener    receives the failures
     */
    private Contributed(@NotNull final ExtensionPoint<T> point,
                        @NotNull final ModuleId contributor,
                        @NotNull final T extension,
                        @NotNull final Consumer<? super ContributionFailure> listener) {
        this.point = point;
        this.contributor = contributor;
        this.extension = extension;
        this.listener = listener;
    }

    /**
     * Returns a contribution whose failures go to the platform logger.
     *
     * <p>Parison creates the contributions of installed modules; a host's tests create them to call the host with
     * contributions of modules they do not load, see {@link Extensions#from(java.util.Collection)}.
     *
     * @param <T>         the type of the point
     * @param point       the point the extension is contributed to
     * @param contributor the module that contributes it
     * @param extension   the extension
     * @return the contribution
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code extension} is not an instance of the point's type
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <T> Contributed<T> of(@NotNull final ExtensionPoint<T> point,
                                        @NotNull final ModuleId contributor,
                                        @NotNull final T extension) {
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(contributor, "contributor");
        Objects.requireNonNull(extension, "extension");
        if (!point.type().isInstance(extension)) {
            throw new IllegalArgumentException("The contribution of " + contributor + " to " + point.id() + " is a "
                    + extension.getClass().getName() + ", not a " + point.type().getName());
        }
        return new Contributed<>(point, contributor, extension, Contributed::log);
    }

    /**
     * Returns the point the extension is contributed to.
     *
     * @return the point
     */
    @NotNull
    public ExtensionPoint<T> point() {
        return this.point;
    }

    /**
     * Returns the module that contributed the extension.
     *
     * @return the contributor's id
     */
    @NotNull
    public ModuleId contributor() {
        return this.contributor;
    }

    /**
     * Returns the extension itself, for a host that contains its failures on its own.
     *
     * @return the extension
     */
    @NotNull
    public T extension() {
        return this.extension;
    }

    /**
     * Calls the extension and contains its failure.
     *
     * @param <R>  the result type
     * @param call what to do with the extension, for example {@code SpawnKind::label}
     * @return the result; empty if {@code call} returns {@code null} or throws, in which case the failure has been
     *         reported to the listener
     * @throws NullPointerException if {@code call} is {@code null}
     */
    @NotNull
    public <R> Optional<R> call(@NotNull final Function<? super T, ? extends R> call) {
        Objects.requireNonNull(call, "call");
        try {
            return Optional.ofNullable(call.apply(this.extension));
        } catch (final ServiceException failure) {
            // The host of a service the extension used failed, and was blamed when it did; the contributor was not.
            return Optional.empty();
        } catch (final RuntimeException | LinkageError failure) {
            this.listener.accept(new ContributionFailure(this.contributor, this.point.id(), failure));
            return Optional.empty();
        }
    }

    /**
     * Returns a copy of the contribution that reports its failures to another listener.
     *
     * @param failures receives the failures of {@link #call(Function)}, on the calling thread; it must not throw
     * @return the copy
     * @throws NullPointerException if {@code failures} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Contributed<T> reportingTo(@NotNull final Consumer<? super ContributionFailure> failures) {
        Objects.requireNonNull(failures, "failures");
        return new Contributed<>(this.point, this.contributor, this.extension, failures);
    }

    /**
     * Describes the contribution by point and contributor.
     *
     * @return for example {@code Contributed[acme.maps/spawn-kinds@1 by acme.npc]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Contributed[" + this.point.id() + " by " + this.contributor + "]";
    }

    /**
     * Writes a failure to the platform logger.
     *
     * @param failure the failure
     */
    private static void log(@NotNull final ContributionFailure failure) {
        LOG.log(System.Logger.Level.WARNING, failure.message(), failure.cause());
    }
}
