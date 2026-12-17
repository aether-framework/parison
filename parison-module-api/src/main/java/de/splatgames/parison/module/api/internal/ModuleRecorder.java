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

package de.splatgames.parison.module.api.internal;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleDependency;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.action.ActionDefinition;
import de.splatgames.parison.module.api.action.ActionProvider;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.ActionSpec;
import de.splatgames.parison.module.api.action.internal.DeclaredAction;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.activity.ActivitySpec;
import de.splatgames.parison.module.api.check.ProjectCheck;
import de.splatgames.parison.module.api.check.ProjectCheckDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.UniqueKey;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.IntegrationDefinition;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.media.ClipSpec;
import de.splatgames.parison.module.api.media.FramesSpec;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.media.IllustrationSpec;
import de.splatgames.parison.module.api.media.SceneStep;
import de.splatgames.parison.module.api.media.ScreenshotSpec;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.prompt.PromptDefinition;
import de.splatgames.parison.module.api.prompt.PromptProvider;
import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.prompt.PromptSpec;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.release.AreaSpec;
import de.splatgames.parison.module.api.legal.LegalSpec;
import de.splatgames.parison.module.api.legal.ModuleLegal;
import de.splatgames.parison.module.api.release.ReleaseNotes;
import de.splatgames.parison.module.api.release.ReleaseNotesSpec;
import de.splatgames.parison.module.api.release.ReleaseRecorder;
import de.splatgames.parison.module.api.release.ReleaseSpec;
import de.splatgames.parison.module.api.resource.ResourceDefinition;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.resource.ResourceSpec;
import de.splatgames.parison.module.api.scope.ScopeDefinition;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeSpec;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.ServiceProvider;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.tool.ToolDefinition;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolSpec;
import de.splatgames.parison.module.api.tool.internal.DeclaredPrompt;
import de.splatgames.parison.module.api.tool.internal.DeclaredResource;
import de.splatgames.parison.module.api.tool.internal.DeclaredScope;
import de.splatgames.parison.module.api.tool.internal.DeclaredTool;
import de.splatgames.parison.module.api.tool.internal.ResourceTemplates;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import de.splatgames.parison.module.api.work.ProgressFacet;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Records the declaration of a module and checks it afterwards: the specification that
 * {@link ModuleDefinition#of(ParisonModule)} hands to {@link ParisonModule#define(ModuleSpec)}, and that
 * {@link ReleaseNotes#declare(String, java.util.Collection, Consumer)} hands to a declaration of release notes.
 *
 * <p>The class is internal to Parison and not for modules; a module reads its definition through
 * {@link ModuleDefinition}. Instances are confined to the thread that runs the declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ModuleRecorder implements ModuleSpec {

    /**
     * Every declared id, to report missing and repeated declarations.
     */
    @NotNull
    private final List<ModuleId> ids = new ArrayList<>();

    /**
     * Every declared version text.
     */
    @NotNull
    private final List<String> versions = new ArrayList<>();

    /**
     * Every declared host range text.
     */
    @NotNull
    private final List<String> hostRanges = new ArrayList<>();

    /**
     * Every declared display name and translation of it.
     */
    @NotNull
    private final Texts displayNames = new Texts();

    /**
     * Every declared description and translation of it.
     */
    @NotNull
    private final Texts descriptions = new Texts();

    /**
     * Every declared icon name.
     */
    @NotNull
    private final List<String> icons = new ArrayList<>();

    /**
     * Every declared dependency as module and range text, in declaration order.
     */
    @NotNull
    private final List<DeclaredDependency> dependencies = new ArrayList<>();

    /**
     * Every declared reason of a dependency and translation of it, by the other module, in declaration order.
     */
    @NotNull
    private final Map<ModuleId, Texts> dependencyReasons = new LinkedHashMap<>();

    /**
     * Every declared extension point, in declaration order.
     */
    @NotNull
    private final List<ExtensionPoint<?>> extensionPoints = new ArrayList<>();

    /**
     * The describers of the points declared as described, by point id; the first declaration of a point wins.
     */
    @NotNull
    private final Map<String, Function<Object, ? extends JsonNode>> describers = new LinkedHashMap<>();

    /**
     * Every declared integration as target and supplier, in declaration order.
     */
    @NotNull
    private final List<Map.Entry<ModuleId, Supplier<? extends ModuleIntegration>>> integrations =
            new ArrayList<>();

    /**
     * Every published service as reference, version text and provider, in declaration order.
     */
    @NotNull
    private final List<DeclaredService<?>> services = new ArrayList<>();

    /**
     * The API packages the module names itself, in declaration order.
     */
    @NotNull
    private final Set<String> apiPackages = new LinkedHashSet<>();

    /**
     * Every offered tool, in declaration order.
     */
    @NotNull
    private final List<DeclaredTool<?, ?>> tools = new ArrayList<>();

    /**
     * Every offered prompt, in declaration order.
     */
    @NotNull
    private final List<DeclaredPrompt<?>> prompts = new ArrayList<>();

    /**
     * Every offered kind of resource, in declaration order.
     */
    @NotNull
    private final List<DeclaredResource> resources = new ArrayList<>();

    /**
     * Every declared scope, in declaration order.
     */
    @NotNull
    private final List<DeclaredScope> scopes = new ArrayList<>();

    /**
     * Every declared payload type with its version and bootstrap, in declaration order.
     */
    @NotNull
    private final List<DeclaredPayload> payloads = new ArrayList<>();

    /**
     * The codecs of the payload types declared with one, by type.
     */
    @NotNull
    private final Map<PayloadType, Codec<?>> payloadCodecs = new LinkedHashMap<>();

    /**
     * Every declared action, in declaration order.
     */
    @NotNull
    private final List<DeclaredAction<?, ?>> actions = new ArrayList<>();

    /**
     * Every declared project check with the types it was given, in declaration order.
     */
    @NotNull
    private final List<ProjectCheckDefinition> projectChecks = new ArrayList<>();

    /**
     * Every declared document type with its recorder, in declaration order.
     */
    @NotNull
    private final List<DocumentRecorder<?>> documents = new ArrayList<>();

    /**
     * Every declared activity with its recorder, in declaration order.
     */
    @NotNull
    private final List<ActivityRecorder> activities = new ArrayList<>();

    /**
     * Every declared illustration with its recorder, in declaration order.
     */
    @NotNull
    private final List<IllustrationRecorder> illustrations = new ArrayList<>();

    /**
     * Every declared cover illustration name.
     */
    @NotNull
    private final List<String> covers = new ArrayList<>();

    /**
     * Every declared folder template name, in declaration order.
     */
    @NotNull
    private final List<String> folderTemplates = new ArrayList<>();

    /**
     * Every declared kind of reference, in declaration order.
     */
    @NotNull
    private final List<ReferenceKind> referenceKinds = new ArrayList<>();

    /**
     * Every declared release and screenshot.
     */
    @NotNull
    private final ReleaseRecorder notes = new ReleaseRecorder(this::ensureOpen);

    /**
     * The legal declaration.
     */
    private final LegalRecorder legal = new LegalRecorder();

    /**
     * Set when {@code define} has returned; later calls mean the module kept the specification.
     */
    private boolean closed;

    /**
     * Creates an empty recorder.
     */
    ModuleRecorder() {
    }

    /**
     * Runs the declaration of a module and checks it.
     *
     * <p>{@link ModuleDefinition#of(ParisonModule)} is the entry point; it passes its own constructor as
     * {@code factory}, so the checked definition is built where its fields are.
     *
     * @param module  the module to define
     * @param factory builds the definition from the checked parts
     * @return the checked definition
     * @throws ModuleDefinitionException if the declaration breaks a rule; the exception lists every problem
     * @throws IllegalStateException if the declaration calls the specification after it returned
     */
    @NotNull
    public static ModuleDefinition define(@NotNull final ParisonModule module, @NotNull final Factory factory) {
        final ModuleRecorder recorder = new ModuleRecorder();
        module.define(recorder);
        recorder.closed = true;
        return recorder.check(module.getClass(), factory);
    }

    /**
     * Runs a declaration of release notes outside a module and checks it.
     *
     * <p>{@link ReleaseNotes#declare(String, java.util.Collection, Consumer)} is the entry point. A declaration of
     * release notes may declare illustrations, which this recorder checks.
     *
     * @param version     the owner's version
     * @param languages   the languages texts are expected in
     * @param declaration declares the release notes
     * @return the checked release notes
     * @throws IllegalArgumentException if an illustration breaks a rule; the message lists every problem
     * @throws IllegalStateException if the declaration calls the specification after it returned
     */
    @NotNull
    public static ReleaseNotes declareNotes(@NotNull final SemanticVersion version,
                                            @NotNull final List<String> languages,
                                            @NotNull final Consumer<? super ReleaseNotesSpec> declaration) {
        final ModuleRecorder recorder = new ModuleRecorder();
        declaration.accept(recorder);
        recorder.closed = true;
        final List<String> problems = new ArrayList<>();
        final List<IllustrationDefinition> illustrations = recorder.checkIllustrations(problems);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("The release notes have problems: " + String.join("; ", problems));
        }
        final Set<String> names = new LinkedHashSet<>();
        illustrations.forEach(illustration -> names.add(illustration.name()));
        return recorder.notes.check(new ReleaseRecorder.Context(version, null, Set.of(), Map.of(), names,
                languages), illustrations);
    }

    /**
     * Records the module id.
     *
     * @param moduleId the id
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec id(@NotNull final ModuleId moduleId) {
        this.ensureOpen();
        this.ids.add(Objects.requireNonNull(moduleId, "id"));
        return this;
    }

    /**
     * Records the module version.
     *
     * @param moduleVersion the version text
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec version(@NotNull final String moduleVersion) {
        this.ensureOpen();
        this.versions.add(Objects.requireNonNull(moduleVersion, "version"));
        return this;
    }

    /**
     * Records the host range.
     *
     * @param range the range text
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec requiresHost(@NotNull final String range) {
        this.ensureOpen();
        this.hostRanges.add(Objects.requireNonNull(range, "range"));
        return this;
    }

    /**
     * Records the display name.
     *
     * @param name the display name
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec displayName(@NotNull final String name) {
        this.ensureOpen();
        this.displayNames.defaults.add(Objects.requireNonNull(name, "name"));
        return this;
    }

    /**
     * Records a translation of the display name.
     *
     * @param languageTag the language tag
     * @param name        the translated name
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec displayName(@NotNull final String languageTag, @NotNull final String name) {
        this.ensureOpen();
        this.displayNames.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                Objects.requireNonNull(name, "name")));
        return this;
    }

    /**
     * Returns the legal declaration.
     *
     * @return the recorder of the legal declaration
     */
    @NotNull
    @Override
    public LegalSpec legal() {
        this.ensureOpen();
        return this.legal;
    }

    /**
     * Records the description.
     *
     * @param description the description
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec description(@NotNull final String description) {
        this.ensureOpen();
        this.descriptions.defaults.add(Objects.requireNonNull(description, "description"));
        return this;
    }

    /**
     * Records a translation of the description.
     *
     * @param languageTag the language tag
     * @param description the translated description
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec description(@NotNull final String languageTag, @NotNull final String description) {
        this.ensureOpen();
        this.descriptions.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                Objects.requireNonNull(description, "description")));
        return this;
    }

    /**
     * Records the icon name.
     *
     * @param name the icon name
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec icon(@NotNull final String name) {
        this.ensureOpen();
        this.icons.add(Objects.requireNonNull(name, "name"));
        return this;
    }

    /**
     * Records a dependency.
     *
     * @param module the other module
     * @param range  the range text
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec dependsOn(@NotNull final ModuleId module, @NotNull final String range) {
        this.ensureOpen();
        this.dependencies.add(new DeclaredDependency(Objects.requireNonNull(module, "module"),
                Objects.requireNonNull(range, "range"), false));
        return this;
    }

    /**
     * Records an optional dependency.
     *
     * @param module the other module
     * @param range  the range text
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec optionalDependency(@NotNull final ModuleId module, @NotNull final String range) {
        this.ensureOpen();
        this.dependencies.add(new DeclaredDependency(Objects.requireNonNull(module, "module"),
                Objects.requireNonNull(range, "range"), true));
        return this;
    }

    /**
     * Records the reason of a dependency.
     *
     * @param module the other module
     * @param reason the reason
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec dependencyReason(@NotNull final ModuleId module, @NotNull final String reason) {
        this.ensureOpen();
        Objects.requireNonNull(reason, "reason");
        this.dependencyReasons.computeIfAbsent(Objects.requireNonNull(module, "module"), key -> new Texts())
                .defaults.add(reason);
        return this;
    }

    /**
     * Records a translation of the reason of a dependency.
     *
     * @param module      the other module
     * @param languageTag the language tag
     * @param reason      the translated reason
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec dependencyReason(@NotNull final ModuleId module,
                                       @NotNull final String languageTag,
                                       @NotNull final String reason) {
        this.ensureOpen();
        Objects.requireNonNull(module, "module");
        final Map.Entry<String, String> translation = Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                Objects.requireNonNull(reason, "reason"));
        this.dependencyReasons.computeIfAbsent(module, key -> new Texts()).translations.add(translation);
        return this;
    }

    /**
     * Records an extension point.
     *
     * @param <T>   the type of the point
     * @param point the point
     * @return this recorder
     */
    @NotNull
    @Override
    public <T> ModuleSpec extensionPoint(@NotNull final ExtensionPoint<T> point) {
        this.ensureOpen();
        this.extensionPoints.add(Objects.requireNonNull(point, "point"));
        return this;
    }

    /**
     * Records a described extension point.
     *
     * @param <T>      the type of the point
     * @param point    the point
     * @param describe the describer
     * @return this recorder
     */
    @NotNull
    @Override
    public <T> ModuleSpec extensionPoint(@NotNull final ExtensionPoint<T> point,
                                         @NotNull final Function<? super T, ? extends JsonNode> describe) {
        this.extensionPoint(point);
        Objects.requireNonNull(describe, "describe");
        this.describers.putIfAbsent(point.id(), value -> describe.apply(point.type().cast(value)));
        return this;
    }

    /**
     * Records an integration without calling its supplier.
     *
     * @param target      the target module
     * @param integration the supplier
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec integration(@NotNull final ModuleId target,
                                  @NotNull final Supplier<? extends ModuleIntegration> integration) {
        this.ensureOpen();
        this.integrations.add(Map.entry(Objects.requireNonNull(target, "target"),
                Objects.requireNonNull(integration, "integration")));
        return this;
    }

    /**
     * Records a service without calling its provider.
     *
     * @param <S>      the interface of the service
     * @param ref      the service
     * @param version  the version text
     * @param provider the provider
     * @return this recorder
     */
    @NotNull
    @Override
    public <S> ModuleSpec service(@NotNull final ServiceRef<S> ref,
                                  @NotNull final String version,
                                  @NotNull final ServiceProvider<? extends S> provider) {
        this.ensureOpen();
        this.services.add(new DeclaredService<>(Objects.requireNonNull(ref, "ref"),
                Objects.requireNonNull(version, "version"), Objects.requireNonNull(provider, "provider")));
        return this;
    }

    /**
     * Records a package of the module's API.
     *
     * @param name the package name
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec apiPackage(@NotNull final String name) {
        this.ensureOpen();
        this.apiPackages.add(Objects.requireNonNull(name, "name"));
        return this;
    }

    /**
     * Records a tool without calling its provider.
     *
     * @param <I>      the input record
     * @param <O>      the output record
     * @param ref      the tool
     * @param provider the tool's code
     * @return the tool's recorder
     */
    @NotNull
    @Override
    public <I extends Record, O extends Record> ToolSpec<I, O> tool(@NotNull final ToolRef<I, O> ref,
                                                                    @NotNull final ToolProvider<I, O> provider) {
        this.ensureOpen();
        final DeclaredTool<I, O> tool = new DeclaredTool<>(ref, provider);
        this.tools.add(tool);
        return tool;
    }

    /**
     * Records a prompt without calling its provider.
     *
     * @param <A>      the argument record
     * @param ref      the prompt
     * @param provider renders the prompt
     * @return the prompt's recorder
     */
    @NotNull
    @Override
    public <A extends Record> PromptSpec<A> prompt(@NotNull final PromptRef<A> ref,
                                                   @NotNull final PromptProvider<A> provider) {
        this.ensureOpen();
        final DeclaredPrompt<A> prompt = new DeclaredPrompt<>(ref, provider);
        this.prompts.add(prompt);
        return prompt;
    }

    /**
     * Records a kind of resource without calling its provider.
     *
     * @param ref      the resources
     * @param provider lists and reads them
     * @return the resources' recorder
     */
    @NotNull
    @Override
    public ResourceSpec resource(@NotNull final ResourceRef ref, @NotNull final ResourceProvider provider) {
        this.ensureOpen();
        final DeclaredResource resource = new DeclaredResource(ref, provider);
        this.resources.add(resource);
        return resource;
    }

    /**
     * Records a scope.
     *
     * @param ref the scope
     * @return the scope's recorder
     */
    @NotNull
    @Override
    public ScopeSpec scope(@NotNull final ScopeRef ref) {
        this.ensureOpen();
        final DeclaredScope scope = new DeclaredScope(ref);
        this.scopes.add(scope);
        return scope;
    }

    /**
     * Checks the declarations agents use: scopes, tools, prompts and resources.
     *
     * @param moduleId the module's own id, or {@code null} if it is missing
     * @param problems receives the problems
     * @return the checked declarations
     */
    @NotNull
    private AgentParts checkAgentParts(@Nullable final ModuleId moduleId, @NotNull final List<String> problems) {
        final List<ScopeDefinition> checkedScopes = new ArrayList<>();
        final Set<ScopeRef> scopeRefs = new LinkedHashSet<>();
        for (final DeclaredScope scope : this.scopes) {
            if (!scopeRefs.add(scope.ref())) {
                problems.add("The scope " + scope.ref() + " is declared more than once; declare each scope once");
                continue;
            }
            final ScopeDefinition definition = scope.check(moduleId, problems);
            if (definition != null) {
                checkedScopes.add(definition);
            }
        }
        final List<ToolDefinition<?, ?>> checkedTools = new ArrayList<>();
        final Set<String> ids = new LinkedHashSet<>();
        for (final DeclaredTool<?, ?> tool : this.tools) {
            if (!ids.add(tool.ref().id())) {
                problems.add("The tool " + tool.ref().id() + " is offered more than once; offer each tool once");
                continue;
            }
            final ToolDefinition<?, ?> definition = tool.check(moduleId, scopeRefs, problems);
            if (definition != null) {
                checkedTools.add(definition);
            }
        }
        final List<PromptDefinition<?>> checkedPrompts = new ArrayList<>();
        for (final DeclaredPrompt<?> prompt : this.prompts) {
            if (!ids.add(prompt.ref().id())) {
                problems.add("The prompt " + prompt.ref().id() + " has the id of another tool or prompt; give it "
                        + "a name of its own");
                continue;
            }
            final PromptDefinition<?> definition = prompt.check(moduleId, problems);
            if (definition != null) {
                checkedPrompts.add(definition);
            }
        }
        final List<ResourceDefinition> checkedResources = new ArrayList<>();
        final Set<String> resourceIds = new LinkedHashSet<>();
        for (final DeclaredResource resource : this.resources) {
            if (!resourceIds.add(resource.ref().id())) {
                problems.add("The resource " + resource.ref().id() + " is offered more than once; offer it once");
                continue;
            }
            final ResourceDefinition definition = resource.check(moduleId, problems);
            if (definition != null) {
                checkedResources.add(definition);
            }
        }
        ResourceTemplates.checkDistinct(checkedResources, problems);
        final List<ActionDefinition<?, ?>> checkedActions = new ArrayList<>();
        final Set<String> actionIds = new LinkedHashSet<>();
        for (final DeclaredAction<?, ?> action : this.actions) {
            if (!actionIds.add(action.ref().id())) {
                problems.add("The action " + action.ref().id() + " is declared more than once; declare each action "
                        + "once");
                continue;
            }
            final ActionDefinition<?, ?> definition = action.check(moduleId, scopeRefs, problems);
            if (definition != null) {
                checkedActions.add(definition);
            }
        }
        final Map<String, String> makers = new HashMap<>();
        final Map<String, String> writers = new HashMap<>();
        for (final ActionDefinition<?, ?> action : checkedActions) {
            for (final DocumentType<?> type : action.creates().keySet()) {
                final String other = makers.putIfAbsent(type.id(), action.ref().id());
                if (other != null) {
                    problems.add("The document type " + type.id() + " is made by both the action " + other
                            + " and the action " + action.ref().id() + "; declare .creates(...) on one of them");
                }
            }
            for (final DocumentType<?> type : action.texts().keySet()) {
                final String other = writers.putIfAbsent(type.id(), action.ref().id());
                if (other != null) {
                    problems.add("The texts of the document type " + type.id() + " are written by both the action "
                            + other + " and the action " + action.ref().id() + "; declare .writesTexts(...) on one "
                            + "of them");
                }
            }
        }
        return new AgentParts(checkedTools, checkedPrompts, checkedResources, checkedScopes, checkedActions);
    }

    /**
     * The checked declarations agents use.
     *
     * @param tools     the tools in declaration order
     * @param prompts   the prompts in declaration order
     * @param resources the resources in declaration order
     * @param scopes    the scopes in declaration order
     * @param actions   the actions in declaration order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record AgentParts(@NotNull List<ToolDefinition<?, ?>> tools,
                              @NotNull List<PromptDefinition<?>> prompts,
                              @NotNull List<ResourceDefinition> resources,
                              @NotNull List<ScopeDefinition> scopes,
                              @NotNull List<ActionDefinition<?, ?>> actions) {
    }

    /**
     * Checks the recorded project checks: every watched type belongs to the module or to a module it depends on, and
     * is named once per check; a check that names no type watches the module's own types.
     *
     * @param moduleId the module's own id, or {@code null} if it is missing
     * @param problems receives the problems
     * @return the checks in declaration order
     */
    @NotNull
    private List<ProjectCheckDefinition> checkProjectChecks(@Nullable final ModuleId moduleId,
                                                            @NotNull final List<String> problems) {
        final List<ProjectCheckDefinition> checked = new ArrayList<>();
        final List<DocumentType<?>> own = new ArrayList<>();
        this.documents.forEach(document -> own.add(document.type));
        for (final ProjectCheckDefinition check : this.projectChecks) {
            final Set<DocumentType<?>> seen = new LinkedHashSet<>();
            for (final DocumentType<?> type : check.watched()) {
                if (!seen.add(type)) {
                    problems.add("A project check watches the document type " + type.id() + " more than once; name "
                            + "each type once");
                }
                if (moduleId != null && !type.module().equals(moduleId)
                        && this.dependencies.stream().noneMatch(dependency -> dependency.module()
                        .equals(type.module()))) {
                    problems.add("A project check watches the document type " + type.id() + " of module "
                            + type.module() + ", which the module does not depend on; declare the dependency with "
                            + "module.dependsOn(...)");
                }
            }
            checked.add(check.watched().isEmpty() ? new ProjectCheckDefinition(check.check(), own) : check);
        }
        return checked;
    }

    /**
     * The checked declarations of actions, checks, payload codecs, dependency reasons and API packages, handed to the
     * definition together.
     *
     * @param actions           the actions in declaration order
     * @param checks            the project checks in declaration order
     * @param payloadCodecs     the codecs of the payload types declared with one, by type
     * @param dependencyReasons what the module uses each dependency for, by dependency, for those it explained
     * @param apiPackages       the API packages the module names itself
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Rules(@NotNull List<ActionDefinition<?, ?>> actions,
                        @NotNull List<ProjectCheckDefinition> checks,
                        @NotNull Map<PayloadType, Codec<?>> payloadCodecs,
                        @NotNull Map<ModuleId, LocalizedText> dependencyReasons,
                        @NotNull List<String> apiPackages) {

        /**
         * Copies the parts.
         *
         * @throws NullPointerException if a part, an element, a key or a value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Rules {
            actions = List.copyOf(actions);
            checks = List.copyOf(checks);
            payloadCodecs = Map.copyOf(payloadCodecs);
            dependencyReasons = Map.copyOf(dependencyReasons);
            apiPackages = List.copyOf(apiPackages);
        }
    }

    /**
     * Records a payload type.
     *
     * @param type      the payload type
     * @param current   the current data version
     * @param bootstrap the bootstrap
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec payload(@NotNull final PayloadType type,
                              @NotNull final DataVersion current,
                              @NotNull final DataFixerBootstrap bootstrap) {
        this.ensureOpen();
        this.payloads.add(new DeclaredPayload(Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(current, "current"), Objects.requireNonNull(bootstrap, "bootstrap")));
        return this;
    }

    /**
     * Records a payload type with the codec of its current version.
     *
     * @param <P>       the Java type of a payload
     * @param type      the payload type
     * @param current   the current data version
     * @param bootstrap the bootstrap
     * @param codec     the codec
     * @return this recorder
     */
    @NotNull
    @Override
    public <P> ModuleSpec payload(@NotNull final PayloadType type,
                                  @NotNull final DataVersion current,
                                  @NotNull final DataFixerBootstrap bootstrap,
                                  @NotNull final Codec<P> codec) {
        this.ensureOpen();
        Objects.requireNonNull(codec, "codec");
        this.payload(type, current, bootstrap);
        this.payloadCodecs.put(type, codec);
        return this;
    }

    /**
     * Records a project check.
     *
     * @param check   the check
     * @param watched the watched document types
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec check(@NotNull final ProjectCheck check, @NotNull final DocumentType<?>... watched) {
        this.ensureOpen();
        this.projectChecks.add(new ProjectCheckDefinition(Objects.requireNonNull(check, "check"),
                List.of(Objects.requireNonNull(watched, "watched"))));
        return this;
    }

    /**
     * Records an action and returns its recorder.
     *
     * @param <I>      the input record
     * @param <O>      the output record
     * @param ref      the action
     * @param provider the action's code
     * @return the recorder of the action
     */
    @NotNull
    @Override
    public <I extends Record, O extends Record> ActionSpec<I, O> action(@NotNull final ActionRef<I, O> ref,
                                                                        @NotNull final ActionProvider<I, O> provider) {
        this.ensureOpen();
        final DeclaredAction<I, O> action = new DeclaredAction<>(Objects.requireNonNull(ref, "ref"),
                Objects.requireNonNull(provider, "provider"));
        this.actions.add(action);
        return action;
    }

    /**
     * Records a document type and returns its recorder.
     *
     * @param <T>  the Java type of the document content
     * @param type the document type
     * @return the recorder of the document type
     */
    @NotNull
    @Override
    public <T> DocumentSpec<T> document(@NotNull final DocumentType<T> type) {
        this.ensureOpen();
        final DocumentRecorder<T> recorder = new DocumentRecorder<>(Objects.requireNonNull(type, "type"), this);
        this.documents.add(recorder);
        return recorder;
    }

    /**
     * Records an activity and returns its recorder.
     *
     * @param id the activity id
     * @return the recorder of the activity
     */
    @NotNull
    @Override
    public ActivitySpec activity(@NotNull final String id) {
        this.ensureOpen();
        final ActivityRecorder recorder = new ActivityRecorder(Objects.requireNonNull(id, "id"), this);
        this.activities.add(recorder);
        return recorder;
    }

    /**
     * Records an illustration and returns its recorder.
     *
     * @param name the illustration name
     * @return the recorder of the illustration
     */
    @NotNull
    @Override
    public IllustrationSpec illustration(@NotNull final String name) {
        this.ensureOpen();
        final IllustrationRecorder recorder = new IllustrationRecorder(Objects.requireNonNull(name, "name"),
                this);
        this.illustrations.add(recorder);
        return recorder;
    }

    /**
     * Records a release and returns its recorder.
     *
     * @param version the version text
     * @return the recorder of the release
     */
    @NotNull
    @Override
    public ReleaseSpec release(@NotNull final String version) {
        return this.notes.release(version);
    }

    /**
     * Records a screenshot and returns its recorder.
     *
     * @param name the screenshot name
     * @return the recorder of the screenshot
     */
    @NotNull
    @Override
    public ScreenshotSpec screenshot(@NotNull final String name) {
        return this.notes.screenshot(name);
    }

    /**
     * Records a clip and returns its recorder.
     *
     * @param name the clip name
     * @return the recorder of the clip
     */
    @NotNull
    @Override
    public ClipSpec clip(@NotNull final String name) {
        return this.notes.clip(name);
    }

    /**
     * Records a frame sequence and returns its recorder.
     *
     * @param name the name of the frames
     * @return the recorder of the frames
     */
    @NotNull
    @Override
    public FramesSpec frames(@NotNull final String name) {
        return this.notes.frames(name);
    }

    /**
     * Records an area and returns its recorder.
     *
     * @param id the area id
     * @return the recorder of the area
     */
    @NotNull
    @Override
    public AreaSpec area(@NotNull final String id) {
        return this.notes.area(id);
    }

    /**
     * Records the cover illustration.
     *
     * @param name the illustration name
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec coverIllustration(@NotNull final String name) {
        this.ensureOpen();
        this.covers.add(Objects.requireNonNull(name, "name"));
        return this;
    }

    /**
     * Records a folder template.
     *
     * @param name the template's name
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec folderTemplate(@NotNull final String name) {
        this.ensureOpen();
        this.folderTemplates.add(Objects.requireNonNull(name, "name"));
        return this;
    }

    /**
     * Records a kind of reference.
     *
     * @param kind the kind
     * @return this recorder
     */
    @NotNull
    @Override
    public ModuleSpec referenceKind(@NotNull final ReferenceKind kind) {
        this.ensureOpen();
        this.referenceKinds.add(Objects.requireNonNull(kind, "kind"));
        return this;
    }

    /**
     * Rejects calls after {@code define} has returned.
     *
     * @throws IllegalStateException if the declaration is already closed
     */
    void ensureOpen() {
        if (this.closed) {
            throw new IllegalStateException("The module specification is only valid during define(ModuleSpec); "
                    + "do not keep it");
        }
    }

    /**
     * Checks the recorded declaration and builds the definition.
     *
     * @param moduleClass the module class, for the exception
     * @param factory     builds the definition from the checked parts
     * @return the definition
     * @throws ModuleDefinitionException if the declaration has problems
     */
    @NotNull
    ModuleDefinition check(@NotNull final Class<?> moduleClass, @NotNull final Factory factory) {
        final List<String> problems = new ArrayList<>();
        final ModuleId moduleId = single(this.ids, "the module id", "module.id(ModuleId.of(\"acme.example\"))",
                problems);
        final String versionText = single(this.versions, "the module version", "module.version(\"1.0.0\")",
                problems);
        final SemanticVersion moduleVersion = versionText != null
                && versionText.length() > ModuleDefinition.MAX_VERSION_LENGTH
                ? tooLong(versionText, problems) : parsed(versionText, SemanticVersion::parse, problems);
        final VersionRange hostRange = parsed(single(this.hostRanges, "the host API range",
                "module.requiresHost(\"^0.1\")", problems), VersionRange::parse, problems);
        final LocalizedText name = checkedText(this.displayNames, "the display name",
                ModuleDefinition.MAX_DISPLAY_NAME_LENGTH, "module.displayName(\"Example\")", true, problems);
        final LocalizedText description = this.descriptions.defaults.isEmpty()
                && this.descriptions.translations.isEmpty() ? null
                : checkedText(this.descriptions, "the description", LocalizedText.MAX_LENGTH,
                        "module.description(\"What the module is for\")", false, problems);
        final String icon = this.checkIcon(problems);
        final List<ModuleDependency> checkedDependencies = this.checkDependencies(moduleId, problems);
        final Map<ModuleId, LocalizedText> checkedReasons = this.checkDependencyReasons(problems);
        final List<ExtensionPoint<?>> checkedPoints = this.checkExtensionPoints(moduleId, moduleClass, problems);
        final List<IntegrationDefinition> checkedIntegrations = this.checkIntegrations(moduleId, problems);
        final List<String> checkedTemplates = this.checkFolderTemplates(problems);
        final List<ServiceDefinition<?>> checkedServices = this.checkServices(moduleId, moduleClass, problems);
        for (final String apiPackage : this.apiPackages) {
            if (!IdSyntax.isBinaryName(apiPackage)) {
                problems.add("\"" + apiPackage + "\" is no name of an API package; give the name of a package, such as "
                        + "com.example.maps.api");
            }
        }
        final List<PayloadDefinition> checkedPayloads = this.checkPayloads(moduleId, problems);
        final List<ReferenceKind> checkedKinds = this.checkReferenceKinds(moduleId, problems);
        final AgentParts agentParts = this.checkAgentParts(moduleId, problems);
        final List<ProjectCheckDefinition> checkedChecks = this.checkProjectChecks(moduleId, problems);
        final List<DocumentDefinition<?>> checkedDocuments = new ArrayList<>();
        final Map<String, DocumentType<?>> names = new LinkedHashMap<>();
        for (final DocumentRecorder<?> document : this.documents) {
            names.putIfAbsent(document.type.name(), document.type);
        }
        final List<IllustrationDefinition> checkedIllustrations = this.checkIllustrations(problems);
        final Set<String> illustrationNames = new LinkedHashSet<>();
        this.illustrations.forEach(illustration -> illustrationNames.add(illustration.name));
        final String cover = this.checkCover(illustrationNames, problems);
        final List<ActivityDefinition> checkedActivities = this.checkActivities(moduleId, names,
                illustrationNames, problems);
        final Set<String> activityIds = new LinkedHashSet<>();
        this.activities.forEach(activity -> activityIds.add(activity.id));
        final Set<String> payloadIds = new LinkedHashSet<>();
        this.payloads.forEach(payload -> payloadIds.add(payload.type().id()));
        final Set<String> seenTypes = new LinkedHashSet<>();
        final Map<String, String> documentIcons = new LinkedHashMap<>();
        for (final DocumentRecorder<?> document : this.documents) {
            final DocumentType<?> type = document.type;
            if (moduleId != null && !type.module().equals(moduleId)) {
                problems.add("Document type " + type.id() + " belongs to module " + type.module()
                        + ", not to " + moduleId + "; create it with DocumentType.of(" + moduleId + ", ...)");
            }
            if (!seenTypes.add(type.name())) {
                problems.add("Document type " + type.id() + " is declared more than once");
                continue;
            }
            final DocumentDefinition<?> definition = document.check(activityIds, payloadIds, problems);
            if (definition != null) {
                checkedDocuments.add(definition);
            }
            final String documentIcon = document.checkIcon(problems);
            if (documentIcon != null) {
                documentIcons.put(type.name(), documentIcon);
            }
        }
        this.checkSharedKeys(problems);
        if (!problems.isEmpty() || moduleId == null || moduleVersion == null || hostRange == null
                || name == null) {
            throw new ModuleDefinitionException(moduleClass, problems);
        }
        final Set<String> validIllustrations = new LinkedHashSet<>();
        checkedIllustrations.forEach(illustration -> validIllustrations.add(illustration.name()));
        final ReleaseNotes notes = this.notes.check(new ReleaseRecorder.Context(moduleVersion, moduleId,
                activityIds, names, validIllustrations, List.copyOf(name.translations().keySet())),
                checkedIllustrations);
        return factory.create(moduleId, moduleVersion, hostRange, name, description, icon,
                checkedDependencies, checkedDocuments, checkedActivities, checkedIllustrations, cover,
                checkedPoints, checkedIntegrations, notes, checkedTemplates, checkedServices, checkedPayloads,
                checkedKinds, this.describedPoints(checkedPoints), documentIcons, agentParts.tools(),
                agentParts.prompts(), agentParts.resources(), agentParts.scopes(), this.legal.result(),
                new Rules(agentParts.actions(), checkedChecks, this.payloadCodecs, checkedReasons,
                        List.copyOf(this.apiPackages)));
    }

    /**
     * Checks the unique keys shared across types: every type a key is shared with is declared in the module and
     * declares the key under the same name, shared with the same group, so the group is one namespace whichever of
     * its types writes.
     *
     * @param problems receives the problems
     */
    private void checkSharedKeys(@NotNull final List<String> problems) {
        final Map<DocumentType<?>, DocumentRecorder<?>> byType = new LinkedHashMap<>();
        this.documents.forEach(document -> byType.putIfAbsent(document.type, document));
        for (final DocumentRecorder<?> document : byType.values()) {
            for (final UniqueKey<?> key : document.recordedKeys()) {
                final Set<DocumentType<?>> group = withOwn(key.sharedWith(), document.type);
                for (final DocumentType<?> other : key.sharedWith()) {
                    if (other.equals(document.type) || !other.module().equals(document.type.module())) {
                        continue; // The type reports these itself.
                    }
                    final DocumentRecorder<?> declared = byType.get(other);
                    if (declared == null) {
                        problems.add("Document type " + document.type.id() + " shares the unique key " + key.name()
                                + " with " + other.id() + ", which the module does not declare; declare the type");
                    } else if (declared.recordedKeys().stream().noneMatch(theirs -> theirs.name().equals(key.name())
                            && group.equals(withOwn(theirs.sharedWith(), other)))) {
                        problems.add("Document type " + document.type.id() + " shares the unique key " + key.name()
                                + " with " + other.id() + ", which does not share it back with the same types; "
                                + "declare the key under the same name on every type of the group, each sharing it "
                                + "with all the others");
                    }
                }
            }
        }
    }

    /**
     * Returns a key's group seen from one of its types.
     *
     * @param sharedWith the types the key is shared with
     * @param own        the type that declares it
     * @return the types and {@code own}
     */
    @NotNull
    private static Set<DocumentType<?>> withOwn(@NotNull final Set<DocumentType<?>> sharedWith,
                                                @NotNull final DocumentType<?> own) {
        final Set<DocumentType<?>> group = new HashSet<>(sharedWith);
        group.add(own);
        return group;
    }

    /**
     * Checks the recorded kinds of reference.
     *
     * @param moduleId the module's own id, or {@code null} if it is missing
     * @param problems receives the problems
     * @return the kinds in declaration order, each once
     */
    @NotNull
    private List<ReferenceKind> checkReferenceKinds(@Nullable final ModuleId moduleId,
                                                    @NotNull final List<String> problems) {
        if (this.referenceKinds.size() > ModuleDefinition.MAX_REFERENCE_KINDS) {
            problems.add("The module declares " + this.referenceKinds.size() + " kinds of reference; the maximum "
                    + "is " + ModuleDefinition.MAX_REFERENCE_KINDS);
        }
        final Map<String, ReferenceKind> seen = new LinkedHashMap<>();
        for (final ReferenceKind kind : this.referenceKinds) {
            if (moduleId != null && !kind.owner().map(moduleId::equals).orElse(false)) {
                problems.add("The kind of reference " + kind.id() + " does not belong to " + moduleId
                        + "; create it with ReferenceKind.of(" + moduleId + ", ...)");
            } else if (seen.putIfAbsent(kind.id(), kind) != null) {
                problems.add("The kind of reference " + kind.id() + " is declared more than once");
            }
        }
        return List.copyOf(seen.values());
    }

    /**
     * Checks the recorded folder template names.
     *
     * @param problems receives the problems
     * @return the names in declaration order
     */
    @NotNull
    private List<String> checkFolderTemplates(@NotNull final List<String> problems) {
        if (this.folderTemplates.size() > ModuleDefinition.MAX_FOLDER_TEMPLATES) {
            problems.add("The module declares " + this.folderTemplates.size() + " folder templates; the maximum "
                    + "is " + ModuleDefinition.MAX_FOLDER_TEMPLATES);
        }
        final Set<String> seen = new LinkedHashSet<>();
        for (final String name : this.folderTemplates) {
            if (!isValidLocalId(name)) {
                problems.add("The folder template name \"" + name + "\" is invalid; use 1 to "
                        + DocumentType.MAX_NAME_LENGTH + " lower-case letters, digits and single inner hyphens, "
                        + "starting with a letter, for example module.folderTemplate(\"by-chapter\")");
            } else if (!seen.add(name)) {
                problems.add("The folder template " + name + " is declared more than once; declare each "
                        + "template once");
            }
        }
        return List.copyOf(seen);
    }

    /**
     * Checks the recorded activities.
     *
     * @param moduleId the module's own id, or {@code null} if it is missing
     * @param types    the declared document types by name, in declaration order, the first of each name
     * @param illustrations the names of the declared illustrations
     * @param problems receives the problems
     * @return the valid activities in declaration order
     */
    @NotNull
    private List<ActivityDefinition> checkActivities(@Nullable final ModuleId moduleId,
                                                     @NotNull final Map<String, DocumentType<?>> types,
                                                     @NotNull final Set<String> illustrations,
                                                     @NotNull final List<String> problems) {
        final List<ActivityDefinition> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        if (this.activities.size() > ModuleDefinition.MAX_ACTIVITIES) {
            problems.add("The module declares " + this.activities.size() + " activities; the maximum is "
                    + ModuleDefinition.MAX_ACTIVITIES + ", so group work that belongs together into one activity");
        }
        for (final ActivityRecorder activity : this.activities) {
            final int before = problems.size();
            final String id = activity.id;
            if (!isValidLocalId(id)) {
                problems.add("The activity id \"" + id + "\" is invalid; use 1 to " + DocumentType.MAX_NAME_LENGTH
                        + " lower-case letters a-z, digits and single inner hyphens, starting with a letter, "
                        + "for example module.activity(\"paint-maps\")");
            } else if (!seen.add(id)) {
                problems.add("The activity " + id + " is declared more than once; declare each activity once");
                continue;
            }
            final String what = "the display name of activity " + id;
            final LocalizedText activityName = checkedText(activity.names, what,
                    ModuleDefinition.MAX_DISPLAY_NAME_LENGTH,
                    "module.activity(\"" + id + "\").displayName(\"What people do\")", true, problems);
            final LocalizedText activityDescription = activity.descriptions.isEmpty() ? null
                    : checkedText(activity.descriptions, "the description of activity " + id,
                            LocalizedText.MAX_LENGTH, "module.activity(\"" + id
                                    + "\").description(\"One line in the person's words\")", false, problems);
            final List<DocumentType<?>> areas = new ArrayList<>();
            for (final DocumentType<?> area : activity.areas) {
                if (moduleId != null && !area.module().equals(moduleId)) {
                    problems.add("Activity " + id + " names the document type " + area.id() + " of module "
                            + area.module() + " as an area; name document types of " + moduleId);
                } else if (!area.equals(types.get(area.name()))) {
                    problems.add("Activity " + id + " names the document type " + area.id() + " as an area, "
                            + "which the module does not declare; declare it with module.document(...)");
                } else if (areas.contains(area)) {
                    problems.add("Activity " + id + " names the area " + area.id() + " more than once");
                } else {
                    areas.add(area);
                }
            }
            if (activity.perLanguage && activity.inSourceLanguage) {
                problems.add("Activity " + id + " is declared both perLanguage() and inSourceLanguage(); an "
                        + "activity done in the source language is done in one language already, so declare only "
                        + "inSourceLanguage()");
            }
            String illustration = null;
            if (activity.illustrations.size() > 1) {
                problems.add("Activity " + id + " declares " + activity.illustrations.size() + " illustrations; "
                        + "declare one");
            } else if (activity.illustrations.size() == 1) {
                illustration = activity.illustrations.getFirst();
                if (!illustrations.contains(illustration)) {
                    problems.add("Activity " + id + " names the illustration \"" + illustration + "\", which the "
                            + "module does not declare; declare it with module.illustration(\"" + illustration
                            + "\")");
                }
            }
            String demo = null;
            if (!activity.demos.isEmpty() && activity.illustrations.isEmpty()) {
                problems.add("Activity " + id + " names a demo but no illustration; the illustration is what "
                        + "people see where the demo cannot run, so declare one with illustration(...)");
            } else {
                demo = DemoNames.check("Activity " + id, activity.demos, problems);
            }
            if (problems.size() == before && activityName != null) {
                result.add(new ActivityDefinition(id, activityName, Optional.ofNullable(activityDescription),
                        areas.isEmpty() ? List.copyOf(types.values()) : areas, activity.perLanguage,
                        activity.inSourceLanguage, Optional.ofNullable(illustration), Optional.ofNullable(demo)));
            }
        }
        return result;
    }

    /**
     * Checks the recorded illustrations and their scenes.
     *
     * @param problems receives the problems
     * @return the valid illustrations in declaration order
     */
    @NotNull
    private List<IllustrationDefinition> checkIllustrations(@NotNull final List<String> problems) {
        final List<IllustrationDefinition> result = new ArrayList<>();
        if (this.illustrations.size() > IllustrationDefinition.MAX_ILLUSTRATIONS) {
            problems.add("The module declares " + this.illustrations.size() + " illustrations; the maximum is "
                    + IllustrationDefinition.MAX_ILLUSTRATIONS);
        }
        final Set<String> seen = new LinkedHashSet<>();
        for (final IllustrationRecorder illustration : this.illustrations) {
            final int before = problems.size();
            final String name = illustration.name;
            if (!isValidLocalId(name)) {
                problems.add("The illustration name \"" + name + "\" is invalid; use 1 to "
                        + DocumentType.MAX_NAME_LENGTH + " lower-case letters, digits and single inner hyphens, "
                        + "starting with a letter, for example module.illustration(\"paint-maps\")");
            } else if (!seen.add(name)) {
                problems.add("The illustration " + name + " is declared more than once; declare each "
                        + "illustration once");
            }
            final List<SceneStep> steps = illustration.check(problems);
            if (problems.size() == before) {
                result.add(new IllustrationDefinition(name, steps));
            }
        }
        return result;
    }

    /**
     * Checks the recorded cover illustration, which is optional.
     *
     * @param illustrations the names of the declared illustrations
     * @param problems      receives the problems
     * @return the cover's name, or {@code null} if none is declared or the declaration has a problem
     */
    @Nullable
    private String checkCover(@NotNull final Set<String> illustrations, @NotNull final List<String> problems) {
        if (this.covers.isEmpty()) {
            return null;
        }
        if (this.covers.size() > 1) {
            problems.add("The cover illustration is declared " + this.covers.size() + " times; declare it once");
            return null;
        }
        final String cover = this.covers.getFirst();
        if (!illustrations.contains(cover)) {
            problems.add("The cover illustration \"" + cover + "\" is not an illustration of the module; "
                    + "declare it with module.illustration(\"" + cover + "\")");
            return null;
        }
        return cover;
    }

    /**
     * Tells whether a text is a valid id of an activity or a work queue: the form of a document type name.
     *
     * @param id the text
     * @return {@code true} for ids such as {@code paint-maps}
     */
    static boolean isValidLocalId(@NotNull final String id) {
        return id.length() <= DocumentType.MAX_NAME_LENGTH && IdSyntax.isValidSegment(id);
    }

    /**
     * Checks the recorded reasons of dependencies: each names a declared dependency and is a valid text with valid
     * translations.
     *
     * @param problems receives the problems
     * @return the valid reasons by the other module
     */
    @NotNull
    private Map<ModuleId, LocalizedText> checkDependencyReasons(@NotNull final List<String> problems) {
        final Map<ModuleId, LocalizedText> result = new LinkedHashMap<>();
        for (final Map.Entry<ModuleId, Texts> entry : this.dependencyReasons.entrySet()) {
            final ModuleId other = entry.getKey();
            if (this.dependencies.stream().noneMatch(dependency -> dependency.module().equals(other))) {
                problems.add("A reason is declared for " + other + ", which is no dependency of the module; "
                        + "declare module.dependsOn(" + other + ", ...) or remove the reason");
                continue;
            }
            final LocalizedText reason = checkedText(entry.getValue(), "the reason for " + other,
                    LocalizedText.MAX_LENGTH, "module.dependencyReason(" + other + ", \"what the module uses it for\")",
                    true, problems);
            if (reason != null) {
                result.put(other, reason);
            }
        }
        return result;
    }

    /**
     * Checks the recorded dependencies.
     *
     * @param moduleId the module's own id, or {@code null} if it is missing
     * @param problems receives the problems
     * @return the valid dependencies in declaration order
     */
    @NotNull
    private List<ModuleDependency> checkDependencies(@Nullable final ModuleId moduleId,
                                                     @NotNull final List<String> problems) {
        final List<ModuleDependency> result = new ArrayList<>();
        final Map<ModuleId, Boolean> seen = new LinkedHashMap<>();
        for (final DeclaredDependency dependency : this.dependencies) {
            final ModuleId other = dependency.module();
            if (other.equals(moduleId)) {
                problems.add("The module depends on itself; remove " + (dependency.optional()
                        ? "optionalDependency(" : "dependsOn(") + other + ", ...)");
                continue;
            }
            if (seen.put(other, Boolean.TRUE) != null) {
                problems.add("The dependency on " + other + " is declared more than once; declare it once, "
                        + "with dependsOn if the module needs it or optionalDependency if it can do without");
                continue;
            }
            final VersionRange range = parsed(dependency.range(), VersionRange::parse, problems);
            if (range != null) {
                result.add(new ModuleDependency(other, range, dependency.optional()));
            }
        }
        return result;
    }

    /**
     * Returns the describers of the valid points declared as described.
     *
     * @param valid the valid points
     * @return the describers by point id
     */
    @NotNull
    private Map<String, Function<Object, ? extends JsonNode>> describedPoints(
            @NotNull final List<ExtensionPoint<?>> valid) {
        final Map<String, Function<Object, ? extends JsonNode>> result = new LinkedHashMap<>();
        for (final ExtensionPoint<?> point : valid) {
            final Function<Object, ? extends JsonNode> describer = this.describers.get(point.id());
            if (describer != null) {
                result.put(point.id(), describer);
            }
        }
        return result;
    }

    /**
     * Checks the recorded extension points.
     *
     * @param moduleId    the module's own id, or {@code null} if it is missing
     * @param moduleClass the module class, whose class loader the point types must share
     * @param problems    receives the problems
     * @return the valid points in declaration order
     */
    @NotNull
    private List<ExtensionPoint<?>> checkExtensionPoints(@Nullable final ModuleId moduleId,
                                                         @NotNull final Class<?> moduleClass,
                                                         @NotNull final List<String> problems) {
        final List<ExtensionPoint<?>> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (final ExtensionPoint<?> point : this.extensionPoints) {
            final int before = problems.size();
            if (moduleId != null && !point.owner().equals(moduleId)) {
                problems.add("The extension point " + point.id() + " belongs to module " + point.owner()
                        + ", not to " + moduleId + "; a module declares only its own points, created with "
                        + "ExtensionPoint.of(" + moduleId + ", ...)");
            }
            if (!seen.add(point.id())) {
                problems.add("The extension point " + point.id() + " is declared more than once; declare each "
                        + "point once");
                continue;
            }
            final ClassLoader loader = point.type().getClassLoader();
            if (loader == null || !loader.equals(moduleClass.getClassLoader())) {
                problems.add("The type " + point.type().getName() + " of extension point " + point.id()
                        + " is not a class of the module; declare the type in the module's API package");
            }
            if (problems.size() == before) {
                result.add(point);
            }
        }
        return result;
    }

    /**
     * Checks the published services.
     *
     * @param moduleId    the module's own id, or {@code null} if it is missing
     * @param moduleClass the module class, whose class loader the interfaces must share
     * @param problems    receives the problems
     * @return the valid services in declaration order
     */
    @NotNull
    private List<ServiceDefinition<?>> checkServices(@Nullable final ModuleId moduleId,
                                                     @NotNull final Class<?> moduleClass,
                                                     @NotNull final List<String> problems) {
        final List<ServiceDefinition<?>> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (final DeclaredService<?> service : this.services) {
            final ServiceRef<?> ref = service.ref();
            final int before = problems.size();
            if (moduleId != null && !ref.owner().equals(moduleId)) {
                problems.add("The service " + ref.id() + " belongs to module " + ref.owner() + ", not to "
                        + moduleId + "; a module publishes only its own services, created with ServiceRef.of("
                        + moduleId + ", ...)");
            }
            if (!seen.add(ref.id())) {
                problems.add("The service " + ref.id() + " is published more than once; publish each service "
                        + "once");
                continue;
            }
            final ClassLoader loader = ref.type().getClassLoader();
            if (loader == null || !loader.equals(moduleClass.getClassLoader())
                    || !Modifier.isPublic(ref.type().getModifiers())) {
                problems.add("The interface " + ref.type().getName() + " of service " + ref.id() + " is not a "
                        + "public class of the module; declare it in the module's API package");
            }
            final ServiceDefinition<?> definition = service.check(problems);
            if (definition != null && problems.size() == before) {
                result.add(definition);
            }
        }
        return result;
    }

    /**
     * Checks the declared payload types.
     *
     * @param moduleId the module's own id, or {@code null} if it is missing
     * @param problems receives the problems
     * @return the valid payload types in declaration order
     */
    @NotNull
    private List<PayloadDefinition> checkPayloads(@Nullable final ModuleId moduleId,
                                                  @NotNull final List<String> problems) {
        final List<PayloadDefinition> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (final DeclaredPayload payload : this.payloads) {
            final PayloadType type = payload.type();
            final int before = problems.size();
            if (moduleId != null && !type.module().equals(moduleId)) {
                problems.add("The payload type " + type.id() + " belongs to module " + type.module() + ", not to "
                        + moduleId + "; create it with PayloadType.of(" + moduleId + ", ...)");
            }
            if (!seen.add(type.id())) {
                problems.add("The payload type " + type.id() + " is declared more than once");
                continue;
            }
            DocumentRecorder.checkData("payload type", List.of(type.typeReference()), payload.current(),
                    payload.bootstrap(), problems);
            if (problems.size() == before) {
                final Codec<?> codec = this.payloadCodecs.get(type);
                result.add(codec == null ? PayloadDefinition.of(type, payload.current(), payload.bootstrap())
                        : PayloadDefinition.of(type, payload.current(), payload.bootstrap(), codec));
            }
        }
        return result;
    }

    /**
     * Checks the recorded integrations against the recorded dependencies.
     *
     * @param moduleId the module's own id, or {@code null} if it is missing
     * @param problems receives the problems
     * @return the valid integrations in declaration order
     */
    @NotNull
    private List<IntegrationDefinition> checkIntegrations(@Nullable final ModuleId moduleId,
                                                         @NotNull final List<String> problems) {
        final List<IntegrationDefinition> result = new ArrayList<>();
        final Set<ModuleId> seen = new LinkedHashSet<>();
        for (final Map.Entry<ModuleId, Supplier<? extends ModuleIntegration>> integration : this.integrations) {
            final ModuleId target = integration.getKey();
            if (target.equals(moduleId)) {
                problems.add("The module declares an integration with itself; an integration contributes to "
                        + "another module's extension points");
            } else if (!seen.add(target)) {
                problems.add("The integration with " + target + " is declared more than once; declare one "
                        + "integration per module and contribute everything in it");
            } else if (this.dependencies.stream().noneMatch(dependency -> dependency.module().equals(target))) {
                problems.add("The integration with " + target + " needs a dependency on it; declare "
                        + "module.optionalDependency(ModuleId.of(\"" + target + "\"), \"^1.0\")");
            } else {
                result.add(IntegrationDefinition.of(target, integration.getValue()));
            }
        }
        return result;
    }

    /**
     * Checks a declared text with its translations and builds it.
     *
     * <p>The default text is required for a name and optional for everything else; the caller does not call this
     * method for an optional text nobody declared. A translation needs a default text.
     *
     * @param texts     the recorded default and translations
     * @param what      what the text is, with its article, for example {@code the display name}
     * @param maxLength the maximum number of characters of the text and each translation
     * @param example   how to declare the default text, for the message about a missing one
     * @param required  whether a missing default text is a problem of its own
     * @param problems  receives the problems
     * @return the text, or {@code null} if it is missing or has a problem
     */
    @Nullable
    static LocalizedText checkedText(@NotNull final Texts texts,
                                             @NotNull final String what,
                                             final int maxLength,
                                             @NotNull final String example,
                                             final boolean required,
                                             @NotNull final List<String> problems) {
        final int before = problems.size();
        final String text = texts.defaults.isEmpty() && !required ? null
                : single(texts.defaults, what, example, problems);
        if (text != null) {
            checkText(what, text, maxLength, problems);
        }
        final Map<String, String> translations = checkTranslations(texts, what, maxLength, problems);
        if (problems.size() > before || text == null) {
            return null;
        }
        return new LocalizedText(text, translations);
    }

    /**
     * Checks the translations of a text.
     *
     * @param texts     the recorded default and translations
     * @param what      what the text is, with its article
     * @param maxLength the maximum number of characters of each translation
     * @param problems  receives the problems
     * @return the valid translations by tag
     */
    @NotNull
    static Map<String, String> checkTranslations(@NotNull final Texts texts,
                                                         @NotNull final String what,
                                                         final int maxLength,
                                                         @NotNull final List<String> problems) {
        final Map<String, String> valid = new TreeMap<>();
        final Map<String, String> seen = new TreeMap<>();
        for (final Map.Entry<String, String> entry : texts.translations) {
            final String tag = entry.getKey();
            final String where = what + " for \"" + tag + "\"";
            if (!ProgressFacet.isLanguageTag(tag)) {
                problems.add("The tag \"" + tag + "\" of " + what + " is not a well-formed BCP 47 language tag; "
                        + "use a tag such as de, ja or pt-BR");
                continue;
            }
            if (seen.put(tag.toLowerCase(Locale.ROOT), tag) != null) {
                problems.add(capitalized(what) + " is translated more than once for the language " + tag
                        + "; declare each language once");
                continue;
            }
            if (checkText(where, entry.getValue(), maxLength, problems)) {
                valid.put(tag, entry.getValue());
            }
        }
        if (!texts.translations.isEmpty() && texts.defaults.isEmpty()) {
            problems.add("There are translations of " + what + " but no default text to translate; declare the "
                    + "text without a language tag as well");
        }
        return valid;
    }

    /**
     * Checks one declared text.
     *
     * @param what      what the text is, with its article, for example {@code the display name}
     * @param text      the text
     * @param maxLength the maximum number of characters
     * @param problems  receives the problem
     * @return {@code true} if the text is valid
     */
    static boolean checkText(@NotNull final String what,
                                     @NotNull final String text,
                                     final int maxLength,
                                     @NotNull final List<String> problems) {
        if (text.isBlank()) {
            problems.add(capitalized(what) + " is blank");
        } else if (text.length() > maxLength) {
            problems.add(capitalized(what) + " is " + text.length() + " characters long, the maximum is "
                    + maxLength);
        } else if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            problems.add(capitalized(what) + " contains a line break");
        } else if (text.chars().anyMatch(Character::isISOControl)) {
            problems.add(capitalized(what) + " contains a control character");
        } else {
            return true;
        }
        return false;
    }

    /**
     * Checks the recorded icon, which is optional.
     *
     * @param problems receives the problems
     * @return the icon name, or {@code null} if none is declared or the declaration has a problem
     */
    @Nullable
    private String checkIcon(@NotNull final List<String> problems) {
        if (this.icons.isEmpty()) {
            return null;
        }
        if (this.icons.size() > 1) {
            problems.add("The icon is declared " + this.icons.size() + " times; declare it once");
            return null;
        }
        final String icon = this.icons.getFirst();
        if (icon.length() > ModuleDefinition.MAX_ICON_LENGTH) {
            problems.add("The icon name is " + icon.length() + " characters long, the maximum is "
                    + ModuleDefinition.MAX_ICON_LENGTH);
            return null;
        }
        if (!ModuleDefinition.isValidIcon(icon)) {
            problems.add("The icon \"" + icon + "\" is not an icon name; use the name of a Lucide icon in "
                    + "lower-case letters and digits with single hyphens between words, for example "
                    + "module.icon(\"message-square\")");
            return null;
        }
        return icon;
    }

    /**
     * Returns the one value of a declaration that must be made exactly once.
     *
     * @param <V>      the value type
     * @param values   the recorded values
     * @param what     what the declaration is, for the message
     * @param example  how to declare it, for the message
     * @param problems receives the problem if there is not exactly one value
     * @return the value, or {@code null} if there is none or more than one
     */
    @Nullable
    private static <V> V single(@NotNull final List<V> values,
                                @NotNull final String what,
                                @NotNull final String example,
                                @NotNull final List<String> problems) {
        if (values.isEmpty()) {
            problems.add("Missing " + what + "; declare it with " + example);
            return null;
        }
        if (values.size() > 1) {
            problems.add(capitalized(what) + " is declared " + values.size() + " times; declare it once");
            return null;
        }
        return values.getFirst();
    }

    /**
     * Parses a declared text and records a parse failure as a problem.
     *
     * @param <V>      the parsed type
     * @param text     the text, or {@code null} if it is missing
     * @param parser   the parser, throwing {@link IllegalArgumentException} for malformed text
     * @param problems receives the parse failure
     * @return the parsed value, or {@code null} if the text is missing or malformed
     */
    @Nullable
    private static <V> V parsed(@Nullable final String text,
                                @NotNull final Function<String, V> parser,
                                @NotNull final List<String> problems) {
        if (text == null) {
            return null;
        }
        try {
            return parser.apply(text);
        } catch (final IllegalArgumentException exception) {
            problems.add(Objects.requireNonNull(exception.getMessage()));
            return null;
        }
    }

    /**
     * Records that a version is too long to keep.
     *
     * @param version  the version as declared
     * @param problems receives the problem
     * @return {@code null}, as for a version that cannot be parsed
     */
    @Nullable
    private static SemanticVersion tooLong(@NotNull final String version, @NotNull final List<String> problems) {
        problems.add("The module version has " + version.length() + " characters; a version has at most "
                + ModuleDefinition.MAX_VERSION_LENGTH);
        return null;
    }

    /**
     * Returns a text with its first letter in upper case.
     *
     * @param text the text
     * @return the capitalized text
     */
    @NotNull
    private static String capitalized(@NotNull final String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    /**
     * Builds a module definition from its checked parts; {@link ModuleDefinition} passes its constructor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Factory {

        /**
         * Builds the definition.
         *
         * @param id           the module id
         * @param version      the module version
         * @param requiresHost the range of host API versions the module runs on
         * @param displayName  the display name with its translations
         * @param description  the description with its translations, or {@code null} if the module declares none
         * @param icon         the icon name, or {@code null} if the module declares none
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
         * @return the definition
         */
        @NotNull
        ModuleDefinition create(@NotNull final ModuleId id,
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
                                @NotNull final Rules rules);
    }
}
