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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.view.ContributedViewFormat;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.format.view.ViewFormat;
import de.splatgames.parison.module.api.payload.PayloadContribution;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.version.VersionRange;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A declared integration of a module: the target module and the supplier that creates the integration.
 *
 * <p>{@link ModuleDefinition#integrations()} lists them. Creating the definition never calls the supplier; only
 * {@link #run(ModuleId, ModulePresence)} does, and the server calls it only when the target loaded.
 *
 * <h2>Checks of {@code run}</h2>
 * Each contribution is checked against the target's {@link ModulePresence}:
 * <ul>
 *   <li>the point belongs to the target;</li>
 *   <li>the target declares a point of that id; if it declares the same name only with other majors, the reason
 *       names them;</li>
 *   <li>the point has the type the target declared, the same {@link Class}, and the extension is an instance of
 *       it.</li>
 * </ul>
 * A contribution that fails a check is refused with a reason; the others are kept. A supplier or {@code define} that
 * throws a {@link RuntimeException} or a {@link LinkageError}, or a supplier that returns {@code null}, fails the
 * whole integration.
 *
 * <p>Instances are immutable and thread-safe as far as the supplier is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleIntegration
 * @see ModuleSpec#integration(ModuleId, Supplier)
 */
public final class IntegrationDefinition {

    /**
     * The form of the range a view format names: a caret range of a major, or of a major and a minor.
     */
    @NotNull
    private static final Pattern VIEW_RANGE = Pattern.compile("\\^(0|[1-9][0-9]{0,8})(\\.(0|[1-9][0-9]{0,8}))?");

    /**
     * The module the integration talks to.
     */
    @NotNull
    private final ModuleId target;

    /**
     * Creates the integration.
     */
    @NotNull
    private final Supplier<? extends ModuleIntegration> integration;

    /**
     * Creates a definition.
     *
     * @param target      the target module
     * @param integration the supplier of the integration
     */
    private IntegrationDefinition(@NotNull final ModuleId target,
                                  @NotNull final Supplier<? extends ModuleIntegration> integration) {
        this.target = target;
        this.integration = integration;
    }

    /**
     * Returns the definition of an integration.
     *
     * @param target      the module the integration talks to
     * @param integration creates the integration; not called here
     * @return the definition
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static IntegrationDefinition of(@NotNull final ModuleId target,
                                           @NotNull final Supplier<? extends ModuleIntegration> integration) {
        return new IntegrationDefinition(Objects.requireNonNull(target, "target"),
                Objects.requireNonNull(integration, "integration"));
    }

    /**
     * Returns the module the integration talks to.
     *
     * @return the target's id
     */
    @NotNull
    public ModuleId target() {
        return this.target;
    }

    /**
     * Creates the integration by calling its supplier, without running it.
     *
     * <p>{@link #run(ModuleId, ModulePresence)} is what the server calls; this method is for tools that run an
     * integration against a specification of their own, such as the test kit.
     *
     * @return a new integration
     * @throws IllegalStateException if the supplier returns {@code null}
     */
    @NotNull
    public ModuleIntegration create() {
        final ModuleIntegration created = this.integration.get();
        if (created == null) {
            throw new IllegalStateException("The supplier of the integration with " + this.target
                    + " returned null");
        }
        return created;
    }

    /**
     * Creates the integration, runs its {@code define} against the target and checks every contribution.
     *
     * @param contributor the id of the module that declares the integration
     * @param target      the target as it loaded
     * @return the accepted contributions and the reasons for the refused ones, or the failure of the integration
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code target} is not the module the integration names
     */
    @NotNull
    public IntegrationOutcome run(@NotNull final ModuleId contributor, @NotNull final ModulePresence target) {
        return this.run(contributor, null, target);
    }

    /**
     * Creates the integration, runs its {@code define} against the target and checks every contribution, also
     * against the payloads the contributor declares.
     *
     * <p>A contribution that is a {@link de.splatgames.parison.module.api.payload.PayloadContribution} is refused
     * when its payload type belongs to another module, when its data version is not the declared current version, or
     * when neither the contributor nor the contribution declares the payload type. A type that only the contribution
     * {@linkplain de.splatgames.parison.module.api.payload.PayloadContribution#declaration() declares} is in
     * {@link IntegrationOutcome#payloads()}.
     *
     * @param contributor the module that declares the integration
     * @param target      the target as it loaded
     * @return the accepted contributions and the reasons for the refused ones, or the failure of the integration
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code target} is not the module the integration names
     * @since 0.1.0
     */
    @NotNull
    public IntegrationOutcome run(@NotNull final ModuleDefinition contributor, @NotNull final ModulePresence target) {
        Objects.requireNonNull(contributor, "contributor");
        return this.run(contributor.id(), contributor.payloads(), target);
    }

    /**
     * Runs the integration.
     *
     * @param contributor the id of the contributing module
     * @param payloads    the payloads the contributor declares, or {@code null} to skip the payload check
     * @param target      the target as it loaded
     * @return the outcome
     */
    @NotNull
    private IntegrationOutcome run(@NotNull final ModuleId contributor,
                                   @Nullable final List<PayloadDefinition> payloads,
                                   @NotNull final ModulePresence target) {
        Objects.requireNonNull(contributor, "contributor");
        Objects.requireNonNull(target, "target");
        if (!target.id().equals(this.target)) {
            throw new IllegalArgumentException("The integration talks to " + this.target + ", not to " + target.id());
        }
        final Recorder spec = new Recorder(contributor, payloads, target);
        try {
            final ModuleIntegration created = this.integration.get();
            if (created == null) {
                return failed("its supplier returned null");
            }
            created.define(spec);
        } catch (final RuntimeException | LinkageError failure) {
            return failed(failure.toString());
        } finally {
            spec.closed = true;
        }
        return new IntegrationOutcome(spec.accepted, spec.refused, Optional.empty(), spec.formats, spec.viewFormats,
                List.copyOf(spec.brought.values()));
    }

    /**
     * Describes the definition by its target.
     *
     * @return for example {@code IntegrationDefinition[acme.maps]}
     */
    @NotNull
    @Override
    public String toString() {
        return "IntegrationDefinition[" + this.target + "]";
    }

    /**
     * Returns the outcome of a failed integration.
     *
     * @param reason why it failed
     * @return the outcome
     */
    @NotNull
    private static IntegrationOutcome failed(@NotNull final String reason) {
        return new IntegrationOutcome(List.of(), List.of(), Optional.of(reason));
    }

    /**
     * Records and checks the contributions of one run.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Recorder implements IntegrationSpec {

        /**
         * The module that contributes.
         */
        @NotNull
        private final ModuleId contributor;

        /**
         * The payloads the contributor declares, or {@code null} when they are not known.
         */
        @Nullable
        private final List<PayloadDefinition> payloads;

        /**
         * The target as it loaded.
         */
        @NotNull
        private final ModulePresence target;

        /**
         * The accepted contributions in order.
         */
        @NotNull
        private final List<Contributed<?>> accepted = new ArrayList<>();

        /**
         * The reasons for refused contributions in order.
         */
        @NotNull
        private final List<String> refused = new ArrayList<>();

        /**
         * The accepted formats in order.
         */
        @NotNull
        private final List<ContributedFormat<?>> formats = new ArrayList<>();

        /**
         * The accepted formats for export views, in contribution order.
         */
        @NotNull
        private final List<ContributedViewFormat<?>> viewFormats = new ArrayList<>();

        /**
         * The payload types accepted contributions declare themselves, by type, in contribution order.
         */
        @NotNull
        private final Map<PayloadType, PayloadDefinition> brought = new LinkedHashMap<>();

        /**
         * Set when {@code define} has returned.
         */
        private boolean closed;

        /**
         * Creates the recorder of one run.
         *
         * @param contributor the contributing module
         * @param payloads    the payloads the contributor declares, or {@code null} when they are not known
         * @param target      the target
         */
        Recorder(@NotNull final ModuleId contributor,
                 @Nullable final List<PayloadDefinition> payloads,
                 @NotNull final ModulePresence target) {
            this.contributor = contributor;
            this.payloads = payloads;
            this.target = target;
        }

        /**
         * Returns the target.
         *
         * @return the target as it loaded
         */
        @NotNull
        @Override
        public ModulePresence target() {
            return this.target;
        }

        /**
         * Checks and records a contribution.
         *
         * @param <T>       the type of the point
         * @param point     the point
         * @param extension the contribution
         * @return this recorder
         */
        @NotNull
        @Override
        public <T> IntegrationSpec contribute(@NotNull final ExtensionPoint<T> point, @NotNull final T extension) {
            Objects.requireNonNull(point, "point");
            Objects.requireNonNull(extension, "extension");
            if (this.closed) {
                throw new IllegalStateException("The integration specification is only valid during "
                        + "define(IntegrationSpec); do not keep it");
            }
            final String problem = this.problem(point, extension);
            if (problem == null) {
                this.accepted.add(Contributed.of(point, this.contributor, extension));
            } else {
                this.refused.add(problem);
            }
            return this;
        }

        /**
         * Checks and records a contributed format.
         *
         * @param <T>     the content type
         * @param type    the target's document type
         * @param version the data version the format was written for
         * @param format  the format
         * @return this recorder
         */
        @NotNull
        @Override
        public <T> IntegrationSpec contributeFormat(@NotNull final DocumentType<T> type,
                                                    @NotNull final DataVersion version,
                                                    @NotNull final DocumentFormat<T> format) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(format, "format");
            if (this.closed) {
                throw new IllegalStateException("The integration specification is only valid during "
                        + "define(IntegrationSpec); do not keep it");
            }
            final String problem = this.formatProblem(type, version, format);
            if (problem != null) {
                this.refused.add(problem);
                return this;
            }
            try {
                this.formats.add(ContributedFormat.of(type, version, this.contributor, format));
            } catch (final IllegalArgumentException failure) {
                this.refused.add("The format contributed to " + type.id() + " was refused: " + failure.getMessage());
            }
            return this;
        }

        /**
         * Records a format for an export view of the target, or refuses it with a reason.
         *
         * @param <V>    the view record
         * @param view   the target's export view
         * @param range  the versions of the view the format was written for
         * @param format the format
         * @return this recorder
         */
        @NotNull
        @Override
        public <V extends Record> IntegrationSpec contributeViewFormat(@NotNull final ExportViewRef<?, V> view,
                                                                       @NotNull final String range,
                                                                       @NotNull final ViewFormat<V> format) {
            Objects.requireNonNull(view, "view");
            Objects.requireNonNull(range, "range");
            Objects.requireNonNull(format, "format");
            if (this.closed) {
                throw new IllegalStateException("The integration specification is only valid during "
                        + "define(IntegrationSpec); do not keep it");
            }
            final String problem = this.viewFormatProblem(view, range, format);
            if (problem == null) {
                this.viewFormats.add(new ContributedViewFormat<>(this.contributor, view, VersionRange.parse(range),
                        format));
            } else {
                this.refused.add(problem);
            }
            return this;
        }

        /**
         * Checks a format contributed for an export view against the target.
         *
         * <p>The checks run in the order a module author fixes them: the format itself, whose view it is, the range as
         * written, the view the target declares, and last the names already taken.
         *
         * @param view   the target's export view
         * @param range  the versions of the view the format was written for
         * @param format the format
         * @return the reason to refuse it, or {@code null} if it fits
         */
        @Nullable
        private String viewFormatProblem(@NotNull final ExportViewRef<?, ?> view,
                                         @NotNull final String range,
                                         @NotNull final ViewFormat<?> format) {
            final String name;
            final List<String> problems;
            try {
                name = format.name();
                problems = ModuleDefinition.formatProblems(format, view.type());
            } catch (final RuntimeException | LinkageError failure) {
                return "The format contributed to the export view " + view.id() + " was refused: it failed while it "
                        + "was checked: " + failure;
            }
            final String what = "The format " + name + " contributed to the export view " + view.id();
            if (!view.type().module().equals(this.target.id())) {
                return what + " was refused: the view belongs to " + view.type().module() + ", not to "
                        + this.target.id() + ", the module this integration talks to";
            }
            final ModulePresence.Document document = this.target.document(view.type().name()).orElse(null);
            final String target = this.target.displayName() + " " + this.target.version();
            if (document == null) {
                return what + " was refused: " + target + " declares no document type " + view.type().id();
            }
            if (!problems.isEmpty()) {
                return what + " was refused: " + problems.getFirst();
            }
            if (!VIEW_RANGE.matcher(range).matches()) {
                return what + " was refused: \"" + range + "\" is not a range of view versions; write ^<major> or "
                        + "^<major>.<minor>, for example ^1";
            }
            final ModulePresence.View declared = document.views().stream()
                    .filter(each -> each.ref().name().equals(view.name())).findFirst().orElse(null);
            if (declared == null) {
                return what + " was refused: " + target + " declares no export view " + view.id();
            }
            if (declared.ref().major() != view.major()) {
                return what + " was refused: " + target + " declares the export view " + view.id() + " in major "
                        + declared.ref().major() + ", not " + view.major();
            }
            if (!declared.ref().equals(view)) {
                return what + " was refused: " + target + " declares the export view " + view.id() + " with the "
                        + "record " + declared.ref().view().getName() + ", not " + view.view().getName()
                        + "; build the format against the module's API";
            }
            if (!VersionRange.parse(range).matches(declared.version())) {
                return what + " was refused: " + target + " offers the view in version " + declared.version()
                        + ", outside the range " + range + " the format was written for";
            }
            if (document.formats().contains(name)) {
                return what + " was refused: " + target + " has a format " + name + " for " + view.type().id()
                        + " already; give the contributed format another name";
            }
            for (final ContributedViewFormat<?> earlier : this.viewFormats) {
                if (earlier.view().equals(view) && earlier.format().name().equals(name)) {
                    return what + " was refused: the integration contributes it twice";
                }
            }
            return null;
        }

        /**
         * Checks a contributed format against the target.
         *
         * @param type    the target's document type
         * @param version the data version the format was written for
         * @param format  the format
         * @return the reason to refuse it, or {@code null} if it fits
         */
        @Nullable
        private String formatProblem(@NotNull final DocumentType<?> type,
                                     @NotNull final DataVersion version,
                                     @NotNull final DocumentFormat<?> format) {
            final String name;
            final List<String> problems;
            try {
                name = format.name();
                problems = ModuleDefinition.formatProblems(format, type);
            } catch (final RuntimeException | LinkageError failure) {
                return "The format contributed to " + type.id() + " was refused: it failed while it was checked: "
                        + failure;
            }
            final String what = "The format " + name + " contributed to " + type.id();
            if (!type.module().equals(this.target.id())) {
                return what + " was refused: the type belongs to " + type.module() + ", not to " + this.target.id()
                        + ", the module this integration talks to";
            }
            final Optional<ModulePresence.Document> declared = this.target.document(type.name());
            if (declared.isEmpty()) {
                return what + " was refused: " + this.target.displayName() + " " + this.target.version()
                        + " declares no document type " + type.id();
            }
            final Class<?> valueType = declared.get().type().valueType();
            if (valueType != type.valueType()) {
                return what + " was refused: it names the content class " + type.valueType().getName() + " from "
                        + "another class loader or version than " + this.target.id() + " declares; depend on the API "
                        + "of " + this.target.id() + " with provided scope instead of bundling it";
            }
            if (!declared.get().version().equals(version)) {
                return what + " was refused: it was written for data version " + version.getVersion() + " of "
                        + type.id() + ", but " + this.target.displayName() + " " + this.target.version()
                        + " keeps its documents in version " + declared.get().version().getVersion() + "; update "
                        + this.contributor + " to a version built for it";
            }
            if (!problems.isEmpty()) {
                return what + " was refused: " + String.join("; ", problems);
            }
            if (declared.get().formats().contains(name)) {
                return what + " was refused: " + this.target.displayName() + " has a format " + name + " of its own "
                        + "for " + type.id() + "; give the contributed format another name";
            }
            for (final ContributedFormat<?> earlier : this.formats) {
                if (earlier.type().equals(type) && earlier.name().equals(name)) {
                    return what + " was refused: the integration contributes a format " + name + " to " + type.id()
                            + " twice";
                }
            }
            return null;
        }

        /**
         * Checks a contribution against the target.
         *
         * @param point     the point
         * @param extension the contribution
         * @return the reason to refuse it, or {@code null} if it fits
         */
        @Nullable
        private String problem(@NotNull final ExtensionPoint<?> point, @NotNull final Object extension) {
            final String what = "The contribution to " + point.id();
            if (!point.owner().equals(this.target.id())) {
                return what + " was refused: the point belongs to " + point.owner() + ", not to "
                        + this.target.id() + ", the module this integration talks to";
            }
            final Optional<ExtensionPoint<?>> declared = this.target.find(point.id());
            if (declared.isEmpty()) {
                final List<String> majors = this.target.extensionPoints().stream()
                        .filter(other -> other.name().equals(point.name())).map(ExtensionPoint::id).toList();
                if (majors.isEmpty()) {
                    return what + " was refused: " + this.target.displayName() + " " + this.target.version()
                            + " declares no extension point " + point.id();
                }
                return what + " was refused: " + this.target.displayName() + " " + this.target.version()
                        + " offers " + String.join(", ", majors) + "; update " + this.contributor
                        + " to a version built for it";
            }
            final Class<?> type = declared.get().type();
            if (type != point.type()) {
                return what + " was refused: it names the type " + point.type().getName() + " from another class "
                        + "loader or version than " + this.target.id() + " declares; depend on the API of "
                        + this.target.id() + " with provided scope instead of bundling it";
            }
            if (!type.isInstance(extension)) {
                return what + " was refused: it is a " + extension.getClass().getName() + ", not a "
                        + type.getName();
            }
            if (this.payloads != null && extension instanceof final PayloadContribution carried) {
                return this.payloadProblem(what, carried);
            }
            return null;
        }

        /**
         * Checks a contribution that carries payloads against the payloads the contributor declares.
         *
         * @param what    the start of the reason
         * @param carried the contribution
         * @return the reason to refuse it, or {@code null} if it fits
         */
        @Nullable
        private String payloadProblem(@NotNull final String what, @NotNull final PayloadContribution carried) {
            final PayloadType payload = carried.type();
            if (!payload.module().equals(this.contributor)) {
                return what + " was refused: its payload type " + payload.id() + " belongs to " + payload.module()
                        + ", not to " + this.contributor;
            }
            final PayloadDefinition known = Stream.concat(Objects.requireNonNull(this.payloads).stream(),
                    this.brought.values().stream()).filter(definition -> definition.type().equals(payload))
                    .findFirst().orElse(null);
            final PayloadDefinition declared = known != null ? known : carried.declaration().orElse(null);
            if (declared == null) {
                return what + " was refused: " + this.contributor + " declares no payload type " + payload.id()
                        + "; declare it with ModuleSpec.payload";
            }
            if (known == null) {
                final String problem = declarationProblem(payload, declared);
                if (problem != null) {
                    return what + " was refused: " + problem;
                }
            }
            final DataVersion current = declared.current();
            if (!carried.version().equals(current)) {
                return what + " was refused: it writes " + payload.id() + " in data version "
                        + carried.version().getVersion() + ", but " + this.contributor + " declares the payload in "
                        + "version " + current.getVersion() + "; pass the declared current version";
            }
            if (known == null) {
                this.brought.put(payload, declared);
            }
            return null;
        }

        /**
         * Checks a declaration a contribution brings by the rules of {@code ModuleSpec.payload}.
         *
         * @param payload  the payload type of the contribution
         * @param declared the declaration
         * @return the first problem, or {@code null} if it is valid
         */
        @Nullable
        private static String declarationProblem(@NotNull final PayloadType payload,
                                                 @NotNull final PayloadDefinition declared) {
            if (!declared.type().equals(payload)) {
                return "it declares the payload type " + declared.type().id() + ", but stands for " + payload.id();
            }
            final List<String> problems = ModuleDefinition.payloadProblems(declared);
            return problems.isEmpty() ? null : problems.getFirst();
        }
    }
}
