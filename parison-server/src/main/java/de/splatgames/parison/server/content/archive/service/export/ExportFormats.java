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

package de.splatgames.parison.server.content.archive.service.export;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.view.ContributedViewFormat;
import de.splatgames.parison.module.api.format.view.ExportViewDefinition;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.archive.service.ArchiveService;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides which formats a document type goes out in: the formats a project can choose from, the formats an export
 * writes, and whether chosen formats would write over each other.
 *
 * <h2>The rules</h2>
 * <ul>
 *   <li>A type <b>offers</b> its own module's formats in declaration order, then the formats other modules contribute
 *       to it, in load order, then the formats other modules contribute for its export views, view by view in
 *       declaration order and within a view in load order. A name is offered once: a view format whose name an
 *       earlier format of the type already has is left out. In a project, a contributed format of either kind is
 *       <b>available</b> only while the project uses its contributing module.</li>
 *   <li>A type with no choice exports in its first own format, or as Parison's data only if it has none.</li>
 *   <li>A choice in a request is checked strictly: an unknown or unavailable format is refused with the reason.</li>
 *   <li>A choice saved in the project's settings is read leniently: a format that is not available now is left out,
 *       so a disabled or uninstalled contributor never fails an export; if that leaves nothing of a choice that named
 *       formats, the type exports in its first own format.</li>
 *   <li>Two chosen formats of one type <b>collide</b> when they would claim the same path beside each other: two
 *       one-file formats whose files end in the same extension, compared as entry names are, or two formats that
 *       write a directory or a file without extension. Collisions in a request or in settings being saved are refused
 *       with a typed problem. Saved settings that collide only since a module changed a format's shape keep the first
 *       of the colliding formats and leave out the later ones, with a warning in the log, so an export without a body
 *       never fails for them.</li>
 * </ul>
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportFormats {

    /**
     * Logs the formats saved settings leave out.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ExportFormats.class);

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ExportFormats() {
    }

    /**
     * Lists the formats a document type offers.
     *
     * @param definition the document type
     * @param registry   the installed modules
     * @return its own formats, then the contributed ones, then the view formats whose names are still free
     */
    @NotNull
    @Unmodifiable
    static List<Option> offered(@NotNull final DocumentDefinition<?> definition,
                                @NotNull final ModuleRegistry registry) {
        final List<Option> options = new ArrayList<>();
        final Set<String> names = new HashSet<>();
        for (final DocumentFormat<?> format : definition.formats()) {
            options.add(new Option(format, null));
            names.add(format.name());
        }
        for (final ContributedFormat<?> format : registry.contributedFormats(definition.type())) {
            options.add(new Option(format.format(), format));
            names.add(format.name());
        }
        for (final ExportViewDefinition<?, ?> view : definition.exportViews()) {
            for (final ContributedViewFormat<?> format : registry.contributedViewFormats(view.ref())) {
                if (names.add(format.format().name())) {
                    options.add(new Option(format.format(), null, ViewedFormat.of(view, format)));
                }
            }
        }
        return List.copyOf(options);
    }

    /**
     * Lists the formats a document type offers in a project.
     *
     * @param definition the document type
     * @param registry   the installed modules
     * @param enabled    the ids of the modules the project uses
     * @return its own formats, then the contributed ones whose contributor the project uses
     */
    @NotNull
    @Unmodifiable
    public static List<Option> available(@NotNull final DocumentDefinition<?> definition,
                                  @NotNull final ModuleRegistry registry,
                                  @NotNull final Set<ModuleId> enabled) {
        return offered(definition, registry).stream().filter(option -> option.contributor() == null
                || enabled.contains(option.contributor())).toList();
    }

    /**
     * Lists the document types of the modules a project uses.
     *
     * @param registry the installed modules
     * @param enabled  the ids of the modules the project uses
     * @return the types by id, {@code <module>:<type>}, in id order
     */
    @NotNull
    public static SortedMap<String, DocumentDefinition<?>> types(@NotNull final ModuleRegistry registry,
                                                          @NotNull final Set<ModuleId> enabled) {
        final SortedMap<String, DocumentDefinition<?>> types = new TreeMap<>();
        for (final ModuleId module : enabled) {
            registry.find(module).map(InstalledModule::definition).ifPresent(definition -> definition.documents()
                    .forEach(document -> types.put(document.type().id(), document)));
        }
        return types;
    }

    /**
     * Decides the formats an export writes for each document type of a project.
     *
     * @param types    the project's document types by id
     * @param saved    the project's saved choices, by type id; may name types and formats that are gone
     * @param explicit the request's choices, by type id; checked strictly
     * @param registry the installed modules
     * @param enabled  the ids of the modules the project uses
     * @return the formats per type id, in id order, each list in the order chosen
     * @throws ApiException with status 422 if an explicit choice names an unknown type, an unknown or unavailable
     *                      format or a format twice, or if the formats of a type collide (type format-collision)
     */
    @NotNull
    public static SortedMap<String, List<Option>> resolve(@NotNull final SortedMap<String, DocumentDefinition<?>> types,
                                                   @NotNull final Map<String, List<String>> saved,
                                                   @NotNull final Map<String, List<String>> explicit,
                                                   @NotNull final ModuleRegistry registry,
                                                   @NotNull final Set<ModuleId> enabled) {
        for (final String type : explicit.keySet()) {
            if (!types.containsKey(type)) {
                throw ApiException.invalid("The project has no document type " + type
                        + "; use <module>:<type>, for example core.translation:table");
            }
        }
        final SortedMap<String, List<Option>> chosen = new TreeMap<>();
        for (final Map.Entry<String, DocumentDefinition<?>> type : types.entrySet()) {
            final DocumentDefinition<?> definition = type.getValue();
            final List<Option> available = available(definition, registry, enabled);
            final List<Option> formats;
            if (explicit.containsKey(type.getKey())) {
                formats = strict(definition, Objects.requireNonNull(explicit.get(type.getKey())), available,
                        offered(definition, registry));
                requireNoCollision(type.getKey(), formats);
            } else if (saved.containsKey(type.getKey())) {
                formats = withoutCollisions(type.getKey(), lenient(definition,
                        Objects.requireNonNull(saved.get(type.getKey())), available));
            } else {
                formats = fallback(definition);
            }
            chosen.put(type.getKey(), formats);
        }
        return chosen;
    }

    /**
     * Checks the names of a type's formats in a request or a profile to save.
     *
     * @param definition the type
     * @param names      the format names
     * @param available  the formats it may name
     * @param offered    every format the type offers, to say why one is not available
     * @return the formats, in the order named
     * @throws ApiException with status 422 if a name is unknown, unavailable or named twice
     */
    @NotNull
    @Unmodifiable
    static List<Option> strict(@NotNull final DocumentDefinition<?> definition,
                               @NotNull final List<String> names,
                               @NotNull final List<Option> available,
                               @NotNull final List<Option> offered) {
        final String type = definition.type().id();
        final List<Option> formats = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (final String name : names) {
            if (name == null || !seen.add(name)) {
                throw ApiException.invalid("The document type " + type + " names the format " + name + " twice; "
                        + "name each format once");
            }
            final Optional<Option> found = find(available, name);
            if (found.isPresent()) {
                formats.add(found.get());
                continue;
            }
            final Optional<Option> elsewhere = find(offered, name);
            if (elsewhere.isPresent()) {
                throw ApiException.invalid("The format " + name + " of " + type + " comes from the module "
                        + elsewhere.get().contributor() + ", which the project does not use; turn the module on for "
                        + "the project or choose another format");
            }
            throw ApiException.invalid("The document type " + type + " has no format \"" + name + "\"; choose one "
                    + "of " + String.join(", ", available.stream().map(Option::name).toList()) + " or "
                    + ArchiveService.NO_FORMAT);
        }
        return List.copyOf(formats);
    }

    /**
     * Reads a saved choice: what is not available now is left out.
     *
     * @param definition the type
     * @param names      the saved format names
     * @param available  the formats available now
     * @return the formats; the type's first own format if the choice named formats and none of them is available
     */
    @NotNull
    @Unmodifiable
    private static List<Option> lenient(@NotNull final DocumentDefinition<?> definition,
                                        @NotNull final List<String> names,
                                        @NotNull final List<Option> available) {
        final List<Option> formats = new ArrayList<>();
        for (final String name : new LinkedHashSet<>(names)) {
            find(available, name).ifPresent(formats::add);
        }
        if (formats.isEmpty() && !names.isEmpty()) {
            return fallback(definition);
        }
        return List.copyOf(formats);
    }

    /**
     * Returns what a type without a choice exports in.
     *
     * @param definition the type
     * @return its first own format, or nothing if it has none
     */
    @NotNull
    @Unmodifiable
    private static List<Option> fallback(@NotNull final DocumentDefinition<?> definition) {
        return definition.formats().stream().findFirst().map(format -> List.of(new Option(format, null)))
                .orElse(List.of());
    }

    /**
     * Refuses formats of one type that would claim the same path.
     *
     * @param type    the type id, for the message
     * @param formats the formats
     * @throws ApiException with status 422 and type format-collision if two of them collide
     */
    static void requireNoCollision(@NotNull final String type, @NotNull final List<Option> formats) {
        final Map<String, Option> claimed = new HashMap<>();
        for (final Option option : formats) {
            final ExportShape shape = option.shape();
            final Option earlier = claimed.putIfAbsent(claim(shape), option);
            if (earlier != null) {
                throw ApiException.invalid(ProblemType.FORMAT_COLLISION, "The formats " + earlier.name() + " and "
                        + option.name() + " of " + type + " would both write " + what(earlier.shape())
                        + " beside each document; choose one of them");
            }
        }
    }

    /**
     * Leaves out each format that would claim the same path as one before it, for saved settings.
     *
     * @param type    the type id, for the log
     * @param formats the formats in the order chosen
     * @return the formats without the later of colliding ones
     */
    @NotNull
    @Unmodifiable
    static List<Option> withoutCollisions(@NotNull final String type, @NotNull final List<Option> formats) {
        final Map<String, Option> claimed = new HashMap<>();
        final List<Option> kept = new ArrayList<>();
        for (final Option option : formats) {
            final Option earlier = claimed.putIfAbsent(claim(option.shape()), option);
            if (earlier == null) {
                kept.add(option);
            } else {
                LOG.warn("The saved export settings name the formats {} and {} of {}, which would both write {}; "
                        + "{} is left out until the settings are saved again", earlier.name(), option.name(), type,
                        what(earlier.shape()), option.name());
            }
        }
        return List.copyOf(kept);
    }

    /**
     * Returns the key of the path a shape claims beside a document, compared as entry names are.
     *
     * @param shape the shape
     * @return the key
     */
    @NotNull
    private static String claim(@NotNull final ExportShape shape) {
        return EntryNames.key("x" + (shape.isFile() ? shape.extension() : ""));
    }

    /**
     * Describes the path a shape claims.
     *
     * @param shape the shape
     * @return for example {@code <name>.csv} or {@code a directory <name>/}
     */
    @NotNull
    private static String what(@NotNull final ExportShape shape) {
        if (shape.isFile() && !shape.extension().isEmpty()) {
            return "<name>" + shape.extension();
        }
        return "a directory or file without extension named <name>";
    }

    /**
     * Finds a format by name.
     *
     * @param options the formats
     * @param name    the name
     * @return the format, or empty if none has the name
     */
    @NotNull
    private static Optional<Option> find(@NotNull final List<Option> options, @NotNull final String name) {
        return options.stream().filter(option -> option.name().equals(name)).findFirst();
    }

    /**
     * Turns a request's choice of one format per type into lists.
     *
     * @param formats the format per type id, {@code none} for Parison's data only; {@code null} for no choice
     * @return the formats per type id
     * @throws ApiException with status 422 if a value is {@code null}
     */
    @NotNull
    public static Map<String, List<String>> lists(@Nullable final Map<String, String> formats) {
        final Map<String, List<String>> lists = new HashMap<>();
        if (formats == null) {
            return lists;
        }
        for (final Map.Entry<String, String> choice : formats.entrySet()) {
            if (choice.getValue() == null) {
                throw ApiException.invalid("The document type " + choice.getKey() + " has no format \"null\"; name "
                        + "a format or " + ArchiveService.NO_FORMAT);
            }
            lists.put(choice.getKey(), ArchiveService.NO_FORMAT.equals(choice.getValue()) ? List.of()
                    : List.of(choice.getValue()));
        }
        return lists;
    }

    /**
     * One format a document type can go out in.
     *
     * @param format      the format; for a view format, the format of the view record, which never gets the stored
     *                    document
     * @param contributed the contribution to the type, or {@code null} for a format of the type's own module and for a
     *                    view format
     * @param viewed      the view format, or {@code null} for a format of the type itself
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Option(@NotNull DocumentFormat<?> format,
                         @Nullable ContributedFormat<?> contributed,
                         @Nullable ViewedFormat viewed) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if {@code format} is {@code null}
         * @throws IllegalArgumentException if both a contribution and a view format are given
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Option {
            Objects.requireNonNull(format, "format");
            if (contributed != null && viewed != null) {
                throw new IllegalArgumentException("A format is contributed to the type or for one of its views, "
                        + "not both");
            }
        }

        /**
         * Creates an option for a format of the type itself.
         *
         * @param format      the format
         * @param contributed the contribution, or {@code null} for a format of the type's own module
         */
        public Option(@NotNull final DocumentFormat<?> format, @Nullable final ContributedFormat<?> contributed) {
            this(format, contributed, null);
        }

        /**
         * Returns the format's name; a contributed format's as it said when contributed.
         *
         * @return the name
         */
        @NotNull
        public String name() {
            if (this.viewed != null) {
                return this.viewed.name();
            }
            return this.contributed == null ? this.format.name() : this.contributed.name();
        }

        /**
         * Returns the files the format declares it writes.
         *
         * @return the shape
         */
        @NotNull
        public ExportShape shape() {
            if (this.viewed != null) {
                return this.viewed.shape();
            }
            return this.contributed == null ? this.format.shape() : this.contributed.shape();
        }

        /**
         * Returns the module that contributed the format.
         *
         * @return the contributor, or {@code null} for a format of the type's own module
         */
        @Nullable
        public ModuleId contributor() {
            if (this.viewed != null) {
                return this.viewed.contributor();
            }
            return this.contributed == null ? null : this.contributed.contributor();
        }
    }
}
