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

package de.splatgames.parison.module.api.manifest;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDependency;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.activity.ActivitySpec;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.internal.IdSyntax;
import de.splatgames.parison.module.api.legal.ModuleLegal;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkQueue;
import java.lang.invoke.MethodHandles;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The manifest of a module: its identity, its requirements, the data versions of its document types and, for a module
 * with a browser UI, the files of that UI.
 *
 * <p>{@link #of(ModuleDefinition, Class)} builds the manifest from a checked declaration; {@link #toJson()} and
 * {@link #parse(String)} write and read the file. The JSON form is the record encoded by its derived codec: one field
 * per component, in declaration order, so the same declaration always produces the same bytes. An absent
 * {@link #icon() icon} or {@link #ui() ui} is left out of the file, and a file without it reads as a manifest without
 * it.
 *
 * <h2>Format version</h2>
 * {@link #formatVersion()} is the version of the manifest format itself. This release reads format versions up to
 * {@value #FORMAT_VERSION}, and {@link #parse(String)} rejects a manifest of a higher format version with a message
 * that names it, so an older server never misreads a manifest written for a newer one.
 * {@link #of(ModuleDefinition, Class)} writes format version 1, unless the module declares an optional dependency: a
 * server that knows only format version 1 would read an optional dependency as a required one, so such a manifest is
 * written as format version {@value #OPTIONAL_DEPENDENCY_FORMAT_VERSION}, which that server refuses with its message
 * instead.
 *
 * <p>The {@code ui} section is optional, so a manifest written before it existed still reads, as a manifest without
 * UI. The reverse holds as well: a reader that predates
 * the {@code ui} section ignores it like every field it does not know, so such a server loads the module without its
 * UI rather than refusing it. Adding the section therefore did not raise the format version.
 *
 * <h2>Strict reading</h2>
 * {@link #parse(String)} refuses a manifest with a field given twice in one object, since only one of the values could
 * be the one the writer meant, and refuses a whole-number field ({@code formatVersion}, a document's
 * {@code dataVersion}, a value of {@code ui.documents}) written as anything but an integer literal in the {@code int}
 * range, such as {@code 1.5}, {@code 2.0} or {@code 4294967297}, instead of rounding or truncating it.
 *
 * <h2>Bytes</h2>
 * {@link #toJson()} indents with two spaces and ends every line with a line feed on every platform, so the same
 * manifest is the same bytes wherever it is written.
 *
 * <h2>The UI section</h2>
 * A module whose jar carries a browser UI below {@value #UI_DIRECTORY} describes it in {@link #ui()}: the entry
 * module, the stylesheets, every file with its hash, the versions the bundle was built against, and the data version of
 * each document type the UI's views were written for. {@link ModuleManifestWriter} fills it in at build time from the
 * descriptor the UI build writes and from the files on disk; {@link #of(ModuleDefinition, Class)} never does, because
 * the declaration knows nothing about the bundle. A server that checks a manifest against the module's declaration
 * therefore compares it without its UI:
 * {@snippet lang=java id=compareManifestWithDeclaration :
 * final ModuleManifest declared = ModuleManifest.of(definition, QuestModule.class);
 * final boolean matches = declared.equals(manifest.withUi(Optional.empty()));
 * }
 *
 * <h2>Activities and work queues</h2>
 * {@link #activities()} and the {@link Document#queues() queues} of each document type are what a module declares with
 * {@link ModuleSpec#activity(String)} and {@link DocumentSpec#queue(WorkQueue)}. Like the {@code ui} section they are
 * optional fields of format version {@value #FORMAT_VERSION}: a module that declares neither writes the same file as
 * before they existed, a file without them reads as a module without them, and an older reader ignores them. The
 * default queues a document type gets without declaring any are not written; they follow from the declaration.
 *
 * <h2>Extension points and integrations</h2>
 * {@link #extensionPoints()}, {@link #apiPackages()} and {@link #integrations()} are what a module declares with
 * {@link ModuleSpec#extensionPoint(ExtensionPoint)} and
 * {@link ModuleSpec#integration(ModuleId, java.util.function.Supplier)}: the ids of the points, the packages of their
 * types, and the target of each integration. They are optional fields too, left out when empty, and need no new format
 * version: a server that does not know them loads the module without letting other modules extend it. A
 * {@link Dependency#optional() optional} dependency is written as {@code "optional" : true} and left out otherwise.
 *
 * <h2>Legal declaration</h2>
 * {@link #legal()} is what a module declares with {@link ModuleSpec#legal()}. A manifest that carries it is written
 * as format version {@value #LEGAL_FORMAT_VERSION}, so a server that predates it refuses the module with its message
 * instead of loading it without the notices; a module that declares nothing writes the same file as before.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param formatVersion the version of the manifest format
 * @param id            the module id
 * @param version       the module version
 * @param displayName   the name users see
 * @param icon          the name of the module's icon in the Lucide icon set, or empty if the module declares none;
 *                      see {@link ModuleSpec#icon(String)}
 * @param requiresHost  the host API versions the module runs on
 * @param dependencies  the modules the module needs, in declaration order
 * @param documents     the document types with their current data versions, in declaration order
 * @param entryPoint    the binary name of the module's {@link ParisonModule} class, which the server instantiates
 * @param ui            the module's browser UI, or empty if the jar carries none
 * @param displayNameTranslations the display name in other languages by language tag, sorted by tag; empty if the
 *                      module declares none, in which case the file leaves it out
 * @param description   the one-line description of the module with its translations, or empty if the module
 *                      declares none
 * @param activities    the activities in declaration order; empty if the module declares none, in which case the
 *                      file leaves it out
 * @param extensionPoints the ids of the extension points the module declares, in declaration order; empty if it
 *                      declares none, in which case the file leaves it out
 * @param apiPackages   the packages of the module's API, the packages of its extension point types and service
 *                      interfaces and those it names itself, sorted; each covers its sub-packages, so
 *                      the server refuses another module's jar that holds classes at or below any of them; empty if
 *                      it has none, in which case the file leaves it out
 * @param integrations  the integrations the module declares, in declaration order; empty if it declares none, in which
 *                      case the file leaves it out
 * @param legal         the module's license, copyright and third-party notices, or empty if it declares none, in which
 *                      case the file leaves it out and keeps the format version of a manifest without it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleDefinition
 * @see ModuleManifestWriter
 */
public record ModuleManifest(int formatVersion,
                             @NotNull ModuleId id,
                             @NotNull SemanticVersion version,
                             @NotNull String displayName,
                             @NotNull Optional<String> icon,
                             @NotNull VersionRange requiresHost,
                             @NotNull @Unmodifiable List<Dependency> dependencies,
                             @NotNull @Unmodifiable List<Document> documents,
                             @NotNull String entryPoint,
                             @NotNull Optional<Ui> ui,
                             @NotNull Optional<Map<String, String>> displayNameTranslations,
                             @NotNull Optional<LocalizedText> description,
                             @NotNull Optional<List<Activity>> activities,
                             @NotNull Optional<List<String>> extensionPoints,
                             @NotNull Optional<List<String>> apiPackages,
                             @NotNull Optional<List<Integration>> integrations,
                             @NotNull Optional<ModuleLegal> legal) {

    /**
     * The highest manifest format version this release reads.
     */
    public static final int FORMAT_VERSION = 3;

    /**
     * The format version from which a manifest may declare optional dependencies, and which
     * {@link #of(ModuleDefinition, Class)} writes for a module that declares one.
     */
    public static final int OPTIONAL_DEPENDENCY_FORMAT_VERSION = 2;

    /**
     * The format version from which a manifest may carry a {@link #legal() legal} section, and which
     * {@link #of(ModuleDefinition, Class)} writes for a module that declares one.
     */
    public static final int LEGAL_FORMAT_VERSION = 3;

    /**
     * The path of the manifest inside a module jar.
     */
    public static final String RESOURCE = "META-INF/parison/module.json";

    /**
     * The directory inside a module jar that holds the files of its browser UI, with a closing {@code /}.
     *
     * <p>The paths in {@link Ui#files()} are relative to it.
     */
    public static final String UI_DIRECTORY = "META-INF/parison/ui/";

    /**
     * The codec of the JSON form, derived from the record.
     */
    public static final Codec<ModuleManifest> CODEC = RecordCodecs.derive(ModuleManifest.class);

    /**
     * Writes and reads the JSON text; reading refuses a field given twice in one object.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    /**
     * Indents objects with two spaces and a line feed, whatever the platform's line separator, and keeps arrays on
     * one line with single spaces, Jackson's default for arrays.
     */
    private static final DefaultPrettyPrinter PRETTY_PRINTER = new DefaultPrettyPrinter()
            .withObjectIndenter(new DefaultIndenter("  ", "\n"));

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a component is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException if {@code formatVersion} is not positive, a legal section is present in a
     *                                  format version below {@value #LEGAL_FORMAT_VERSION},
     *                                  {@code icon} holds a text that is not an icon name per
     *                                  {@link ModuleDefinition#isValidIcon(String)},
     *                                  {@code displayNameTranslations} are not valid per {@link LocalizedText},
     *                                  {@code entryPoint} is not a Java binary class name, two document types
     *                                  share a name, {@code ui} holds a UI whose {@link Ui#documents() documents}
     *                                  differ from the data versions of {@code documents}, two activities share an
     *                                  id, an activity names an area that {@code documents} does not list, a work
     *                                  queue serves an activity that {@code activities} does not list, a dependency is
     *                                  optional in a format version below
     *                                  {@value #OPTIONAL_DEPENDENCY_FORMAT_VERSION}, an extension point id is invalid,
     *                                  owned by another module or listed twice, an API package is not a package name
     *                                  or is listed twice, or an integration names a module that is not a dependency
     *                                  or names one twice
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleManifest {
        if (formatVersion <= 0) {
            throw new IllegalArgumentException("formatVersion must be positive, was " + formatVersion);
        }
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(icon, "icon");
        if (icon.isPresent() && !ModuleDefinition.isValidIcon(icon.get())) {
            throw new IllegalArgumentException("Invalid icon \"" + icon.get() + "\": expected a Lucide icon name of "
                    + "lower-case letters and digits with single hyphens, such as message-square");
        }
        Objects.requireNonNull(requiresHost, "requiresHost");
        dependencies = List.copyOf(Objects.requireNonNull(dependencies, "dependencies"));
        documents = List.copyOf(Objects.requireNonNull(documents, "documents"));
        final Set<String> documentNames = new HashSet<>();
        for (final Document document : documents) {
            if (!documentNames.add(document.name())) {
                throw new IllegalArgumentException("The document type " + document.name() + " is listed twice");
            }
        }
        Objects.requireNonNull(entryPoint, "entryPoint");
        if (!IdSyntax.isBinaryName(entryPoint)) {
            throw new IllegalArgumentException("Invalid entry point \"" + entryPoint + "\": expected a class name such "
                    + "as com.example.ExampleModule");
        }
        Objects.requireNonNull(ui, "ui");
        Objects.requireNonNull(displayNameTranslations, "displayNameTranslations");
        displayNameTranslations = displayNameTranslations.map(translations ->
                LocalizedText.of(displayName, translations).translations()).filter(translations ->
                !translations.isEmpty());
        Objects.requireNonNull(description, "description");
        activities = Objects.requireNonNull(activities, "activities").map(List::copyOf)
                .filter(list -> !list.isEmpty());
        checkActivities(activities.orElse(List.of()), documents);
        if (formatVersion < OPTIONAL_DEPENDENCY_FORMAT_VERSION) {
            for (final Dependency dependency : dependencies) {
                if (dependency.optional()) {
                    throw new IllegalArgumentException("The optional dependency on " + dependency.module()
                            + " needs format version " + OPTIONAL_DEPENDENCY_FORMAT_VERSION + ", but the manifest has "
                            + "format version " + formatVersion);
                }
            }
        }
        extensionPoints = Objects.requireNonNull(extensionPoints, "extensionPoints").map(List::copyOf)
                .filter(list -> !list.isEmpty());
        apiPackages = Objects.requireNonNull(apiPackages, "apiPackages").map(List::copyOf)
                .filter(list -> !list.isEmpty());
        integrations = Objects.requireNonNull(integrations, "integrations").map(List::copyOf)
                .filter(list -> !list.isEmpty());
        Objects.requireNonNull(legal, "legal");
        if (legal.isPresent() && formatVersion < LEGAL_FORMAT_VERSION) {
            throw new IllegalArgumentException("The legal section needs format version " + LEGAL_FORMAT_VERSION
                    + ", but the manifest has format version " + formatVersion);
        }
        checkExtensions(id, dependencies, extensionPoints.orElse(List.of()), apiPackages.orElse(List.of()),
                integrations.orElse(List.of()));
        if (ui.isPresent()) {
            final SortedMap<String, Integer> declared = dataVersions(documents);
            if (!ui.get().documents().equals(declared)) {
                throw new IllegalArgumentException("The UI's document data versions " + ui.get().documents()
                        + " differ from the data versions of the document types " + declared
                        + "; write the manifest with ModuleManifestWriter");
            }
        }
    }

    /**
     * Creates a manifest without UI.
     *
     * @param formatVersion the version of the manifest format
     * @param id            the module id
     * @param version       the module version
     * @param displayName   the name users see
     * @param icon          the name of the module's icon, or empty if the module declares none
     * @param requiresHost  the host API versions the module runs on
     * @param dependencies  the modules the module needs, in declaration order
     * @param documents     the document types with their current data versions, in declaration order
     * @param entryPoint    the binary name of the module's {@link ParisonModule} class
     * @throws NullPointerException if an argument is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException under the same conditions as the canonical constructor
     */
    public ModuleManifest(final int formatVersion,
                          @NotNull final ModuleId id,
                          @NotNull final SemanticVersion version,
                          @NotNull final String displayName,
                          @NotNull final Optional<String> icon,
                          @NotNull final VersionRange requiresHost,
                          @NotNull final List<Dependency> dependencies,
                          @NotNull final List<Document> documents,
                          @NotNull final String entryPoint) {
        this(formatVersion, id, version, displayName, icon, requiresHost, dependencies, documents, entryPoint,
                Optional.empty());
    }

    /**
     * Creates a manifest with a UI section and without translations or description.
     *
     * @param formatVersion the version of the manifest format
     * @param id            the module id
     * @param version       the module version
     * @param displayName   the name users see
     * @param icon          the name of the module's icon, or empty if the module declares none
     * @param requiresHost  the host API versions the module runs on
     * @param dependencies  the modules the module needs, in declaration order
     * @param documents     the document types with their current data versions, in declaration order
     * @param entryPoint    the binary name of the module's {@link ParisonModule} class
     * @param ui            the module's browser UI, or empty if the jar carries none
     * @throws NullPointerException if an argument is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException under the same conditions as the canonical constructor
     */
    public ModuleManifest(final int formatVersion,
                          @NotNull final ModuleId id,
                          @NotNull final SemanticVersion version,
                          @NotNull final String displayName,
                          @NotNull final Optional<String> icon,
                          @NotNull final VersionRange requiresHost,
                          @NotNull final List<Dependency> dependencies,
                          @NotNull final List<Document> documents,
                          @NotNull final String entryPoint,
                          @NotNull final Optional<Ui> ui) {
        this(formatVersion, id, version, displayName, icon, requiresHost, dependencies, documents, entryPoint, ui,
                Optional.empty(), Optional.empty());
    }

    /**
     * Creates a manifest without activities.
     *
     * @param formatVersion           the version of the manifest format
     * @param id                      the module id
     * @param version                 the module version
     * @param displayName             the name users see
     * @param icon                    the name of the module's icon, or empty if the module declares none
     * @param requiresHost            the host API versions the module runs on
     * @param dependencies            the modules the module needs, in declaration order
     * @param documents               the document types with their current data versions, in declaration order
     * @param entryPoint              the binary name of the module's
     *                                {@link ParisonModule} class
     * @param ui                      the module's browser UI, or empty if the jar carries none
     * @param displayNameTranslations the display name in other languages by language tag, or empty
     * @param description             the one-line description with its translations, or empty
     * @throws NullPointerException if an argument is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException under the same conditions as the canonical constructor
     */
    public ModuleManifest(final int formatVersion,
                          @NotNull final ModuleId id,
                          @NotNull final SemanticVersion version,
                          @NotNull final String displayName,
                          @NotNull final Optional<String> icon,
                          @NotNull final VersionRange requiresHost,
                          @NotNull final List<Dependency> dependencies,
                          @NotNull final List<Document> documents,
                          @NotNull final String entryPoint,
                          @NotNull final Optional<Ui> ui,
                          @NotNull final Optional<Map<String, String>> displayNameTranslations,
                          @NotNull final Optional<LocalizedText> description) {
        this(formatVersion, id, version, displayName, icon, requiresHost, dependencies, documents, entryPoint, ui,
                displayNameTranslations, description, Optional.empty());
    }

    /**
     * Creates a manifest without extension points and integrations.
     *
     * @param formatVersion           the version of the manifest format
     * @param id                      the module id
     * @param version                 the module version
     * @param displayName             the name users see
     * @param icon                    the name of the module's icon, or empty if the module declares none
     * @param requiresHost            the host API versions the module runs on
     * @param dependencies            the modules the module needs, in declaration order
     * @param documents               the document types with their current data versions, in declaration order
     * @param entryPoint              the binary name of the module's
     *                                {@link ParisonModule} class
     * @param ui                      the module's browser UI, or empty if the jar carries none
     * @param displayNameTranslations the display name in other languages by language tag, or empty
     * @param description             the one-line description with its translations, or empty
     * @param activities              the activities in declaration order, or empty
     * @throws NullPointerException if an argument is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException under the same conditions as the canonical constructor
     */
    public ModuleManifest(final int formatVersion,
                          @NotNull final ModuleId id,
                          @NotNull final SemanticVersion version,
                          @NotNull final String displayName,
                          @NotNull final Optional<String> icon,
                          @NotNull final VersionRange requiresHost,
                          @NotNull final List<Dependency> dependencies,
                          @NotNull final List<Document> documents,
                          @NotNull final String entryPoint,
                          @NotNull final Optional<Ui> ui,
                          @NotNull final Optional<Map<String, String>> displayNameTranslations,
                          @NotNull final Optional<LocalizedText> description,
                          @NotNull final Optional<List<Activity>> activities) {
        this(formatVersion, id, version, displayName, icon, requiresHost, dependencies, documents, entryPoint, ui,
                displayNameTranslations, description, activities, Optional.empty(), Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates a manifest without a legal section.
     *
     * @param formatVersion           the version of the manifest format
     * @param id                      the module id
     * @param version                 the module version
     * @param displayName             the name users see
     * @param icon                    the name of the module's icon, or empty if the module declares none
     * @param requiresHost            the host API versions the module runs on
     * @param dependencies            the modules the module needs, in declaration order
     * @param documents               the document types with their current data versions, in declaration order
     * @param entryPoint              the binary name of the module's {@link ParisonModule} class
     * @param ui                      the module's browser UI, or empty if the jar carries none
     * @param displayNameTranslations the display name in other languages by language tag, or empty
     * @param description             the one-line description with its translations, or empty
     * @param activities              the activities in declaration order, or empty
     * @param extensionPoints         the ids of the extension points, or empty
     * @param apiPackages             the packages of the module's API, or empty
     * @param integrations            the integrations in declaration order, or empty
     * @throws NullPointerException if an argument is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException under the same conditions as the canonical constructor
     */
    public ModuleManifest(final int formatVersion,
                          @NotNull final ModuleId id,
                          @NotNull final SemanticVersion version,
                          @NotNull final String displayName,
                          @NotNull final Optional<String> icon,
                          @NotNull final VersionRange requiresHost,
                          @NotNull final List<Dependency> dependencies,
                          @NotNull final List<Document> documents,
                          @NotNull final String entryPoint,
                          @NotNull final Optional<Ui> ui,
                          @NotNull final Optional<Map<String, String>> displayNameTranslations,
                          @NotNull final Optional<LocalizedText> description,
                          @NotNull final Optional<List<Activity>> activities,
                          @NotNull final Optional<List<String>> extensionPoints,
                          @NotNull final Optional<List<String>> apiPackages,
                          @NotNull final Optional<List<Integration>> integrations) {
        this(formatVersion, id, version, displayName, icon, requiresHost, dependencies, documents, entryPoint, ui,
                displayNameTranslations, description, activities, extensionPoints, apiPackages, integrations,
                Optional.empty());
    }

    /**
     * Builds the manifest of a checked module declaration.
     *
     * @param definition the checked declaration
     * @param entryPoint the class whose declaration it is
     * @return the manifest in the current format version
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ModuleManifest of(@NotNull final ModuleDefinition definition,
                                    @NotNull final Class<? extends ParisonModule> entryPoint) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(entryPoint, "entryPoint");
        final List<Dependency> dependencies = definition.dependencies().stream()
                .map(dependency -> new Dependency(dependency.module(), dependency.range(), dependency.optional()))
                .toList();
        final List<Document> documents = definition.documents().stream()
                .map(ModuleManifest::document)
                .toList();
        final Optional<ModuleLegal> legal = definition.legal().filter(declared -> !declared.isEmpty());
        final int format = legal.isPresent() ? LEGAL_FORMAT_VERSION
                : dependencies.stream().anyMatch(Dependency::optional) ? OPTIONAL_DEPENDENCY_FORMAT_VERSION : 1;
        return new ModuleManifest(format, definition.id(), definition.version(), definition.displayName(),
                definition.icon(), definition.requiresHost(), dependencies, documents, entryPoint.getName(),
                Optional.empty(), Optional.of(definition.localizedDisplayName().translations()),
                definition.localizedDescription(), Optional.of(definition.activities().stream()
                        .map(ModuleManifest::activity).toList()),
                Optional.of(definition.extensionPoints().stream().map(ExtensionPoint::id).toList()),
                Optional.of(definition.apiPackages()),
                Optional.of(definition.integrations().stream()
                        .map(integration -> new Integration(integration.target())).toList()),
                legal);
    }

    /**
     * Reads a manifest from its JSON text.
     *
     * @param json the JSON text
     * @return the manifest
     * @throws NullPointerException if {@code json} is {@code null}
     * @throws IllegalArgumentException if {@code json} is not JSON, gives a field twice in one object, writes a
     *                                  whole-number field as anything but an integer in the {@code int} range, is
     *                                  not a manifest, or is of a format version above {@value #FORMAT_VERSION};
     *                                  the message names the problem
     */
    @NotNull
    public static ModuleManifest parse(@NotNull final String json) {
        return parse(json, FORMAT_VERSION);
    }

    /**
     * Reads a manifest from its JSON text as a server that reads format versions up to the given one.
     *
     * <p>Tests use it to show how a server of an older release, which reads fewer format versions, answers a manifest
     * of this release.
     *
     * @param json     the JSON text
     * @param readable the highest format version the reader knows
     * @return the manifest
     * @throws NullPointerException if {@code json} is {@code null}
     * @throws IllegalArgumentException under the conditions of {@link #parse(String)}, with {@code readable} in place
     *                                  of {@value #FORMAT_VERSION}
     */
    @NotNull
    static ModuleManifest parse(@NotNull final String json, final int readable) {
        Objects.requireNonNull(json, "json");
        final JsonNode tree;
        try {
            tree = MAPPER.readTree(json);
        } catch (final JacksonException exception) {
            throw new IllegalArgumentException("The module manifest is not valid JSON: "
                    + exception.getOriginalMessage(), exception);
        }
        final JsonNode format = tree.get("formatVersion");
        if (format != null && format.isIntegralNumber()
                && format.bigIntegerValue().compareTo(BigInteger.valueOf(readable)) > 0) {
            throw new IllegalArgumentException("The module manifest has format version " + format.bigIntegerValue()
                    + ", but this Parison reads format versions up to " + readable + "; update Parison");
        }
        requireWholeNumber(format, "formatVersion");
        final JsonNode documents = tree.get("documents");
        if (documents != null && documents.isArray()) {
            for (int index = 0; index < documents.size(); index++) {
                final JsonNode document = documents.get(index);
                if (document.isObject()) {
                    requireWholeNumber(document.get("dataVersion"), "documents[" + index + "].dataVersion");
                }
            }
        }
        final JsonNode ui = tree.get("ui");
        if (ui != null && ui.isObject() && ui.get("documents") != null && ui.get("documents").isObject()) {
            for (final Map.Entry<String, JsonNode> document : ui.get("documents").properties()) {
                requireWholeNumber(document.getValue(), "ui.documents." + document.getKey());
            }
        }
        final DataResult<ModuleManifest> result = CODEC.parse(JsonNodeOps.INSTANCE, tree);
        return result.getOrThrow(message -> new IllegalArgumentException("The module manifest is invalid: "
                + message));
    }

    /**
     * Writes the manifest as indented JSON text.
     *
     * @return the JSON text, ending with a line break; identical manifests give identical text
     */
    @NotNull
    public String toJson() {
        final JsonNode tree = CODEC.encodeStart(JsonNodeOps.INSTANCE, this)
                .getOrThrow(message -> new IllegalStateException("Cannot encode the manifest: " + message));
        return MAPPER.writer().with(PRETTY_PRINTER).writeValueAsString(tree) + "\n";
    }

    /**
     * Tells whether a JSON value can be read as an {@code int} without loss: an integer literal in the {@code int}
     * range.
     *
     * <p>The codecs read a number as an {@code int} by narrowing it, which would turn {@code 1.5} into {@code 1} and
     * {@code 4294967297} into {@code 1}, so readers check whole-number fields with this first. A missing value and a
     * value that is not a number pass, because the codec reports those with a message that names the field.
     *
     * @param value the value of the field, or {@code null} if it is missing
     * @return {@code false} only for a number that is not an integer in the {@code int} range, such as {@code 2.0}
     */
    static boolean isIntOrNotNumber(@Nullable final JsonNode value) {
        return value == null || !value.isNumber() || (value.isIntegralNumber() && value.canConvertToInt());
    }

    /**
     * Rejects a whole-number field of the manifest that is not an integer in the {@code int} range.
     *
     * @param value the value of the field, or {@code null} if it is missing
     * @param where the field, for the message
     * @throws IllegalArgumentException if {@link #isIntOrNotNumber(JsonNode)} rejects {@code value}
     */
    private static void requireWholeNumber(@Nullable final JsonNode value, @NotNull final String where) {
        if (!isIntOrNotNumber(value)) {
            throw new IllegalArgumentException("The module manifest is invalid: " + where + " must be an integer "
                    + "from " + Integer.MIN_VALUE + " to " + Integer.MAX_VALUE + ", was " + value);
        }
    }

    /**
     * Returns a copy of the manifest with another UI section.
     *
     * <p>{@code withUi(Optional.empty())} strips the UI, which is how a manifest read from a jar is compared with the
     * manifest of the module's declaration; see the class comment.
     *
     * @param ui the UI section of the copy, or empty for a copy without UI
     * @return the copy; equal to this manifest if {@code ui} equals {@link #ui()}
     * @throws NullPointerException if {@code ui} is {@code null}
     * @throws IllegalArgumentException if {@code ui} holds a UI whose {@link Ui#documents() documents} differ from the
     *                                  data versions of {@link #documents()}
     */
    @NotNull
    @Contract("_ -> new")
    public ModuleManifest withUi(@NotNull final Optional<Ui> ui) {
        Objects.requireNonNull(ui, "ui");
        return new ModuleManifest(this.formatVersion, this.id, this.version, this.displayName, this.icon,
                this.requiresHost, this.dependencies, this.documents, this.entryPoint, ui,
                this.displayNameTranslations, this.description, this.activities, this.extensionPoints,
                this.apiPackages, this.integrations, this.legal);
    }

    /**
     * Checks that activities and work queues refer to each other and to document types the manifest lists.
     *
     * @param activities the activities
     * @param documents  the document types
     * @throws IllegalArgumentException if two activities share an id, an activity names an area that is not a listed
     *                                  document type, or a work queue serves an activity that is not listed
     */
    private static void checkActivities(@NotNull final List<Activity> activities,
                                        @NotNull final List<Document> documents) {
        final Set<String> documentNames = new HashSet<>();
        documents.forEach(document -> documentNames.add(document.name()));
        final Set<String> activityIds = new HashSet<>();
        for (final Activity activity : activities) {
            if (!activityIds.add(activity.id())) {
                throw new IllegalArgumentException("The activity " + activity.id() + " is listed twice");
            }
            for (final String area : activity.areas()) {
                if (!documentNames.contains(area)) {
                    throw new IllegalArgumentException("The activity " + activity.id() + " names the area " + area
                            + ", which is not a document type of the module");
                }
            }
        }
        for (final Document document : documents) {
            for (final Queue queue : document.queues().orElse(List.of())) {
                for (final String activity : queue.activities()) {
                    if (!activityIds.contains(activity)) {
                        throw new IllegalArgumentException("The work queue " + queue.id() + " of " + document.name()
                                + " serves the activity " + activity + ", which the module does not list");
                    }
                }
            }
        }
    }

    /**
     * Checks the extension points, API packages and integrations.
     *
     * @param id              the module id
     * @param dependencies    the dependencies
     * @param extensionPoints the extension point ids
     * @param apiPackages     the API packages
     * @param integrations    the integrations
     * @throws IllegalArgumentException if a point id is invalid, owned by another module or listed twice, a package
     *                                  name is invalid or listed twice, or an integration names a module that is not
     *                                  a dependency or names one twice
     */
    private static void checkExtensions(@NotNull final ModuleId id,
                                        @NotNull final List<Dependency> dependencies,
                                        @NotNull final List<String> extensionPoints,
                                        @NotNull final List<String> apiPackages,
                                        @NotNull final List<Integration> integrations) {
        final Set<String> points = new HashSet<>();
        for (final String point : extensionPoints) {
            if (!ExtensionPoint.isValidId(point) || !point.startsWith(id.value() + "/")) {
                throw new IllegalArgumentException("Invalid extension point \"" + point + "\": expected "
                        + id + "/<name>@<major>, such as " + id + "/spawn-kinds@1");
            }
            if (!points.add(point)) {
                throw new IllegalArgumentException("The extension point " + point + " is listed twice");
            }
        }
        final Set<String> packages = new HashSet<>();
        for (final String name : apiPackages) {
            if (!IdSyntax.isBinaryName(name)) {
                throw new IllegalArgumentException("Invalid API package \"" + name + "\": expected a package name "
                        + "such as com.example.maps.api");
            }
            if (!packages.add(name)) {
                throw new IllegalArgumentException("The API package " + name + " is listed twice");
            }
        }
        final Set<ModuleId> targets = new HashSet<>();
        for (final Integration integration : integrations) {
            if (dependencies.stream().noneMatch(dependency -> dependency.module().equals(integration.module()))) {
                throw new IllegalArgumentException("The integration with " + integration.module() + " names a "
                        + "module that is not a dependency");
            }
            if (!targets.add(integration.module())) {
                throw new IllegalArgumentException("The integration with " + integration.module()
                        + " is listed twice");
            }
        }
    }

    /**
     * Returns the current data version of each document type, by name.
     *
     * <p>This is the map a UI section's {@link Ui#documents() documents} must equal: the UI's views are written for
     * exactly the data versions of the module's Java side, because both come from the same jar.
     *
     * @param documents the document types
     * @return the data versions by document type name, sorted by name
     */
    @NotNull
    @Unmodifiable
    static SortedMap<String, Integer> dataVersions(@NotNull final List<Document> documents) {
        final TreeMap<String, Integer> versions = new TreeMap<>();
        for (final Document document : documents) {
            versions.put(document.name(), document.dataVersion());
        }
        return Collections.unmodifiableSortedMap(versions);
    }

    /**
     * Turns a document definition into its manifest entry.
     *
     * @param document the document definition
     * @return the entry with the document type name and its current data version
     */
    @NotNull
    private static Document document(@NotNull final DocumentDefinition<?> document) {
        return new Document(document.type().name(), document.currentVersion().getVersion(),
                document.formats().stream().map(format -> format.name()).toList(), document.displayName(),
                document.description(), formatDetails(document.formats()), Optional.of(document.queues().stream()
                        .map(queue -> new Queue(queue.id(), queue.name(), queue.state(),
                                List.copyOf(queue.activities())))
                        .toList()));
    }

    /**
     * Turns an activity definition into its manifest entry.
     *
     * @param activity the checked activity
     * @return the entry, with the areas as document type names
     */
    @NotNull
    private static Activity activity(@NotNull final ActivityDefinition activity) {
        return new Activity(activity.id(), activity.displayName(), activity.description(),
                activity.areas().stream().map(DocumentType::name).toList(), activity.perLanguage());
    }

    /**
     * Describes the formats of a document type, unless none of them says more than its name.
     *
     * <p>A document type whose formats declare neither a description nor translations keeps the manifest as it was
     * written before formats were described; clients show the format names then. As soon as one format of the type
     * declares more, every format of the type is described, so a type never mixes described and bare formats.
     *
     * @param formats the formats of one document type, whose texts the declaration check has already validated
     * @return the entries in declaration order, or empty if no format declares a description or a translation
     */
    @NotNull
    private static Optional<List<Format>> formatDetails(@NotNull final List<? extends DocumentFormat<?>> formats) {
        final boolean described = formats.stream().anyMatch(format -> format.description().isPresent()
                || !format.displayNameTranslations().isEmpty() || !format.descriptionTranslations().isEmpty());
        if (!described) {
            return Optional.empty();
        }
        return Optional.of(formats.stream().map(ModuleManifest::format).toList());
    }

    /**
     * Turns an export format into its manifest entry.
     *
     * @param format the format, whose texts the module declaration check has already validated
     * @return the entry with the name, the description and their translations
     */
    @NotNull
    private static Format format(@NotNull final DocumentFormat<?> format) {
        return new Format(format.name(), LocalizedText.of(format.displayName(), format.displayNameTranslations()),
                format.description().map(text -> LocalizedText.of(text, format.descriptionTranslations())));
    }

    /**
     * A module the module needs, or can use when it is installed.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param module   the id of the other module
     * @param range    the accepted versions of it
     * @param optional whether the module also loads without it; written as {@code "optional" : true} and left out
     *                 when {@code false}
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ModuleDependency
     */
    public record Dependency(@NotNull ModuleId module, @NotNull VersionRange range, boolean optional) {

        /**
         * The codec of the JSON form: {@code optional} is written only when it is {@code true}, and a missing field
         * reads as {@code false}, so a required dependency looks as it did before optional ones existed.
         */
        public static final Codec<Dependency> CODEC = RecordCodecs.derive(MethodHandles.lookup(),
                Wire.Dependency.class).xmap(
                        wire -> new Dependency(wire.module(), wire.range(), wire.optional().orElse(false)),
                        dependency -> new Wire.Dependency(dependency.module(), dependency.range(),
                                dependency.optional() ? Optional.of(Boolean.TRUE) : Optional.empty()));

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Dependency {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(range, "range");
        }

        /**
         * Creates a required dependency.
         *
         * @param module the id of the needed module
         * @param range  the accepted versions of it
         * @throws NullPointerException if an argument is {@code null}
         */
        public Dependency(@NotNull final ModuleId module, @NotNull final VersionRange range) {
            this(module, range, false);
        }
    }

    /**
     * An integration of the module with another module, which the module declares as a dependency.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param module the id of the module the integration contributes to
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ModuleIntegration
     */
    public record Integration(@NotNull ModuleId module) {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code module} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Integration {
            Objects.requireNonNull(module, "module");
        }
    }

    /**
     * A document type of the module.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name        the name of the document type within the module
     * @param dataVersion the current data version of the document type
     * @param formats     the names of the export formats, in declaration order
     * @param displayName the name users see for the type with its translations, empty if the module declares none
     * @param description the one-line description of the type with its translations, empty if the module declares
     *                    none
     * @param formatDetails the display name and description of each export format, in declaration order; empty if
     *                    no format of the type declares a description or a translation, in which case the file
     *                    leaves it out and clients show the format names
     * @param queues      the work queues the module declares for the type, in declaration order; empty if it declares
     *                    none, in which case the file leaves it out
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Document(@NotNull String name,
                           int dataVersion,
                           @NotNull @Unmodifiable List<String> formats,
                           @NotNull Optional<LocalizedText> displayName,
                           @NotNull Optional<LocalizedText> description,
                           @NotNull Optional<List<Format>> formatDetails,
                           @NotNull Optional<List<Queue>> queues) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}, or a list contains {@code null}
         * @throws IllegalArgumentException if {@code dataVersion} is not positive, {@code formatDetails} describes a
         *                                  format that {@code formats} does not list, or one twice, or two work
         *                                  queues share an id
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Document {
            Objects.requireNonNull(name, "name");
            formats = List.copyOf(Objects.requireNonNull(formats, "formats"));
            Objects.requireNonNull(displayName, "displayName");
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(formatDetails, "formatDetails");
            formatDetails = formatDetails.map(List::copyOf).filter(details -> !details.isEmpty());
            queues = Objects.requireNonNull(queues, "queues").map(List::copyOf).filter(list -> !list.isEmpty());
            final Set<String> queueIds = new HashSet<>();
            for (final Queue queue : queues.orElse(List.of())) {
                if (!queueIds.add(queue.id())) {
                    throw new IllegalArgumentException("The work queue " + queue.id() + " of " + name
                            + " is listed twice");
                }
            }
            if (dataVersion <= 0) {
                throw new IllegalArgumentException("dataVersion must be positive, was " + dataVersion);
            }
            final Set<String> described = new HashSet<>();
            for (final Format detail : formatDetails.orElse(List.of())) {
                if (!formats.contains(detail.name())) {
                    throw new IllegalArgumentException("The format details describe " + detail.name()
                            + ", which is not an export format of " + name);
                }
                if (!described.add(detail.name())) {
                    throw new IllegalArgumentException("The format " + detail.name() + " is described twice");
                }
            }
        }

        /**
         * Creates a document type without display name, description and format details.
         *
         * @param name        the name of the document type within the module
         * @param dataVersion the current data version of the document type
         * @param formats     the names of the export formats, in declaration order
         * @throws NullPointerException if {@code name} or {@code formats} is {@code null}, or {@code formats}
         *                              contains {@code null}
         * @throws IllegalArgumentException if {@code dataVersion} is not positive
         */
        public Document(@NotNull final String name,
                        final int dataVersion,
                        @NotNull final List<String> formats) {
            this(name, dataVersion, formats, Optional.empty(), Optional.empty(), Optional.empty());
        }

        /**
         * Creates a document type without work queues.
         *
         * @param name          the name of the document type within the module
         * @param dataVersion   the current data version of the document type
         * @param formats       the names of the export formats, in declaration order
         * @param displayName   the name users see for the type, or empty
         * @param description   the one-line description of the type, or empty
         * @param formatDetails the display name and description of each export format, or empty
         * @throws NullPointerException if an argument is {@code null}, or a list contains {@code null}
         * @throws IllegalArgumentException under the same conditions as the canonical constructor
         */
        public Document(@NotNull final String name,
                        final int dataVersion,
                        @NotNull final List<String> formats,
                        @NotNull final Optional<LocalizedText> displayName,
                        @NotNull final Optional<LocalizedText> description,
                        @NotNull final Optional<List<Format>> formatDetails) {
            this(name, dataVersion, formats, displayName, description, formatDetails, Optional.empty());
        }
    }

    /**
     * A thing people do in a project with the module.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param id          the id of the activity, unique in the module
     * @param displayName the name people choose the activity by, with its translations
     * @param description the one-line description with its translations, or empty if the activity has none
     * @param areas       the names of the document types the activity opens first, in declaration order
     * @param perLanguage whether a person does the activity in one language at a time
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ActivitySpec
     */
    public record Activity(@NotNull String id,
                           @NotNull LocalizedText displayName,
                           @NotNull Optional<LocalizedText> description,
                           @NotNull @Unmodifiable List<String> areas,
                           boolean perLanguage) {

        /**
         * Validates the components and copies the areas.
         *
         * @throws NullPointerException if a component is {@code null} or {@code areas} contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Activity {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(displayName, "displayName");
            Objects.requireNonNull(description, "description");
            areas = List.copyOf(Objects.requireNonNull(areas, "areas"));
        }
    }

    /**
     * A kind of open work in documents of one type.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param id         the id of the queue, unique within the document type
     * @param name       what the open work is called, with its translations
     * @param state      the state of the open items
     * @param activities the ids of the activities the queue serves, in declaration order; empty if it serves everybody
     * @author Erik Pförtner
     * @since 0.1.0
     * @see WorkQueue
     */
    public record Queue(@NotNull String id,
                        @NotNull LocalizedText name,
                        @NotNull ProgressState state,
                        @NotNull @Unmodifiable List<String> activities) {

        /**
         * Validates the components and copies the activities.
         *
         * @throws NullPointerException if a component is {@code null} or {@code activities} contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Queue {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(state, "state");
            activities = List.copyOf(Objects.requireNonNull(activities, "activities"));
        }
    }

    /**
     * How people see one export format of a document type.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name        the name of the format, as in {@link Document#formats()}
     * @param displayName the name users see, with its translations
     * @param description the one-line description with its translations, or empty if the format has none
     * @author Erik Pförtner
     * @since 0.1.0
     * @see DocumentFormat
     */
    public record Format(@NotNull String name,
                         @NotNull LocalizedText displayName,
                         @NotNull Optional<LocalizedText> description) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Format {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(displayName, "displayName");
            Objects.requireNonNull(description, "description");
        }
    }

    /**
     * The browser UI of a module: the bundle below {@value ModuleManifest#UI_DIRECTORY} and what it was built for.
     *
     * <p>The JSON form is a map with one field per component, in declaration order; {@link #files()} and
     * {@link #documents()} are JSON objects with their keys in sorted order:
     * <pre>{@code
     * "ui" : {
     *   "entry" : "entry-3f2a1b9c.js",
     *   "styles" : [ "style-9a8b7c6d.css" ],
     *   "files" : {
     *     "chunks/LogEditor-1a2b3c4d.js" : "sha256-…",
     *     "entry-3f2a1b9c.js" : "sha256-…",
     *     "style-9a8b7c6d.css" : "sha256-…"
     *   },
     *   "sdk" : "0.1.0",
     *   "react" : "19.3.1",
     *   "radix" : "1.8.1",
     *   "tailwindcss" : "4.3.5",
     *   "documents" : { "table" : 1 }
     * }
     * }</pre>
     *
     * <h2>Paths</h2>
     * Every path is relative to {@value ModuleManifest#UI_DIRECTORY} and valid per {@link #isValidPath(String)}: at
     * most {@value #MAX_PATH_LENGTH} characters, segments of {@code A-Z}, {@code a-z}, {@code 0-9}, {@code .},
     * {@code _} and {@code -} separated by single {@code /}, no segment that ends in {@code .}, and no segment that
     * Windows reserves for a device. No two files differ only in case, so the bundle unpacks to the same files on a
     * file system that ignores case. The entry ends in {@code .js}, every stylesheet in {@code .css}, and both are
     * among the files.
     *
     * <h2>Hashes</h2>
     * Every file maps to the SHA-256 hash of its bytes in the form of Subresource Integrity, {@code sha256-} followed
     * by the standard, padded Base64 encoding of the 32 hash bytes; {@link #hashOf(byte[])} computes it. The hashes
     * show that the files in a jar are the ones its manifest was written for. They do not protect against anyone who
     * rewrites the jar together with its manifest.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param entry       the entry module, whose default export is the module's UI definition
     * @param styles      the stylesheets to insert before the entry is imported, in order, without duplicates
     * @param files       every file of the bundle mapped to its hash, sorted by path
     * @param sdk         the version of {@code @parison/module-sdk} the bundle was built with
     * @param react       the version of React the bundle was built against
     * @param radix       the version of Radix UI behind {@code @parison/ui} the bundle was built against
     * @param tailwindcss the version of Tailwind CSS that compiled the stylesheets
     * @param documents   the data version each document type's views were written for, by document type name,
     *                    sorted by name; equal to the data versions of {@link ModuleManifest#documents()}
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ModuleManifestWriter
     */
    public record Ui(@NotNull String entry,
                     @NotNull @Unmodifiable List<String> styles,
                     @NotNull @Unmodifiable SortedMap<String, String> files,
                     @NotNull SemanticVersion sdk,
                     @NotNull SemanticVersion react,
                     @NotNull SemanticVersion radix,
                     @NotNull SemanticVersion tailwindcss,
                     @NotNull @Unmodifiable SortedMap<String, Integer> documents) {

        /**
         * The maximum length of a path, in characters.
         */
        public static final int MAX_PATH_LENGTH = 200;

        /**
         * The prefix of every hash, naming its algorithm in the Subresource Integrity form.
         */
        public static final String HASH_PREFIX = "sha256-";

        /**
         * The codec of the JSON form.
         *
         * <p>It is derived from a record with plain maps and turned into a {@code Ui} by the canonical constructor, so
         * a decoded UI is validated, sorted and unmodifiable like one built in code.
         */
        public static final Codec<Ui> CODEC = RecordCodecs.derive(MethodHandles.lookup(), Wire.Ui.class).flatXmap(
                wire -> {
                    try {
                        return DataResult.success(new Ui(wire.entry(), wire.styles(), new TreeMap<>(wire.files()),
                                wire.sdk(), wire.react(), wire.radix(), wire.tailwindcss(),
                                new TreeMap<>(wire.documents())));
                    } catch (final IllegalArgumentException | NullPointerException exception) {
                        return DataResult.error("Ui: " + exception.getMessage());
                    }
                },
                ui -> DataResult.success(new Wire.Ui(ui.entry(), ui.styles(), ui.files(), ui.sdk(), ui.react(),
                        ui.radix(), ui.tailwindcss(), ui.documents())));

        /**
         * The length of a SHA-256 hash in bytes.
         */
        private static final int HASH_BYTES = 32;

        /**
         * Validates the components and copies the collections.
         *
         * @throws NullPointerException if a component is {@code null} or a collection contains {@code null}
         * @throws IllegalArgumentException if a path is invalid per {@link #isValidPath(String)}, two file paths
         *                                  differ only in case, the entry does not end in {@code .js}, a stylesheet
         *                                  does not end in {@code .css} or is listed twice, the entry or a stylesheet
         *                                  is missing from {@code files}, a hash is invalid per
         *                                  {@link #isValidHash(String)}, or a data version is not positive; the
         *                                  message names the offending value
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Ui {
            Objects.requireNonNull(entry, "entry");
            styles = List.copyOf(Objects.requireNonNull(styles, "styles"));
            Objects.requireNonNull(files, "files");
            Objects.requireNonNull(sdk, "sdk");
            Objects.requireNonNull(react, "react");
            Objects.requireNonNull(radix, "radix");
            Objects.requireNonNull(tailwindcss, "tailwindcss");
            Objects.requireNonNull(documents, "documents");
            final TreeMap<String, String> sortedFiles = new TreeMap<>();
            final Map<String, String> folded = new HashMap<>();
            for (final Map.Entry<String, String> file : files.entrySet()) {
                final String path = Objects.requireNonNull(file.getKey(), "files key");
                final String hash = Objects.requireNonNull(file.getValue(), "files value");
                requirePath(path, "file");
                final String other = folded.putIfAbsent(path.toLowerCase(Locale.ROOT), path);
                if (other != null) {
                    throw new IllegalArgumentException("The file paths " + other + " and " + path + " differ only in "
                            + "case; a file system that ignores case cannot hold both");
                }
                if (!isValidHash(hash)) {
                    throw new IllegalArgumentException("Invalid hash \"" + hash + "\" of the file " + path
                            + ": expected sha256- followed by the Base64 encoding of 32 bytes");
                }
                sortedFiles.put(path, hash);
            }
            requirePath(entry, "entry");
            if (!entry.endsWith(".js")) {
                throw new IllegalArgumentException("Invalid entry \"" + entry + "\": expected a .js file");
            }
            if (!sortedFiles.containsKey(entry)) {
                throw new IllegalArgumentException("The entry " + entry + " is not among the files");
            }
            final Set<String> seen = new HashSet<>();
            for (final String style : styles) {
                requirePath(style, "stylesheet");
                if (!style.endsWith(".css")) {
                    throw new IllegalArgumentException("Invalid stylesheet \"" + style + "\": expected a .css file");
                }
                if (!seen.add(style)) {
                    throw new IllegalArgumentException("The stylesheet " + style + " is listed twice");
                }
                if (!sortedFiles.containsKey(style)) {
                    throw new IllegalArgumentException("The stylesheet " + style + " is not among the files");
                }
            }
            final TreeMap<String, Integer> sortedDocuments = new TreeMap<>();
            for (final Map.Entry<String, Integer> document : documents.entrySet()) {
                final String name = Objects.requireNonNull(document.getKey(), "documents key");
                final int dataVersion = Objects.requireNonNull(document.getValue(), "documents value");
                if (dataVersion <= 0) {
                    throw new IllegalArgumentException("The data version of the document type " + name
                            + " must be positive, was " + dataVersion);
                }
                sortedDocuments.put(name, dataVersion);
            }
            files = Collections.unmodifiableSortedMap(sortedFiles);
            documents = Collections.unmodifiableSortedMap(sortedDocuments);
        }

        /**
         * Tells whether a text is a valid path of a UI file.
         *
         * <p>A valid path has 1 to {@value #MAX_PATH_LENGTH} characters and consists of segments of {@code A-Z},
         * {@code a-z}, {@code 0-9}, {@code .}, {@code _} and {@code -}, separated by single {@code /}. It neither
         * starts nor ends with {@code /}, and no segment ends in {@code .}, which rules out {@code .} and {@code ..},
         * so a valid path never leaves {@value ModuleManifest#UI_DIRECTORY}, and rules out names that Windows stores
         * without their trailing dots. No segment is a name Windows reserves for a device, in any case and with or
         * without an extension: {@code CON}, {@code PRN}, {@code AUX}, {@code NUL}, {@code COM0} to {@code COM9} and
         * {@code LPT0} to {@code LPT9}, such as {@code con.js}. A segment may start with a dot, as {@code .vite} does.
         * Upper and lower case differ; whether two valid paths collide on a file system that ignores case is a
         * question about a set of paths, which the {@link Ui} constructor answers.
         *
         * @param path the text to check
         * @return {@code true} if {@code path} is a valid path, such as {@code chunks/LogEditor-1a2b3c4d.js}
         * @throws NullPointerException if {@code path} is {@code null}
         */
        public static boolean isValidPath(@NotNull final String path) {
            Objects.requireNonNull(path, "path");
            if (path.isEmpty() || path.length() > MAX_PATH_LENGTH) {
                return false;
            }
            for (final String segment : path.split("/", -1)) {
                if (segment.isEmpty() || segment.endsWith(".") || isReservedName(segment)) {
                    return false;
                }
                for (int index = 0; index < segment.length(); index++) {
                    final char character = segment.charAt(index);
                    final boolean allowed = (character >= 'A' && character <= 'Z')
                            || (character >= 'a' && character <= 'z') || (character >= '0' && character <= '9')
                            || character == '.' || character == '_' || character == '-';
                    if (!allowed) {
                        return false;
                    }
                }
            }
            return true;
        }

        /**
         * Tells whether a text is a valid file hash.
         *
         * <p>A valid hash is {@value #HASH_PREFIX} followed by the standard Base64 encoding, with padding, of exactly
         * 32 bytes: 44 characters ending in {@code =}. Only the canonical encoding is valid, so equal hashes are equal
         * texts.
         *
         * @param hash the text to check
         * @return {@code true} if {@code hash} has the form {@link #hashOf(byte[])} produces
         * @throws NullPointerException if {@code hash} is {@code null}
         */
        public static boolean isValidHash(@NotNull final String hash) {
            Objects.requireNonNull(hash, "hash");
            if (!hash.startsWith(HASH_PREFIX)) {
                return false;
            }
            final String encoded = hash.substring(HASH_PREFIX.length());
            final byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(encoded);
            } catch (final IllegalArgumentException exception) {
                return false;
            }
            return bytes.length == HASH_BYTES && Base64.getEncoder().encodeToString(bytes).equals(encoded);
        }

        /**
         * Computes the hash of a file's bytes.
         *
         * @param content the bytes of the file
         * @return {@value #HASH_PREFIX} followed by the Base64 encoding of the SHA-256 hash of {@code content}; the
         *         hash of no bytes is {@code sha256-47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=}
         * @throws NullPointerException if {@code content} is {@code null}
         */
        @NotNull
        public static String hashOf(@NotNull final byte[] content) {
            Objects.requireNonNull(content, "content");
            final MessageDigest digest;
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (final NoSuchAlgorithmException exception) {
                throw new IllegalStateException("The Java runtime offers no SHA-256", exception);
            }
            return HASH_PREFIX + Base64.getEncoder().encodeToString(digest.digest(content));
        }

        /**
         * Tells whether a path segment is a device name Windows reserves, alone or with an extension.
         *
         * @param segment a segment of allowed characters
         * @return {@code true} for segments such as {@code CON}, {@code nul.js} or {@code Com1.txt.css}
         */
        private static boolean isReservedName(@NotNull final String segment) {
            final int dot = segment.indexOf('.');
            final String base = (dot < 0 ? segment : segment.substring(0, dot)).toUpperCase(Locale.ROOT);
            return switch (base.length()) {
                case 3 -> base.equals("CON") || base.equals("PRN") || base.equals("AUX") || base.equals("NUL");
                case 4 -> (base.startsWith("COM") || base.startsWith("LPT")) && base.charAt(3) >= '0'
                        && base.charAt(3) <= '9';
                default -> false;
            };
        }

        /**
         * Rejects an invalid path.
         *
         * @param path the path
         * @param role what the path names, for the message
         * @throws IllegalArgumentException if {@code path} is invalid per {@link #isValidPath(String)}
         */
        private static void requirePath(@NotNull final String path, @NotNull final String role) {
            if (!isValidPath(path)) {
                throw new IllegalArgumentException("Invalid " + role + " path \"" + path + "\": expected at most "
                        + MAX_PATH_LENGTH + " characters in segments of A-Z, a-z, 0-9, '.', '_' and '-' separated "
                        + "by '/', with no segment that ends in '.' or is a device name Windows reserves");
            }
        }
    }

    /**
     * Holds the plain shapes from which the codecs of nested sections are derived.
     *
     * <p>A derived codec supports {@code Map} but not {@code SortedMap}, and names a record by its simple name in its
     * messages. A record named like the section it stands for keeps those messages readable, such as
     * {@code Ui.entry: ...}, and lives in this holder because a nested type cannot share the name of the type that
     * encloses it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Wire {

        /**
         * Prevents instantiation; the class only holds types.
         */
        private Wire() {
        }

        /**
         * The JSON shape of {@link ModuleManifest.Dependency}, with {@code optional} left out unless it is set.
         *
         * @param module   the id of the other module
         * @param range    the accepted versions
         * @param optional {@code true} for an optional dependency, empty for a required one
         * @author Erik Pförtner
         * @since 0.1.0
         */
        private record Dependency(@NotNull ModuleId module,
                                  @NotNull VersionRange range,
                                  @NotNull Optional<Boolean> optional) {
        }

        /**
         * The JSON shape of {@link ModuleManifest.Ui}, with plain maps.
         *
         * @param entry       the entry module
         * @param styles      the stylesheets, in order
         * @param files       the files mapped to their hashes
         * @param sdk         the SDK version
         * @param react       the React version
         * @param radix       the Radix UI version
         * @param tailwindcss the Tailwind CSS version
         * @param documents   the data versions by document type name
         * @author Erik Pförtner
         * @since 0.1.0
         */
        private record Ui(@NotNull String entry,
                          @NotNull List<String> styles,
                          @NotNull Map<String, String> files,
                          @NotNull SemanticVersion sdk,
                          @NotNull SemanticVersion react,
                          @NotNull SemanticVersion radix,
                          @NotNull SemanticVersion tailwindcss,
                          @NotNull Map<String, Integer> documents) {
        }
    }
}
