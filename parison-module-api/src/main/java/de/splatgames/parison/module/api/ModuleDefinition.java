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

package de.splatgames.parison.module.api;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.action.ActionDefinition;
import de.splatgames.parison.module.api.action.ActionProvider;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.check.ProjectCheck;
import de.splatgames.parison.module.api.check.ProjectCheckDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.IntegrationDefinition;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.internal.DocumentRecorder;
import de.splatgames.parison.module.api.internal.ModuleRecorder;
import de.splatgames.parison.module.api.legal.ModuleLegal;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.media.IllustrationSpec;
import de.splatgames.parison.module.api.media.ScreenshotDefinition;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.prompt.PromptDefinition;
import de.splatgames.parison.module.api.prompt.PromptProvider;
import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseNotes;
import de.splatgames.parison.module.api.release.ReleaseNotesSpec;
import de.splatgames.parison.module.api.resource.ResourceDefinition;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.scope.ScopeDefinition;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.ServiceProvider;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.template.FolderTemplate;
import de.splatgames.parison.module.api.tool.ToolDefinition;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import de.splatgames.parison.module.api.work.ProgressState;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The checked declaration of a module: what {@link ParisonModule#define(ModuleSpec)} declared, after every rule has
 * been verified.
 *
 * <p>{@link #of(ParisonModule)} runs the declaration and checks it as a whole. If anything is wrong it throws one
 * {@link ModuleDefinitionException} that lists every problem, so a module author fixes the declaration in one pass.
 * A module's own tests should call it:
 * {@snippet lang=java id=checkModuleDefinition :
 * final ModuleDefinition definition = ModuleDefinition.of(new QuestModule());
 * }
 *
 * <h2>Checks</h2>
 * <ul>
 *   <li>id, version, host range and display name are declared exactly once, and version and range are valid;</li>
 *   <li>the display name is not blank, has at most {@value #MAX_DISPLAY_NAME_LENGTH} characters and no line
 *       break; the same holds for the display name of a document type and every translation of a name;</li>
 *   <li>a description is declared at most once and is not blank, has at most {@value LocalizedText#MAX_LENGTH}
 *       characters and no line break; a translation has a well-formed language tag, is declared once per tag and
 *       comes with the default text it translates;</li>
 *   <li>the icon is declared at most once and is a valid icon name, see {@link #isValidIcon(String)};</li>
 *   <li>dependencies, required and optional, name other modules, each once, with valid ranges;</li>
 *   <li>extension points belong to the module, each id once, and their types are classes of the module, loaded by
 *       the class loader of the module class;</li>
 *   <li>integrations name modules the module depends on, optionally or not, each target once;</li>
 *   <li>services belong to the module, each id once; their interfaces are public classes of the module, loaded by
 *       the class loader of the module class, and their versions are versions whose major is the id's;</li>
 *   <li>payload types belong to the module, each once, and declare their data by the rules of a document type's
 *       data;</li>
 *   <li>document types belong to the module, each name once;</li>
 *   <li>every document type declares its data exactly once with a positive current version, and its bootstrap
 *       registers a schema for exactly that version, no schema above it and no fix that leads above it;</li>
 *   <li>every document type declares its initial content, and a codec, unless its value type is a public record
 *       from which the codec is derived;</li>
 *   <li>the formats of a document type have valid, distinct names and non-blank display names, and their
 *       descriptions and translations follow the rules of descriptions and translations;</li>
 *   <li>a document type declares its progress at most once;</li>
 *   <li>a module declares at most {@value #MAX_ACTIVITIES} activities;</li>
 *   <li>activities have valid, distinct ids and a display name, follow the rules of descriptions and translations,
 *       and name as areas only document types the module declares, each once; an activity is not both done per
 *       language and in the source language, and names at most one illustration, one the module declares;</li>
 *   <li>illustrations have valid, distinct names, at most {@value IllustrationDefinition#MAX_ILLUSTRATIONS} of them,
 *       and scenes that follow the rules of {@link IllustrationSpec}; the cover is declared at most once and names a
 *       declared illustration;</li>
 *   <li>the work queues of a document type have valid ids, distinct within the type, an open state rather than
 *       {@link ProgressState#DONE}, and serve only activities the module declares;</li>
 *   <li>a document type declares its work at most once, and has queues exactly when it declares work;</li>
 *   <li>a document type declares its languages at most once;</li>
 *   <li>folder templates have valid, distinct names, at most {@value #MAX_FOLDER_TEMPLATES} of them; their files are
 *       checked when the server loads the module.</li>
 * </ul>
 * Releases and screenshots are checked as well, by the rules of {@link ReleaseNotesSpec}, but a release or a
 * screenshot that breaks one is left out and named in {@link ReleaseNotes#warnings()} instead of failing the
 * definition: news never keeps a module from loading.
 * The bootstrap's {@code registerSchemas} and {@code registerFixes} run during the check, against recording
 * registries; they must therefore not depend on running only once.
 *
 * <p>Instances are immutable and thread-safe as far as the declared codecs, bootstraps and suppliers are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParisonModule
 * @see ModuleDefinitionException
 */
public final class ModuleDefinition {

    /**
     * The maximum number of characters of a display name.
     */
    public static final int MAX_DISPLAY_NAME_LENGTH = 64;

    /**
     * The maximum number of characters of a version, the module's own or one of its releases: the server keeps every
     * version it has run and every version a person has heard of, and a longer one would not fit.
     *
     * @since 0.1.0
     */
    public static final int MAX_VERSION_LENGTH = 64;

    /**
     * The maximum number of characters of an icon name.
     */
    public static final int MAX_ICON_LENGTH = 48;

    /**
     * The maximum number of activities one module declares.
     *
     * <p>Each activity is a card a person reads before they enter a project, and a project's people keep what they
     * chose and were asked about per activity; a module whose work needs more cards than this asks too much at once.
     */
    public static final int MAX_ACTIVITIES = 16;

    /**
     * The most folder templates a module may ship.
     */
    public static final int MAX_FOLDER_TEMPLATES = 16;

    /**
     * The most kinds of reference a module declares.
     */
    public static final int MAX_REFERENCE_KINDS = 32;

    /**
     * The module id.
     */
    @NotNull
    private final ModuleId id;

    /**
     * The module version.
     */
    @NotNull
    private final SemanticVersion version;

    /**
     * The accepted host API versions.
     */
    @NotNull
    private final VersionRange requiresHost;

    /**
     * The icon names of the document types that declare one, by type name.
     */
    @NotNull
    private final Map<String, String> documentIcons;

    /**
     * The name users see, with its translations.
     */
    @NotNull
    private final LocalizedText displayName;

    /**
     * The one-line description of the module, or {@code null} if the module declares none.
     */
    @Nullable
    private final LocalizedText description;

    /**
     * The name of the module's icon, or {@code null} if the module declares none.
     */
    @Nullable
    private final String icon;

    /**
     * The dependencies in declaration order.
     */
    @NotNull
    private final List<ModuleDependency> dependencies;

    /**
     * The document types in declaration order.
     */
    @NotNull
    private final List<DocumentDefinition<?>> documents;

    /**
     * The activities in declaration order.
     */
    @NotNull
    private final List<ActivityDefinition> activities;

    /**
     * The illustrations in declaration order.
     */
    @NotNull
    private final List<IllustrationDefinition> illustrations;

    /**
     * The name of the cover illustration, or {@code null} if the module declares none.
     */
    @Nullable
    private final String coverIllustration;

    /**
     * The extension points in declaration order.
     */
    @NotNull
    private final List<ExtensionPoint<?>> extensionPoints;

    /**
     * The checked releases and screenshots.
     */
    @NotNull
    private final ReleaseNotes releaseNotes;

    /**
     * The integrations in declaration order.
     */
    @NotNull
    private final List<IntegrationDefinition> integrations;

    /**
     * The names of the folder templates the module ships, in declaration order.
     */
    @NotNull
    private final List<String> folderTemplates;

    /**
     * The services the module publishes, in declaration order.
     */
    @NotNull
    private final List<ServiceDefinition<?>> services;

    /**
     * The payload types the module declares, in declaration order.
     */
    @NotNull
    private final List<PayloadDefinition> payloads;

    /**
     * The kinds of reference the module declares, in declaration order.
     */
    @NotNull
    private final List<ReferenceKind> referenceKinds;

    /**
     * The describers of the described extension points, by point id.
     */
    @NotNull
    private final Map<String, Function<Object, ? extends JsonNode>> describers;

    /**
     * The tools the module offers to agents, in declaration order.
     */
    @NotNull
    private final List<ToolDefinition<?, ?>> tools;

    /**
     * The prompts the module offers to agents, in declaration order.
     */
    @NotNull
    private final List<PromptDefinition<?>> prompts;

    /**
     * The resources the module offers to agents, in declaration order.
     */
    @NotNull
    private final List<ResourceDefinition> resources;

    /**
     * The scopes the module declares, in declaration order.
     */
    @NotNull
    private final List<ScopeDefinition> scopes;

    /**
     * The legal declaration, or {@code null} if the module declares none.
     */
    @Nullable
    private final ModuleLegal legal;

    /**
     * The actions, project checks and payload codecs the module declares.
     */
    @NotNull
    private final ModuleRecorder.Rules rules;

    /**
     * Creates a definition from checked parts.
     *
     * @param id           the module id
     * @param version      the module version
     * @param requiresHost the accepted host API versions
     * @param displayName  the name users see, with its translations
     * @param description  the description, or {@code null} if the module declares none
     * @param icon         the checked icon name, or {@code null} if the module declares none
     * @param dependencies the dependencies in declaration order
     * @param documents    the document types in declaration order
     * @param activities   the activities in declaration order
     * @param illustrations the illustrations in declaration order
     * @param cover        the name of the cover illustration, or {@code null} if the module declares none
     * @param points       the extension points in declaration order
     * @param integrations the integrations in declaration order
     * @param releaseNotes the checked releases and screenshots
     * @param folderTemplates the names of the folder templates in declaration order
     * @param services     the services in declaration order
     * @param payloads     the payload types in declaration order
     * @param referenceKinds the kinds of reference in declaration order
     * @param describers   the describers of the described extension points, by point id
     * @param documentIcons the icon names of the document types that declare one, by type name
     * @param tools        the tools in declaration order
     * @param prompts      the prompts in declaration order
     * @param resources    the resources in declaration order
     * @param scopes       the scopes in declaration order
     * @param legal        the legal declaration, or {@code null} if the module declares none
     * @param rules        the actions, project checks and payload codecs
     */
    private ModuleDefinition(@NotNull final ModuleId id,
                             @NotNull final SemanticVersion version,
                             @NotNull final VersionRange requiresHost,
                             @NotNull final LocalizedText displayName,
                             @Nullable final LocalizedText description,
                             @Nullable final String icon,
                             @NotNull final List<ModuleDependency> dependencies,
                             @NotNull final List<DocumentDefinition<?>> documents,
                             @NotNull final List<ActivityDefinition> activities,
                             @NotNull final List<IllustrationDefinition> illustrations,
                             @Nullable final String cover,
                             @NotNull final List<ExtensionPoint<?>> points,
                             @NotNull final List<IntegrationDefinition> integrations,
                             @NotNull final ReleaseNotes releaseNotes,
                             @NotNull final List<String> folderTemplates,
                             @NotNull final List<ServiceDefinition<?>> services,
                             @NotNull final List<PayloadDefinition> payloads,
                             @NotNull final List<ReferenceKind> referenceKinds,
                             @NotNull final Map<String, Function<Object, ? extends JsonNode>> describers,
                             @NotNull final Map<String, String> documentIcons,
                             @NotNull final List<ToolDefinition<?, ?>> tools,
                             @NotNull final List<PromptDefinition<?>> prompts,
                             @NotNull final List<ResourceDefinition> resources,
                             @NotNull final List<ScopeDefinition> scopes,
                             @Nullable final ModuleLegal legal,
                             @NotNull final ModuleRecorder.Rules rules) {
        this.legal = legal;
        this.id = id;
        this.version = version;
        this.requiresHost = requiresHost;
        this.displayName = displayName;
        this.description = description;
        this.icon = icon;
        this.documentIcons = Map.copyOf(documentIcons);
        this.dependencies = List.copyOf(dependencies);
        this.documents = List.copyOf(documents);
        this.activities = List.copyOf(activities);
        this.illustrations = List.copyOf(illustrations);
        this.coverIllustration = cover;
        this.extensionPoints = List.copyOf(points);
        this.integrations = List.copyOf(integrations);
        this.releaseNotes = releaseNotes;
        this.folderTemplates = List.copyOf(folderTemplates);
        this.services = List.copyOf(services);
        this.payloads = List.copyOf(payloads);
        this.referenceKinds = List.copyOf(referenceKinds);
        this.describers = Map.copyOf(describers);
        this.tools = List.copyOf(tools);
        this.prompts = List.copyOf(prompts);
        this.resources = List.copyOf(resources);
        this.scopes = List.copyOf(scopes);
        this.rules = rules;
    }

    /**
     * Runs the declaration of a module and checks it.
     *
     * @param module the module to define
     * @return the checked definition
     * @throws NullPointerException if {@code module} is {@code null}
     * @throws ModuleDefinitionException if the declaration breaks any of the rules described on
     *                                   {@link ModuleDefinition}; the exception lists every problem
     */
    @NotNull
    @Contract("_ -> new")
    public static ModuleDefinition of(@NotNull final ParisonModule module) {
        Objects.requireNonNull(module, "module");
        return ModuleRecorder.define(module, ModuleDefinition::new);
    }

    /**
     * Returns the module id.
     *
     * @return the id
     */
    @NotNull
    public ModuleId id() {
        return this.id;
    }

    /**
     * Returns the module version.
     *
     * @return the version
     */
    @NotNull
    public SemanticVersion version() {
        return this.version;
    }

    /**
     * Returns the host API versions the module runs on.
     *
     * @return the range
     */
    @NotNull
    public VersionRange requiresHost() {
        return this.requiresHost;
    }

    /**
     * Returns the name users see.
     *
     * @return the display name
     */
    @NotNull
    public String displayName() {
        return this.displayName.text();
    }

    /**
     * Returns the name users see, with its translations.
     *
     * @return the display name in the module's own language and the translations declared with
     *         {@link ModuleSpec#displayName(String, String)}
     */
    @NotNull
    public LocalizedText localizedDisplayName() {
        return this.displayName;
    }

    /**
     * Returns the one-line description of the module.
     *
     * @return the description with its translations, declared with {@link ModuleSpec#description(String)}, or empty
     *         if the module declares none
     */
    @NotNull
    public Optional<LocalizedText> localizedDescription() {
        return Optional.ofNullable(this.description);
    }

    /**
     * Returns the name of the icon the web interface shows for the documents of one of the module's types.
     *
     * @param typeName the document type's name within the module
     * @return the Lucide icon name declared with {@link DocumentSpec#icon(String)}, or empty if the type declares none
     * @throws NullPointerException if {@code typeName} is {@code null}
     */
    @NotNull
    public Optional<String> documentIcon(@NotNull final String typeName) {
        return Optional.ofNullable(this.documentIcons.get(Objects.requireNonNull(typeName, "typeName")));
    }

    /**
     * Returns the name of the icon the web interface shows for the module.
     *
     * @return the Lucide icon name declared with {@link ModuleSpec#icon(String)}, or empty if the module declares
     *         none
     */
    @NotNull
    public Optional<String> icon() {
        return Optional.ofNullable(this.icon);
    }

    /**
     * Checks the declaration of a payload type the way {@link #of(ParisonModule)} checks one a module makes with
     * {@link ModuleSpec#payload(PayloadType, DataVersion, DataFixerBootstrap)}.
     *
     * <p>Parison checks a declaration a contribution brings with
     * {@link de.splatgames.parison.module.api.payload.PayloadContribution#declaration()} the same way, so the API of an
     * extension point can ask here as soon as the contribution is made. The bootstrap is run against recording
     * registries.
     *
     * @param payload the declaration
     * @return the problems in the order of the checks; empty if the declaration is valid
     * @throws NullPointerException if {@code payload} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    public static List<String> payloadProblems(@NotNull final PayloadDefinition payload) {
        Objects.requireNonNull(payload, "payload");
        final List<String> problems = new ArrayList<>();
        DocumentRecorder.checkData("payload type", List.of(payload.type().typeReference()), payload.current(),
                payload.bootstrap(), problems);
        return List.copyOf(problems);
    }

    /**
     * Returns this definition with the payload types its contributions brought along, so that everything that asks a
     * module for its payload types finds them like declared ones.
     *
     * @param brought the payload types, checked, none of them declared by the module
     * @return this definition if {@code brought} is empty, else a copy that declares them after its own
     * @throws NullPointerException if {@code brought} is {@code null} or contains {@code null}
     * @see de.splatgames.parison.module.api.extension.IntegrationOutcome#payloads()
     * @since 0.1.0
     */
    @NotNull
    @ApiStatus.Internal
    public ModuleDefinition withPayloads(@NotNull final List<PayloadDefinition> brought) {
        if (Objects.requireNonNull(brought, "brought").isEmpty()) {
            return this;
        }
        final List<PayloadDefinition> all = new ArrayList<>(this.payloads);
        final Map<PayloadType, Codec<?>> codecs = new LinkedHashMap<>(this.rules.payloadCodecs());
        for (final PayloadDefinition payload : brought) {
            all.add(payload);
            payload.codec().ifPresent(codec -> codecs.put(payload.type(), codec));
        }
        return new ModuleDefinition(this.id, this.version, this.requiresHost, this.displayName, this.description,
                this.icon, this.dependencies, this.documents, this.activities, this.illustrations,
                this.coverIllustration, this.extensionPoints, this.integrations, this.releaseNotes,
                this.folderTemplates, this.services, all, this.referenceKinds, this.describers, this.documentIcons,
                this.tools, this.prompts, this.resources, this.scopes, this.legal, new ModuleRecorder.Rules(
                        this.rules.actions(), this.rules.checks(), codecs, this.rules.dependencyReasons(),
                        this.rules.apiPackages()));
    }

    /**
     * Checks a format the way {@link #of(ParisonModule)} checks a format a module declares for its own document type.
     *
     * <p>Parison checks a format another module contributes with
     * {@link IntegrationSpec#contributeFormat(DocumentType, DataVersion, DocumentFormat)} the same way, so a
     * contributor's test can ask here first. The checks are those of the class comment: a valid name, a non-blank
     * display name and description within their lengths, translations for languages Parison knows, and a recognition
     * that fits the format's shape and a format that can read. Whether the name is unique among the type's formats is
     * not checked here.
     *
     * @param format the format
     * @param type   the document type the format is for
     * @return the problems in the order of the checks; empty if the format passes
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<String> formatProblems(@NotNull final DocumentFormat<?> format,
                                              @NotNull final DocumentType<?> type) {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(type, "type");
        final List<String> problems = new ArrayList<>();
        final String name = format.name();
        final String nameProblem = DocumentRecorder.formatNameProblem(name, type.id());
        if (nameProblem != null) {
            problems.add(nameProblem);
        }
        DocumentRecorder.formatDetailProblems(format, name, type.id(), problems);
        return List.copyOf(problems);
    }

    /**
     * Tells whether a text is a valid icon name.
     *
     * <p>A valid name has 1 to {@value #MAX_ICON_LENGTH} characters, lower-case letters {@code a-z} and digits
     * {@code 0-9} in words joined by single hyphens, the form of the icon names of the Lucide icon set, such as
     * {@code languages} or {@code message-square}. Whether an icon of that name exists is not checked.
     *
     * @param name the text to check
     * @return {@code true} if {@code name} has the form of an icon name
     * @throws NullPointerException if {@code name} is {@code null}
     * @see ModuleSpec#icon(String)
     */
    public static boolean isValidIcon(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || name.length() > MAX_ICON_LENGTH || name.charAt(0) == '-'
                || name.charAt(name.length() - 1) == '-') {
            return false;
        }
        for (int index = 0; index < name.length(); index++) {
            final char character = name.charAt(index);
            final boolean wordCharacter = (character >= 'a' && character <= 'z') || (character >= '0'
                    && character <= '9');
            if (!wordCharacter && (character != '-' || name.charAt(index - 1) == '-')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the dependencies.
     *
     * @return the dependencies in declaration order
     */
    @NotNull
    @Unmodifiable
    public List<ModuleDependency> dependencies() {
        return this.dependencies;
    }

    /**
     * Returns what the module uses another module for, as declared with
     * {@link ModuleSpec#dependencyReason(ModuleId, String)}.
     *
     * <p>The phrase completes the sentence "<i>module</i> builds on <i>other</i> ..."; the server hands it to the
     * person who turns the module on, together with the modules that come along.
     *
     * @param module the id of the other module
     * @return the reason with its translations, or empty if the module declares none for {@code module}, including
     *         when {@code module} is no dependency
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @NotNull
    public Optional<LocalizedText> dependencyReason(@NotNull final ModuleId module) {
        return Optional.ofNullable(this.rules.dependencyReasons().get(Objects.requireNonNull(module, "module")));
    }

    /**
     * Returns the extension points the module declares.
     *
     * @return the points in declaration order; empty if the module declares none
     * @see ModuleSpec#extensionPoint(ExtensionPoint)
     */
    @NotNull
    @Unmodifiable
    public List<ExtensionPoint<?>> extensionPoints() {
        return this.extensionPoints;
    }

    /**
     * Returns the module's legal declaration.
     *
     * @return what the module declared with {@link ModuleSpec#legal()}, or empty if it declared nothing
     */
    @NotNull
    public Optional<ModuleLegal> legal() {
        return Optional.ofNullable(this.legal);
    }

    /**
     * Returns the integrations the module declares.
     *
     * <p>Neither the declaration nor this method calls an integration's supplier.
     *
     * @return the integrations in declaration order; empty if the module declares none
     * @see ModuleSpec#integration(ModuleId, Supplier)
     */
    @NotNull
    @Unmodifiable
    public List<IntegrationDefinition> integrations() {
        return this.integrations;
    }

    /**
     * Returns the integration with one module.
     *
     * @param target the id of the module the integration talks to
     * @return the integration, or empty if the module declares none with {@code target}
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    public Optional<IntegrationDefinition> integration(@NotNull final ModuleId target) {
        Objects.requireNonNull(target, "target");
        return this.integrations.stream().filter(integration -> integration.target().equals(target)).findFirst();
    }

    /**
     * Returns the services the module publishes.
     *
     * <p>Neither the declaration nor this method calls a service's provider.
     *
     * @return the services in declaration order; empty if the module publishes none
     * @see ModuleSpec#service(ServiceRef, String, ServiceProvider)
     */
    @NotNull
    @Unmodifiable
    public List<ServiceDefinition<?>> services() {
        return this.services;
    }

    /**
     * Returns the tools the module offers to agents.
     *
     * <p>Neither the declaration nor this method calls a tool's provider.
     *
     * @return the tools in declaration order; empty if the module offers none
     * @see ModuleSpec#tool(ToolRef, ToolProvider)
     */
    @NotNull
    @Unmodifiable
    public List<ToolDefinition<?, ?>> tools() {
        return this.tools;
    }

    /**
     * Returns the declaration of one of the module's tools.
     *
     * @param <I> the input record
     * @param <O> the output record
     * @param ref the tool
     * @return the declaration, or empty if the module does not offer the tool
     * @throws NullPointerException if {@code ref} is {@code null}
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public <I extends Record, O extends Record> Optional<ToolDefinition<I, O>> tool(@NotNull final ToolRef<I, O> ref) {
        Objects.requireNonNull(ref, "ref");
        return this.tools.stream().filter(tool -> tool.ref().equals(ref))
                .map(tool -> (ToolDefinition<I, O>) tool)
                .findFirst();
    }

    /**
     * Returns the actions the module declares.
     *
     * <p>Neither the declaration nor this method calls an action's provider.
     *
     * @return the actions in declaration order; empty if the module declares none
     * @see ModuleSpec#action(ActionRef, ActionProvider)
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    public List<ActionDefinition<?, ?>> actions() {
        return this.rules.actions();
    }

    /**
     * Returns the declaration of one of the module's actions.
     *
     * @param <I> the input record
     * @param <O> the output record
     * @param ref the action
     * @return the declaration, or empty if the module does not declare the action
     * @throws NullPointerException if {@code ref} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public <I extends Record, O extends Record> Optional<ActionDefinition<I, O>> action(
            @NotNull final ActionRef<I, O> ref) {
        Objects.requireNonNull(ref, "ref");
        return this.rules.actions().stream().filter(action -> action.ref().equals(ref))
                .map(action -> (ActionDefinition<I, O>) action)
                .findFirst();
    }

    /**
     * Returns the project checks the module declares; a check declared without watched types lists the module's own
     * document types.
     *
     * @return the checks in declaration order; empty if the module declares none
     * @see ModuleSpec#check(ProjectCheck, DocumentType[])
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    public List<ProjectCheckDefinition> checks() {
        return this.rules.checks();
    }

    /**
     * Returns the codec a payload type was declared with.
     *
     * @param type the payload type
     * @return the codec of the current version, or empty if the module declared the type without one or not at all
     * @throws NullPointerException if {@code type} is {@code null}
     * @see ModuleSpec#payload(PayloadType, DataVersion, DataFixerBootstrap, Codec)
     * @since 0.1.0
     */
    @NotNull
    public Optional<Codec<?>> payloadCodec(@NotNull final PayloadType type) {
        return Optional.ofNullable(this.rules.payloadCodecs().get(Objects.requireNonNull(type, "type")));
    }

    /**
     * Returns the prompts the module offers to agents.
     *
     * @return the prompts in declaration order; empty if the module offers none
     * @see ModuleSpec#prompt(PromptRef, PromptProvider)
     */
    @NotNull
    @Unmodifiable
    public List<PromptDefinition<?>> prompts() {
        return this.prompts;
    }

    /**
     * Returns the resources the module offers to agents.
     *
     * @return the resources in declaration order; empty if the module offers none
     * @see ModuleSpec#resource(ResourceRef, ResourceProvider)
     */
    @NotNull
    @Unmodifiable
    public List<ResourceDefinition> resources() {
        return this.resources;
    }

    /**
     * Returns the scopes the module declares.
     *
     * @return the scopes in declaration order; empty if the module declares none
     * @see ModuleSpec#scope(ScopeRef)
     */
    @NotNull
    @Unmodifiable
    public List<ScopeDefinition> scopes() {
        return this.scopes;
    }

    /**
     * Returns the payload types the module declares.
     *
     * <p>On a running server the payload types that contributions of the module
     * {@linkplain de.splatgames.parison.module.api.payload.PayloadContribution#declaration() declare themselves} follow
     * after them.
     *
     * @return the payload types in declaration order; empty if the module declares none
     * @see ModuleSpec#payload(PayloadType, DataVersion, DataFixerBootstrap)
     */
    @NotNull
    @Unmodifiable
    public List<PayloadDefinition> payloads() {
        return this.payloads;
    }

    /**
     * Returns the packages of the module's API: the packages of its extension point types, of the interfaces of its
     * services, and those it names with {@link ModuleSpec#apiPackage(String)}.
     *
     * <p>An API package covers its sub-packages: an API in {@code com.example.maps.api} may sort its types into
     * {@code com.example.maps.api.tileset} and further down, and all of them are part of the API. A package that lies
     * inside another listed package is therefore left out: extension point types in {@code com.example.maps.api} and
     * {@code com.example.maps.api.extension} give the one entry {@code com.example.maps.api}.
     *
     * <p>Other modules compile against these packages and must not bundle them or any of their sub-packages; the
     * manifest lists them so the server can refuse a jar that does.
     *
     * @return the package names, sorted, without duplicates and without a package that lies inside another listed
     *         one; empty if the module declares no extension point, publishes no service and names no package
     */
    @NotNull
    @Unmodifiable
    public List<String> apiPackages() {
        final List<String> packages = Stream.of(
                this.extensionPoints.stream().map(point -> point.type().getPackageName()),
                this.services.stream().map(service -> service.ref().type().getPackageName()),
                this.rules.apiPackages().stream()).flatMap(Function.identity()).distinct().sorted().toList();
        return packages.stream().filter(name -> packages.stream()
                .noneMatch(other -> name.startsWith(other + "."))).toList();
    }

    /**
     * Returns the document types.
     *
     * @return the document definitions in declaration order
     */
    @NotNull
    @Unmodifiable
    public List<DocumentDefinition<?>> documents() {
        return this.documents;
    }

    /**
     * Returns the definition of one document type.
     *
     * @param <T>  the Java type of the document content
     * @param type the document type
     * @return the definition, or empty if the module declares no document type equal to {@code type}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public <T> Optional<DocumentDefinition<T>> document(@NotNull final DocumentType<T> type) {
        Objects.requireNonNull(type, "type");
        for (final DocumentDefinition<?> document : this.documents) {
            if (document.type().equals(type)) {
                return Optional.of((DocumentDefinition<T>) document);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the activities, the things people do in a project with the module.
     *
     * @return the activity definitions in declaration order; empty if the module declares none
     * @see ModuleSpec#activity(String)
     */
    @NotNull
    @Unmodifiable
    public List<ActivityDefinition> activities() {
        return this.activities;
    }

    /**
     * Returns the definition of one activity.
     *
     * @param id the id of the activity
     * @return the definition, or empty if the module declares no activity of that id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<ActivityDefinition> activity(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.activities.stream().filter(activity -> activity.id().equals(id)).findFirst();
    }

    /**
     * Returns the illustrations, the pictures the module ships in its jar.
     *
     * @return the illustration definitions in declaration order; empty if the module declares none
     * @see ModuleSpec#illustration(String)
     */
    @NotNull
    @Unmodifiable
    public List<IllustrationDefinition> illustrations() {
        return this.illustrations;
    }

    /**
     * Returns the definition of one illustration.
     *
     * @param name the name of the illustration
     * @return the definition, or empty if the module declares no illustration of that name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<IllustrationDefinition> illustration(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.illustrations.stream().filter(illustration -> illustration.name().equals(name)).findFirst();
    }

    /**
     * Returns the name of the illustration that stands for the module as a whole.
     *
     * @return the name declared with {@link ModuleSpec#coverIllustration(String)}, or empty if the module declares
     *         none
     */
    @NotNull
    public Optional<String> coverIllustration() {
        return Optional.ofNullable(this.coverIllustration);
    }

    /**
     * Returns the module's checked release notes: its releases, its screenshots and its illustrations.
     *
     * @return the release notes; their warnings name every release and screenshot that was left out
     * @see ReleaseNotesSpec
     */
    @NotNull
    public ReleaseNotes releaseNotes() {
        return this.releaseNotes;
    }

    /**
     * Returns the kinds of reference the module declares.
     *
     * @return the kinds in declaration order; empty if the module declares none
     * @see ModuleSpec#referenceKind(ReferenceKind)
     */
    @NotNull
    @Unmodifiable
    public List<ReferenceKind> referenceKinds() {
        return this.referenceKinds;
    }

    /**
     * Tells whether the module declares an extension point as described, so that the browser may read what is
     * contributed to it.
     *
     * @param pointId the point's id, such as {@code core.map/object-kinds@1}
     * @return {@code true} if the module declares the point with a describer
     * @throws NullPointerException if {@code pointId} is {@code null}
     * @see ModuleSpec#extensionPoint(ExtensionPoint, Function)
     */
    public boolean describes(@NotNull final String pointId) {
        return this.describers.containsKey(Objects.requireNonNull(pointId, "pointId"));
    }

    /**
     * Describes a contribution to one of the module's described extension points, as the browser reads it.
     *
     * <p>The describer runs through {@link Contributed#call(Function)}, so a describer that throws or returns
     * {@code null} is contained, reported against the contributor, and answers empty; the answer is a copy the caller
     * may keep.
     *
     * @param contribution the contribution, to a point of this module
     * @return the description, or empty if the point is not described or the describer failed
     * @throws NullPointerException if {@code contribution} is {@code null}
     */
    @NotNull
    public Optional<JsonNode> describe(@NotNull final Contributed<?> contribution) {
        final Function<Object, ? extends JsonNode> describer = this.describers.get(Objects.requireNonNull(
                contribution, "contribution").point().id());
        if (describer == null) {
            return Optional.empty();
        }
        return contribution.call(describer::apply).map(JsonNode::deepCopy);
    }

    /**
     * Returns the names of the folder templates the module ships in its jar.
     *
     * <p>Each name's file is {@link FolderTemplate#entry(String)}; the server reads and checks it when it loads the
     * module.
     *
     * @return the names in declaration order; empty if the module ships none
     * @see ModuleSpec#folderTemplate(String)
     */
    @NotNull
    @Unmodifiable
    public List<String> folderTemplates() {
        return this.folderTemplates;
    }

    /**
     * Returns the module's releases.
     *
     * @return the releases that passed the checks, newest first; empty if the module declares none
     * @see ReleaseNotesSpec#release(String)
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseDefinition> releases() {
        return this.releaseNotes.releases();
    }

    /**
     * Returns the module's screenshots.
     *
     * @return the screenshots whose declaration passed the checks, in declaration order
     * @see ReleaseNotesSpec#screenshot(String)
     */
    @NotNull
    @Unmodifiable
    public List<ScreenshotDefinition> screenshots() {
        return this.releaseNotes.screenshots();
    }

    /**
     * Describes the definition by module id and version.
     *
     * @return for example {@code ModuleDefinition[acme.quests 1.0.0]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ModuleDefinition[" + this.id + " " + this.version + "]";
    }
}
