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
import de.splatgames.parison.module.api.action.ActionProvider;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.ActionSpec;
import de.splatgames.parison.module.api.activity.ActivitySpec;
import de.splatgames.parison.module.api.check.ProjectCheck;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.legal.LegalSpec;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.media.IllustrationSpec;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.prompt.PromptProvider;
import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.prompt.PromptSpec;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.release.ReleaseNotesSpec;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.resource.ResourceSpec;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeSpec;
import de.splatgames.parison.module.api.scope.ScopeValues;
import de.splatgames.parison.module.api.service.ServiceProvider;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.template.FolderTemplate;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolSpec;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import de.splatgames.parison.module.api.work.WorkQueue;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Receives the declaration of a module in {@link ParisonModule#define(ModuleSpec) define}.
 *
 * <p>Every method records one piece of the declaration and returns the specification, so calls can be chained. The
 * methods never throw for a wrong or missing value: they record it, and {@link ModuleDefinition#of(ParisonModule)}
 * reports every problem of the declaration together, each with what to change. Only {@code null} arguments are
 * rejected right away, because they are programming errors rather than declaration mistakes.
 *
 * <h2>Required</h2>
 * A declaration needs {@link #id(ModuleId)}, {@link #version(String)}, {@link #requiresHost(String)} and
 * {@link #displayName(String)}, each exactly once. The {@link #icon(String) icon}, the
 * {@link #description(String) description} and the translations of name and description
 * ({@link #displayName(String, String)}) are optional; the icon and the description are declared at most once, a
 * translation once per language.
 *
 * <p>Dependencies, document types and {@linkplain #activity(String) activities} are optional and may be declared any
 * number of times, each dependency, each document type and each activity once. The same holds for
 * {@linkplain #extensionPoint(ExtensionPoint) extension points}, which open the module to other modules, and for
 * {@linkplain #integration(ModuleId, Supplier) integrations}, which contribute to the extension points of another
 * module, one per target module. {@linkplain #service(ServiceRef, String, ServiceProvider) Services} let other modules
 * read the module's data, and {@linkplain #payload(PayloadType, DataVersion, DataFixerBootstrap) payload types} version
 * the data the module keeps inside other modules' documents; each is declared once.
 *
 * <p>Releases and screenshots are declared with the methods of {@link ReleaseNotesSpec}, which tells people what
 * changed in each version; a mistake in them leaves that release out instead of refusing the module.
 *
 * <p>Instances are confined to the thread that runs {@code define}; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParisonModule
 * @see DocumentSpec
 */
@ApiStatus.NonExtendable
public interface ModuleSpec extends ReleaseNotesSpec {

    /**
     * Declares the module id.
     *
     * @param id the id of the module; the module's document types must belong to it
     * @return this specification
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ModuleSpec id(@NotNull final ModuleId id);

    /**
     * Declares the module version.
     *
     * @param version the semantic version of the module, for example {@code 1.2.0}; see
     *                {@link SemanticVersion} for the syntax
     * @return this specification
     * @throws NullPointerException if {@code version} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ModuleSpec version(@NotNull final String version);

    /**
     * Declares which versions of the Parison module API the module runs on.
     *
     * @param range the accepted host API versions, for example {@code ^0.1}; see
     *              {@link VersionRange} for the syntax
     * @return this specification
     * @throws NullPointerException if {@code range} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ModuleSpec requiresHost(@NotNull final String range);

    /**
     * Declares the name users see for the module.
     *
     * @param name the display name, for example {@code Quests}; not blank, at most 64 characters, no line breaks
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ModuleSpec displayName(@NotNull final String name);

    /**
     * Declares the name users see for the module in one language.
     *
     * <p>The name of {@link #displayName(String)} is the default and is required; a translation is optional and shown
     * to users whose interface language matches the tag, see {@link LocalizedText#in(String)} for the lookup:
     * {@snippet lang=java id=declareLocalizedNames :
     * module.displayName("Dialogue")
     *         .displayName("de", "Dialoge")
     *         .displayName("ja", "会話")
     *         .description("Branching conversations for characters")
     *         .description("de", "Verzweigte Gespräche für Figuren");
     * }
     * The same rules as for the default name apply to every translation. The tag is a well-formed BCP 47 language
     * tag and is declared at most once per module; a translation without a default name is a problem of the
     * declaration.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de} or {@code pt-BR}
     * @param name        the name in that language, not blank, at most 64 characters, no line breaks
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ModuleSpec displayName(@NotNull final String languageTag, @NotNull final String name);

    /**
     * Declares a one-line description of the module, which the web interface shows below its name.
     *
     * <p>The description is optional and declared at most once. It says what the module is for in a sentence, for
     * example {@code Branching conversations for characters}; it is not blank, has at most
     * {@value LocalizedText#MAX_LENGTH} characters and no line breaks.
     *
     * @param description the description in the module's own language
     * @return this specification
     * @throws NullPointerException if {@code description} is {@code null}
     * @see #description(String, String)
     */
    @NotNull
    @Contract("_ -> this")
    ModuleSpec description(@NotNull final String description);

    /**
     * Declares the description of the module in one language.
     *
     * <p>The rules of {@link #description(String)} apply, and the default description is required when a translation
     * is declared. The tag is declared at most once.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param description the description in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ModuleSpec description(@NotNull final String languageTag, @NotNull final String description);

    /**
     * Starts the declaration of the module's license, copyright and third-party notices.
     *
     * <p>Optional: a module that declares nothing is shown as having no declared license. Calling this more than
     * once continues the same declaration.
     *
     * @return the legal declaration of this module
     * @see LegalSpec
     */
    @NotNull
    LegalSpec legal();

    /**
     * Declares the icon the web interface shows for the module, next to its display name.
     *
     * <p>The name is the name of an icon of the Lucide icon set, listed at {@code https://lucide.dev/icons}, in the
     * kebab-case form Lucide uses for its file names, for example {@code languages}, {@code map},
     * {@code message-square}, {@code package} or {@code scroll-text}:
     * {@snippet lang=java id=declareModuleIcon :
     * module.displayName("Dialogue")
     *         .icon("message-square");
     * }
     *
     * <p>Rules:
     * <ul>
     *   <li>The name has 1 to {@value ModuleDefinition#MAX_ICON_LENGTH} characters: lower-case letters {@code a-z} and
     *       digits {@code 0-9}, in words joined by single hyphens; it neither starts nor ends with a hyphen.
     *       {@link ModuleDefinition#of(ParisonModule)} reports a name of any other form, and an icon declared more
     *       than once, as problems of the declaration.</li>
     *   <li>Only the form is checked, not whether Lucide has an icon of that name, so a module can name an icon that
     *       is newer than the web interface of a server. Where the interface does not know the name, it shows a
     *       generic module icon instead; the same happens for a module that declares no icon.</li>
     *   <li>The icon is part of the module manifest and of the module list the server returns, and nothing else
     *       depends on it: changing it changes no stored data.</li>
     * </ul>
     *
     * @param name the Lucide icon name, for example {@code languages}
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     * @see ModuleDefinition#icon()
     */
    @NotNull
    @Contract("_ -> this")
    ModuleSpec icon(@NotNull final String name);

    /**
     * Declares that the module needs another module, in a range of versions.
     *
     * <p>A project can only enable the module together with a matching version of the dependency, and the module may
     * use the dependency's API and reference its documents.
     *
     * @param module the id of the other module, never the module's own id
     * @param range  the accepted versions of the other module, for example {@code ^1.0}
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ModuleSpec dependsOn(@NotNull final ModuleId module, @NotNull final String range);

    /**
     * Declares that the module can use another module when it is installed, in a range of versions, and loads
     * without it.
     *
     * <p>An optional dependency is what an {@link #integration(ModuleId, Supplier) integration} needs: the module's
     * class loader sees the other module's classes when that module loaded, and the integration runs only then. A
     * project enables the module without the other one.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The other module is never the module itself, and each module is declared once, as a required or as an
     *       optional dependency.</li>
     *   <li>When the other module is installed in a version outside the range, or fails to load, the module loads as
     *       if it were missing and the server lists a warning.</li>
     *   <li>An optional dependency still orders the loading and counts for cycles: two modules that depend on each
     *       other, optionally or not, both fail. Two modules that extend each other leave that to a bridge module that
     *       depends on both.</li>
     *   <li>A module with an optional dependency writes its manifest in format version 2, which a server that knows
     *       only version 1 refuses with a message, instead of loading the module as if the dependency were
     *       required.</li>
     *   <li>Code that always runs, {@code define} above all, must not refer to the other module's classes, or to
     *       constants of its API: it names the module by its id text, as the example of
     *       {@link #integration(ModuleId, Supplier)} does.</li>
     * </ul>
     *
     * @param module the id of the other module, never the module's own id
     * @param range  the accepted versions of the other module, for example {@code ^1.0}
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @see ModuleTester#withoutModule(ModuleId)
     */
    @NotNull
    @Contract("_, _ -> this")
    ModuleSpec optionalDependency(@NotNull final ModuleId module, @NotNull final String range);

    /**
     * Declares, in a short phrase, what the module uses another module for.
     *
     * <p>When a person turns the module on in a project, every required module that is still off is turned on with
     * it. Before that happens, the web interface names each of them and why it comes along, built from the module's
     * name and this phrase: for {@code module.dependencyReason(world, "for its calendar and clock")} on the module
     * "Characters" it reads "Characters builds on World for its calendar and clock". A dependency without a reason is
     * named all the same, only without the why, so declaring one is optional but worth the line.
     * {@snippet lang=java id=declareDependencyReason :
     * final ModuleId world = ModuleId.of("core.world");
     * module.dependsOn(world, "^0.1")
     *         .dependencyReason(world, "for its calendar and clock")
     *         .dependencyReason(world, "de", "für Kalender und Uhr")
     *         .dependencyReason(world, "ja", "暦と時計のため");
     * }
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The other module is declared as a dependency, required or optional, with {@link #dependsOn} or
     *       {@link #optionalDependency}; a reason for any other module is a declaration problem.</li>
     *   <li>The phrase completes the sentence "<i>module</i> builds on <i>other</i> ...": it starts in lower case
     *       with a word such as "for" or "to", is not blank, has at most {@value LocalizedText#MAX_LENGTH}
     *       characters and no line breaks, and is declared at most once per module.</li>
     *   <li>Translations follow {@link #dependencyReason(ModuleId, String, String)}; they need the default
     *       phrase.</li>
     *   <li>The reason is text for people only: it changes no loading, ordering or stored data.</li>
     * </ul>
     *
     * @param module the id of the other module, declared as a dependency
     * @param reason what the module uses it for, in the module's own language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @see ModuleDefinition#dependencyReason(ModuleId)
     */
    @NotNull
    @Contract("_, _ -> this")
    ModuleSpec dependencyReason(@NotNull final ModuleId module, @NotNull final String reason);

    /**
     * Declares what the module uses another module for, in one language.
     *
     * <p>The rules of {@link #dependencyReason(ModuleId, String)} apply; the tag is a well-formed BCP 47 language
     * tag, declared at most once per module.
     *
     * @param module      the id of the other module, declared as a dependency
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param reason      what the module uses it for, in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> this")
    ModuleSpec dependencyReason(@NotNull final ModuleId module,
                                @NotNull final String languageTag,
                                @NotNull final String reason);

    /**
     * Declares an extension point of the module, a typed place where other modules contribute.
     *
     * <p>The point and its type belong in the module's API package, which other modules compile against; the module
     * declares it here, with the rest of its declaration:
     * {@snippet lang=java id=openExtensionPoint :
     * module.id(MapsApi.ID)
     *         .version("1.0.0")
     *         .requiresHost("^0.1")
     *         .displayName("Maps")
     *         .extensionPoint(MapsApi.SPAWN_KINDS);
     * }
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The point belongs to the module: its owner is the module id.</li>
     *   <li>Each point id is declared once; several majors of the same name may be declared together.</li>
     *   <li>The type is a class of the module, loaded by the same class loader as the module class. Its package is one
     *       of the module's API packages: the manifest lists them, and the server refuses another module whose jar
     *       contains classes of them, because a contributor depends on the API with {@code provided} scope instead of
     *       bundling it.</li>
     * </ul>
     * The module reads the contributions with
     * {@link Extensions#of(ExtensionPoint)}.
     *
     * @param <T>   the type of the point
     * @param point the point, owned by this module
     * @return this specification
     * @throws NullPointerException if {@code point} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    <T> ModuleSpec extensionPoint(@NotNull final ExtensionPoint<T> point);

    /**
     * Declares an extension point whose contributions the browser may read, each described as JSON.
     *
     * <p>The point is declared as with {@link #extensionPoint(ExtensionPoint)}, under the same rules. The describer
     * turns one contribution into the JSON the module's own browser code reads through the SDK, such as a kind's
     * label, icon and the JSON form of its schema; the server answers
     * {@code GET /api/v1/projects/{projectId}/extensions/{owner}/{name}@{major}} with the descriptions of the
     * contributions of the modules enabled in the project:
     * {@snippet lang=java id=describedExtensionPoint :
     * module.extensionPoint(MapsApi.SPAWN_KINDS, kind -> JsonNodeFactory.instance.objectNode()
     *         .put("label", kind.label()));
     * }
     *
     * <h4>Contract</h4>
     * <ul>
     *   <li>The describer runs on the server for every read of the point, once per contribution, and must be quick
     *       and free of side effects. It sees the contribution only, never a person or a project.</li>
     *   <li>A describer that throws or returns {@code null} leaves that contribution out of the answer and is
     *       reported against the contributing module, not against this one.</li>
     *   <li>Everyone who may read the project reads every description, so a description holds nothing a viewer must
     *       not see.</li>
     *   <li>Declaring a point twice, with or without a describer, is the problem
     *       {@link #extensionPoint(ExtensionPoint)} reports; the first describer counts.</li>
     * </ul>
     *
     * @param <T>      the type of the point
     * @param point    the point, owned by this module
     * @param describe turns a contribution into its JSON description
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @see ModuleDefinition#describe(de.splatgames.parison.module.api.extension.Contributed)
     */
    @NotNull
    @Contract("_, _ -> this")
    <T> ModuleSpec extensionPoint(@NotNull final ExtensionPoint<T> point,
                                  @NotNull final Function<? super T, ? extends JsonNode> describe);

    /**
     * Declares an integration with another module: code that contributes to that module's extension points and is
     * created only when that module is loaded.
     *
     * <p>The target is a dependency of the module, usually an {@link #optionalDependency(ModuleId, String) optional}
     * one. The supplier is a lambda that creates the integration:
     * {@snippet lang=java id=declareIntegration :
     * final ModuleId maps = ModuleId.of("acme.maps");
     * module.optionalDependency(maps, "^1.0")
     *         .integration(maps, () -> new NpcMaps());
     * }
     *
     * <h4>Why a lambda</h4>
     * The integration class refers to the target's API, which is missing when the target is. A lambda keeps the
     * reference inside a method that runs only when the server calls the supplier, after the target loaded; until
     * then the JVM never loads the integration class. A constructor reference such as {@code NpcMaps::new} is linked
     * when {@code define} runs: on Java 25 that loads the integration class and verifies it, which loads the target's
     * API types the class implements or is checked against, and the module fails to load without the target. Name the
     * target by its id text rather than by a constant of its API, for the same reason.
     * {@link ModuleTester#withoutModule(ModuleId)} checks both in a test.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The target is declared as a dependency, optional or required, and is not the module itself.</li>
     *   <li>Each target has at most one integration.</li>
     *   <li>{@code define} of the module never calls the supplier; the server calls it once, in its second load
     *       phase, see {@link ModuleIntegration}.</li>
     * </ul>
     *
     * @param target      the id of the module whose extension points the integration contributes to
     * @param integration creates the integration, called only when the target loaded
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ModuleSpec integration(@NotNull final ModuleId target,
                           @NotNull final Supplier<? extends ModuleIntegration> integration);

    /**
     * Publishes a service: an interface other modules call to read the module's data, filtered to what the caller's
     * person may see.
     *
     * <p>The reference and the interface belong in the module's API package; the provider is the module's own code and
     * creates the service for each call:
     * {@snippet lang=java id=publishService :
     * module.service(MapsApi.SPAWNS, "1.0", MapSpawns::new);
     * }
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The service belongs to the module: the reference's owner is the module id.</li>
     *   <li>Each service id is published once; several majors of the same name may be published together.</li>
     *   <li>The interface is a public class of the module, loaded by the same class loader as the module class, so its
     *       package is one of the module's API packages, as for an extension point's type.</li>
     *   <li>The version is {@code MAJOR.MINOR} or {@code MAJOR.MINOR.PATCH}, and its major is the reference's major.
     *       Raise the minor with every method or behavior a caller may rely on, since callers state the range they
     *       need.</li>
     * </ul>
     *
     * <p>Parison calls the provider for every use, as {@link ServiceProvider} describes, and hands the caller a guard
     * that contains the service's failures and blames them on this module.
     *
     * @param <S>      the interface of the service
     * @param ref      the service, owned by this module
     * @param version  the version of the service, for example {@code 1.2}
     * @param provider creates the service for one call; not called by {@code define}
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> this")
    <S> ModuleSpec service(@NotNull final ServiceRef<S> ref,
                           @NotNull final String version,
                           @NotNull final ServiceProvider<? extends S> provider);

    /**
     * Names a package of the module's API that Parison cannot find out by itself.
     *
     * <p>Other modules compile against a module's API and take its classes from the module at run time. A jar that
     * brings a copy of them is refused when the server starts, because two classes of the same name are two types: a
     * value of the one is no value of the other, and the failure shows up far away from its cause. Parison knows the
     * packages of the module's extension points and services. An API often has more, for example the records of a
     * document other modules read, and those packages are named here:
     * {@snippet lang=java :
     * module.extensionPoint(MapsApi.SPAWN_KINDS)
     *         .apiPackage("com.example.maps.api");
     * }
     *
     * <p>A package covers everything below it, so the root of the API is enough. A package covered that way already,
     * or named twice, changes nothing.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The name is a package name, such as {@code com.example.maps.api}; the package without a name is none.</li>
     *   <li>The package belongs to this module alone. If two installed modules name the same package, or one lies
     *       inside the other, the server refuses the later one. Types two modules share belong to a third module that
     *       both depend on.</li>
     *   <li>The classes of the package are in the module's jar, and modules that use them depend on the module.
     *       Parison does not check that the package has classes.</li>
     * </ul>
     *
     * @param name the package name
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     * @see ModuleDefinition#apiPackages()
     */
    @NotNull
    @Contract("_ -> this")
    ModuleSpec apiPackage(@NotNull final String name);

    /**
     * Declares a payload type: data the module keeps inside other modules' documents, with its data version and the
     * fixes that migrate older payloads.
     *
     * <p>The module declares the type in its own {@code define}, independent of any host, so its payloads are
     * migrated wherever they are stored:
     * {@snippet lang=java id=declarePayload :
     * module.payload(SPOT, SpotData.CURRENT, new SpotData());
     * }
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The type belongs to the module and is declared once.</li>
     *   <li>The version and the bootstrap follow the rules of a document type's data: a positive version, a schema for
     *       it and none above it, and every fix registered under {@link PayloadType#typeReference()} and leading no
     *       higher than the version.</li>
     * </ul>
     *
     * @param type      the payload type, owned by this module
     * @param current   the current data version of the type's payloads
     * @param bootstrap the bootstrap with the schemas and fixes; run during the check
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @see ContributedPayload
     */
    @NotNull
    @Contract("_, _, _ -> this")
    ModuleSpec payload(@NotNull final PayloadType type,
                       @NotNull final DataVersion current,
                       @NotNull final DataFixerBootstrap bootstrap);

    /**
     * Declares a payload type like {@link #payload(PayloadType, DataVersion, DataFixerBootstrap)}, together with the
     * codec of its current version.
     *
     * <p>With the codec, Parison can read and write the payloads itself, for example to show them in a host
     * document's view or to export them, instead of handing the host only the JSON. The rules are those of the
     * declaration without a codec.
     *
     * @param <P>       the Java type of a payload at the current version
     * @param type      the payload type, owned by this module
     * @param current   the current data version of the type's payloads
     * @param bootstrap the bootstrap with the schemas and fixes; run during the check
     * @param codec     reads and writes a payload of the current version
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _, _ -> this")
    <P> ModuleSpec payload(@NotNull final PayloadType type,
                           @NotNull final DataVersion current,
                           @NotNull final DataFixerBootstrap bootstrap,
                           @NotNull final Codec<P> codec);

    /**
     * Declares a project check: module code that looks at the project as a whole after its data changed and reports
     * what is wrong to the project's problems list.
     *
     * <p>See {@link ProjectCheck} for the contract. A check of one document at a time is declared on the document
     * type with {@link DocumentSpec#check(de.splatgames.parison.module.api.check.DocumentCheck)} instead. A module may
     * declare several project checks.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>Every watched type belongs to the module or to a module it depends on.</li>
     *   <li>A type is watched once per check.</li>
     * </ul>
     *
     * @param check   the check; never called by {@code define}
     * @param watched the document types whose stored changes run the check; none means the module's own types
     * @return this specification
     * @throws NullPointerException if {@code check}, {@code watched} or a watched type is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _ -> this")
    ModuleSpec check(@NotNull final ProjectCheck check, @NotNull final DocumentType<?>... watched);

    /**
     * Declares a document type of the module and returns its specification.
     *
     * @param <T>  the Java type of the document content
     * @param type the document type, owned by this module
     * @return the specification of the document type, to declare its data versions and initial content
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    <T> DocumentSpec<T> document(@NotNull final DocumentType<T> type);

    /**
     * Declares an activity of the module, a thing a person does in a project with it, and returns its specification.
     *
     * <p>Activities are optional. A module that declares none works as before: Parison opens all of its document types
     * and lists all of its work for everybody. A module that declares some lets each person say what they do, and
     * Parison sets the app up for them the same way for every module; see {@link ActivitySpec} for an example and the
     * rules. Work queues name the activities they serve with {@link WorkQueue#forActivities(String...)}.
     *
     * @param id the id of the activity, for example {@code paint-maps}; lower-case letters, digits and single inner
     *           hyphens, starting with a letter, unique in the module
     * @return the specification of the activity, to declare its name, description, areas and language binding
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    ActivitySpec activity(@NotNull final String id);

    /**
     * Declares an illustration of the module and returns its specification: a small picture in the module's jar that
     * Parison shows where words alone can be read in more than one way, still or as a short scene.
     *
     * <p>The picture is the SVG file {@code META-INF/parison/illustrations/<name>.svg} in the jar, usually
     * {@code src/main/resources/META-INF/parison/illustrations/<name>.svg}. Activities name it with
     * {@link ActivitySpec#illustration(String)}, the module's card with {@link #coverIllustration(String)}, and the
     * module's browser code names it in its own declarations, such as the options of a question. A declaration without
     * steps is a still picture; steps make it a scene that Parison plays in a loop:
     * {@snippet lang=java id=declareIllustration :
     * module.illustration("place-objects")
     *         .pointTo("spawn-tile")
     *         .click()
     *         .layerIn("spawn-point")
     *         .still()
     *         .hold(1500);
     * module.illustration("letter-signs");
     * }
     *
     * <h4>The file</h4>
     * Parison checks the file when it loads the module and refuses the module, with the reason, when the file breaks a
     * rule; {@link ModuleTester#illustrations()} runs the same check in a test. {@link Illustration} lists the rules: a
     * plain SVG of shapes, at most {@value Illustration#MAX_BYTES} bytes, without text, scripts, styles or external
     * references, in which every shape belongs to a layer that names its color role ({@code data-layer="ink"},
     * {@code "accent"} or {@code "wash"}) and every layer a scene moves has a name ({@code data-scene="spawn-point"}).
     * Parison colors the roles for the light and the dark theme, so one file serves both, and one file serves every
     * language because it has no words.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The name has 1 to {@value DocumentType#MAX_NAME_LENGTH} characters: lower-case letters {@code a-z}, digits
     *       and single inner hyphens, starting with a letter. Each name is declared once.</li>
     *   <li>A module declares at most {@value IllustrationDefinition#MAX_ILLUSTRATIONS} illustrations, those its
     *       releases show included.</li>
     *   <li>The steps of a scene follow the rules of {@link IllustrationSpec}.</li>
     * </ul>
     *
     * @param name the name of the illustration, for example {@code place-objects}
     * @return the specification of the illustration, to declare the steps of its scene; a still picture ignores it
     * @throws NullPointerException if {@code name} is {@code null}
     * @see IllustrationDefinition
     */
    @NotNull
    @Override
    IllustrationSpec illustration(@NotNull final String name);

    /**
     * Declares the illustration that stands for the module as a whole, shown on the module's card where people choose
     * what a project holds, before the module is turned on in it.
     *
     * <p>The cover is optional and declared at most once; without one the card shows the module's icon.
     * {@snippet lang=java id=declareCover :
     * module.illustration("tilemap");
     * module.coverIllustration("tilemap");
     * }
     *
     * @param name the name of an illustration the module declares with {@link #illustration(String)}
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     * @see ModuleDefinition#coverIllustration()
     */
    @NotNull
    @Contract("_ -> this")
    ModuleSpec coverIllustration(@NotNull final String name);

    /**
     * Declares a folder template the module ships: a tree of folders a new project can start with, offered where a
     * person creates a project.
     *
     * <p>The template is the YAML file {@code META-INF/parison/folder-templates/<name>.yaml} in the jar, usually
     * {@code src/main/resources/META-INF/parison/folder-templates/<name>.yaml}, in the format of
     * {@link FolderTemplate}. A module that knows how its documents are usually arranged ships that arrangement, with
     * its own module named in the folders where its documents go:
     * {@snippet lang=java id=declareFolderTemplate :
     * module.folderTemplate("by-region");
     * }
     *
     * <h4>The file</h4>
     * Parison reads the file when it loads the module. A template with problems is left out and each problem is named,
     * with its line and column, among the module's warnings; the module itself loads.
     * {@link ModuleTester#folderTemplates()} runs the same check in a test and fails on any problem. A server
     * administrator can turn each shipped template off and on again.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The name has 1 to {@value DocumentType#MAX_NAME_LENGTH} characters: lower-case letters {@code a-z},
     *       digits and single inner hyphens, starting with a letter. Each name is declared once.</li>
     *   <li>A module declares at most {@value ModuleDefinition#MAX_FOLDER_TEMPLATES} templates.</li>
     * </ul>
     *
     * @param name the template's name in the jar, for example {@code by-region}; people see the name the file gives
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     * @see ModuleDefinition#folderTemplates()
     */
    @NotNull
    @Contract("_ -> this")
    ModuleSpec folderTemplate(@NotNull final String name);

    /**
     * Declares a kind of reference to things the module defines, such as locations on its maps.
     *
     * <p>Documents point at such things through a value whose codec is marked with the kind
     * ({@link ReferenceKind#codec}); the core indexes those values whenever it stores a document. Declaring the kind
     * tells the core that the module stands behind it: the index answers "where is this used" only for declared kinds
     * and the core's own {@code asset}.
     * {@snippet lang=java id=declareReferenceKind :
     * module.referenceKind(ReferenceExamples.LocationRef.LOCATION);
     * }
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The kind belongs to this module: it was made with
     *       {@link ReferenceKind#of} and this module's id.</li>
     *   <li>Each kind is declared once; a module declares at most {@value ModuleDefinition#MAX_REFERENCE_KINDS}.</li>
     * </ul>
     *
     * @param kind the kind
     * @return this specification
     * @throws NullPointerException if {@code kind} is {@code null}
     * @see ModuleDefinition#referenceKinds()
     */
    @NotNull
    @Contract("_ -> this")
    ModuleSpec referenceKind(@NotNull final ReferenceKind kind);
    /**
     * Offers a tool to agents: a typed operation an AI client calls to read or change the module's documents, and
     * returns its specification.
     *
     * <p>The reference names the tool and its input and output records; the provider is the tool's code. The tool
     * reads through its call and returns edits, which Parison applies under the person's rights, the agent's grant and
     * mode and the project's rules, or keeps as suggestions; see {@link ToolProvider} for what a tool does and
     * {@link ToolSpec} for the rest of the declaration and its rules:
     * {@snippet lang=java id=declareTool :
     * module.tool(GlossaryApi.TERMS_CHANGE, new SetTermsTool())
     *         .title("Set term translations")
     *         .description("Sets the translation of terms in one language; each change names the text it replaces.")
     *         .intent(ToolIntent.CHANGE)
     *         .documents(GlossaryModule.GLOSSARY)
     *         .scope(GlossaryApi.LANGUAGE);
     * }
     * {@link ModuleTester#tool(ToolRef)} runs the tool on fixture documents in a test.
     *
     * @param <I>      the input record
     * @param <O>      the output record
     * @param ref      the tool, owned by this module
     * @param provider the tool's code; called for every call, never by {@code define}
     * @return the specification of the tool, to declare its title, description, intent and documents
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    <I extends Record, O extends Record> ToolSpec<I, O> tool(@NotNull final ToolRef<I, O> ref,
                                                             @NotNull final ToolProvider<I, O> provider);

    /**
     * Declares an action: a typed operation on the module's documents that the module's own screens, fixes of its
     * problems and other modules run for a person, and returns its specification.
     *
     * <p>An action is what a tool is for agents: it reads through its call and adds edits, which Parison applies all or
     * none under the person's rights and the project's rules. An action can run other actions inside its call, and a
     * {@link de.splatgames.parison.module.api.check.Fix} names one, so a repair goes through the same rules as any
     * change; see {@link ActionProvider} for the contract and {@link ActionSpec} for the rest of the declaration.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The action belongs to the module and each action id is declared once.</li>
     *   <li>Its input and output are records Parison can read and write.</li>
     *   <li>Title and intent are required.</li>
     * </ul>
     *
     * @param <I>      the input record
     * @param <O>      the output record
     * @param ref      the action, owned by this module
     * @param provider the action's code; called for every run, never by {@code define}
     * @return the specification of the action, to declare its title, intent and documents
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @CheckReturnValue
    <I extends Record, O extends Record> ActionSpec<I, O> action(@NotNull final ActionRef<I, O> ref,
                                                                 @NotNull final ActionProvider<I, O> provider);

    /**
     * Offers a prompt to agents: a ready-made request a person picks in their client, and returns its specification.
     *
     * <p>See {@link PromptProvider} for an example and the contract. The prompt belongs to the module and each prompt
     * id is declared once; every component of the argument record is a {@code String} or an {@code Optional<String>}
     * and carries a {@link de.splatgames.parison.module.api.tool.ToolField} description; title and description are
     * required. {@link ModuleDefinition#of(ParisonModule)} reports every broken rule.
     *
     * @param <A>      the argument record
     * @param ref      the prompt, owned by this module
     * @param provider renders the prompt; never called by {@code define}
     * @return the specification of the prompt, to declare its title, description and completers
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    <A extends Record> PromptSpec<A> prompt(@NotNull final PromptRef<A> ref, @NotNull final PromptProvider<A> provider);

    /**
     * Offers resources to agents: documents or views of them a client attaches as context, and returns their
     * specification.
     *
     * <p>See {@link ResourceProvider} for an example and the contract. The reference belongs to the module and each id
     * is declared once; title and description are required. {@link ModuleDefinition#of(ParisonModule)} reports every
     * broken rule. Every document is also a resource as JSON without any declaration; a module declares resources for
     * other forms, such as a table as CSV.
     *
     * @param ref      the resources, owned by this module
     * @param provider lists and reads the resources; never called by {@code define}
     * @return the specification, to declare the title and description
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    ResourceSpec resource(@NotNull final ResourceRef ref, @NotNull final ResourceProvider provider);

    /**
     * Declares a scope of the module, a dimension along which a project narrows who may change what, and returns its
     * specification.
     *
     * <p>See {@link ScopeRef} for what a scope is and {@link ScopeValues} for an example. The scope belongs to the
     * module and is declared once; title and values are required. Document types report the values a change touches
     * with {@link DocumentSpec#scopes(de.splatgames.parison.module.api.scope.ScopeResolver)}.
     *
     * @param ref the scope, owned by this module
     * @return the specification of the scope, to declare its title and values
     * @throws NullPointerException if {@code ref} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    ScopeSpec scope(@NotNull final ScopeRef ref);
}
