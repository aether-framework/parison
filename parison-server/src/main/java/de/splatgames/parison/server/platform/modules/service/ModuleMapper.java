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

package de.splatgames.parison.server.platform.modules.service;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.IntegrationDefinition;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.view.ContributedViewFormat;
import de.splatgames.parison.module.api.format.view.ViewFormat;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.server.platform.modules.dto.IllustrationView;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleIcon;
import de.splatgames.parison.server.platform.modules.ui.UiBundle;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Turns an installed module and the UI the server serves for it into the record the module list returns.
 *
 * <p>The mapping lives outside the response records so that they depend on neither module loading nor the UI
 * bundles, which in turn describe themselves with {@link ModuleInfo.Ui}.
 *
 * <p>Activities and declared work queues come from the manifest. The queues of a document type are those of the
 * module's checked definition when the module is active, because a type that reports progress but declares no queue
 * gets the default queues, which the manifest does not list.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleInfo
 */
public final class ModuleMapper {

    /**
     * Prevents instantiation; the class only offers static mappings.
     */
    private ModuleMapper() {
    }

    /**
     * Describes an installed module with the UI the server serves for it.
     *
     * @param module       the module
     * @param ui           the UI served for the module: its jar's, or the one of a development folder; {@code null}
     *                     if none is served
     * @param moreWarnings warnings beyond the module's own, such as a failed rebuild of a development folder
     * @param contributions the accepted contributions of every active module's integrations, from which the
     *                     module's own are picked
     * @param loaded       tells whether a module of the given id is installed and loaded
     * @param formats      the accepted formats of every active module's integrations, from which those contributed
     *                     to the module's document types are picked
     * @param viewFormats  the accepted formats of every active module's integrations for export views, from which
     *                     those for the views of the module's document types are picked; they are offered with the
     *                     type's contributed formats, since a person chooses them in the same place
     * @return its description
     */
    @NotNull
    public static ModuleInfo info(@NotNull final InstalledModule module,
                                  @Nullable final UiBundle ui,
                                  @NotNull final List<String> moreWarnings,
                                  @NotNull final List<Contributed<?>> contributions,
                                  @NotNull final Predicate<ModuleId> loaded,
                                  @NotNull final List<ContributedFormat<?>> formats,
                                  @NotNull final List<ContributedViewFormat<?>> viewFormats) {
        final InstalledModule.Provenance provenance = module.provenance();
        final String sha256 = provenance == null ? null : provenance.sha256();
        final Instant installedAt = provenance == null ? null : provenance.installedAt();
        final List<String> warnings = new ArrayList<>(module.warnings());
        warnings.addAll(moreWarnings);
        final ModuleManifest manifest = module.manifest();
        if (manifest == null) {
            return new ModuleInfo(module.file(), module.state().name(), null, null, null, Map.of(), null, null,
                    module.problems(), List.of(), warnings, null, sha256, installedAt);
        }
        final ModuleDefinition definition = module.definition();
        final List<String> points = definition == null ? List.of()
                : definition.extensionPoints().stream().map(ExtensionPoint::id).toList();
        final List<ModuleInfo.IntegrationInfo> integrations = definition == null ? List.of()
                : definition.integrations().stream().map(integration -> integration(manifest.id(), integration,
                        contributions, loaded)).toList();
        return new ModuleInfo(module.file(), module.state().name(), manifest.id().value(),
                manifest.version().toString(), manifest.displayName(),
                manifest.displayNameTranslations().orElse(Map.of()),
                manifest.icon().orElse(null), manifest.description().map(ModuleMapper::localized).orElse(null),
                module.problems(), manifest.documents().stream()
                        .map(document -> document(document, definition, formats, viewFormats)).toList(), warnings,
                ui == null ? null : ui.info(), sha256, installedAt, manifest.activities().orElse(List.of()).stream()
                        .map(activity -> activity(activity, definition)).toList(), iconUrl(module), points,
                integrations, illustrations(module), definition == null ? null
                        : definition.coverIllustration().orElse(null), manifest.dependencies().stream()
                        .filter(dependency -> !dependency.optional())
                        .map(dependency -> dependency.module().value()).toList());
    }

    /**
     * Describes one integration of a module: the module it adds to and the extension points it contributes to there.
     *
     * @param contributor   the id of the module with the integration
     * @param integration   the integration
     * @param contributions the accepted contributions of every active module's integrations
     * @param loaded        tells whether a module of the given id is installed and loaded
     * @return its description
     */
    @NotNull
    private static ModuleInfo.IntegrationInfo integration(@NotNull final ModuleId contributor,
                                                          @NotNull final IntegrationDefinition integration,
                                                          @NotNull final List<Contributed<?>> contributions,
                                                          @NotNull final Predicate<ModuleId> loaded) {
        final ModuleId target = integration.target();
        final List<String> points = contributions.stream()
                .filter(contribution -> contribution.contributor().equals(contributor)
                        && contribution.point().owner().equals(target))
                .map(contribution -> contribution.point().id()).distinct().toList();
        return new ModuleInfo.IntegrationInfo(target.value(), loaded.test(target), points);
    }

    /**
     * Returns the path under which the module's own icon is served.
     *
     * @param module the module
     * @return {@code /modules/<id>/icon/<stamp>.svg}, or {@code null} if the module has no icon of its own or is
     *         not active
     */
    @Nullable
    public static String iconUrl(@NotNull final InstalledModule module) {
        final ModuleIcon icon = module.icon();
        final ModuleManifest manifest = module.manifest();
        if (icon == null || manifest == null || module.state() != InstalledModule.State.ACTIVE) {
            return null;
        }
        return "/modules/" + manifest.id().value() + "/icon/" + icon.stamp() + ".svg";
    }

    /**
     * Returns the path under which one of a module's illustrations is served.
     *
     * @param module the module id
     * @param name   the illustration name
     * @return {@code /api/v1/modules/<id>/illustrations/<name>}
     */
    @NotNull
    public static String illustrationUrl(@NotNull final String module, @NotNull final String name) {
        return "/api/v1/modules/" + module + "/illustrations/" + name;
    }

    /**
     * Describes one checked illustration for the browser.
     *
     * @param module       the module id
     * @param illustration the checked illustration
     * @return the picture as a tree and its scene
     */
    @NotNull
    public static IllustrationView illustration(@NotNull final String module,
                                                @NotNull final Illustration illustration) {
        final IllustrationDefinition definition = illustration.definition();
        final IllustrationView.Scene scene = !definition.scene() ? null : new IllustrationView.Scene(
                definition.steps().stream().map(step -> new IllustrationView.Step(step.kind().wireName(),
                        step.layer(), step.to(), step.millis())).toList(), definition.millis(),
                definition.stillAfter(), List.copyOf(definition.hiddenAtStart()));
        return new IllustrationView(module, definition.name(), node(illustration.root()), scene);
    }

    /**
     * Describes one element of a checked picture with its children.
     *
     * @param element the element
     * @return the node
     */
    @NotNull
    private static IllustrationView.Node node(@NotNull final Illustration.Element element) {
        return new IllustrationView.Node(element.name(), element.attributes(),
                element.children().stream().map(ModuleMapper::node).toList());
    }

    /**
     * Describes the checked illustrations of an active module.
     *
     * @param module the module
     * @return the illustrations in declaration order; empty for a failed module
     */
    @NotNull
    private static List<ModuleInfo.IllustrationInfo> illustrations(@NotNull final InstalledModule module) {
        final ModuleManifest manifest = module.manifest();
        if (manifest == null || module.state() != InstalledModule.State.ACTIVE) {
            return List.of();
        }
        return module.illustrations().values().stream().map(illustration -> new ModuleInfo.IllustrationInfo(
                illustration.definition().name(), illustrationUrl(manifest.id().value(),
                        illustration.definition().name()), illustration.definition().scene())).toList();
    }

    /**
     * Describes an activity of a manifest, with what only the checked declaration knows.
     *
     * @param activity   the activity
     * @param definition the module's checked definition, or {@code null} for a module that failed to load
     * @return its description
     */
    @NotNull
    private static ModuleInfo.ActivityInfo activity(@NotNull final ModuleManifest.Activity activity,
                                                    @Nullable final ModuleDefinition definition) {
        final Optional<ActivityDefinition> declared = definition == null ? Optional.empty()
                : definition.activity(activity.id());
        return new ModuleInfo.ActivityInfo(activity.id(), localized(activity.displayName()),
                activity.description().map(ModuleMapper::localized).orElse(null), activity.areas(),
                activity.perLanguage(), declared.map(ActivityDefinition::inSourceLanguage).orElse(false),
                declared.flatMap(ActivityDefinition::illustration).orElse(null),
                declared.flatMap(ActivityDefinition::demo).orElse(null));
    }

    /**
     * Returns the work queues people see for a document type.
     *
     * @param document   the document type of the manifest
     * @param definition the module's checked definition, or {@code null} for a module that failed to load
     * @return the queues of the definition's document type, defaults included; the manifest's declared queues
     *         without a definition, which every person sees, since a manifest does not say who a queue is for
     */
    @NotNull
    private static List<ModuleInfo.QueueInfo> queues(@NotNull final ModuleManifest.Document document,
                                                     @Nullable final ModuleDefinition definition) {
        final Optional<DocumentDefinition<?>> declared = definition == null ? Optional.empty()
                : definition.documents().stream().filter(type -> type.type().name().equals(document.name()))
                        .findFirst();
        if (declared.isPresent()) {
            return declared.get().workQueues().stream().map(queue -> new ModuleInfo.QueueInfo(queue.id(),
                    localized(queue.name()), queue.state(), List.copyOf(queue.activities()), queue.exclusive()))
                    .toList();
        }
        return document.queues().orElse(List.of()).stream().map(queue -> new ModuleInfo.QueueInfo(queue.id(),
                localized(queue.name()), queue.state(), queue.activities(), false)).toList();
    }

    /**
     * Describes a document type of a manifest.
     *
     * @param document   the document type
     * @param definition the module's checked definition, or {@code null} for a module that failed to load
     * @param formats    the accepted formats of every active module's integrations
     * @param viewFormats the accepted formats of every active module's integrations for export views
     * @return its description; the formats for the type's export views follow the formats contributed to the type,
     *         each name once, as the export offers them
     */
    @NotNull
    private static ModuleInfo.DocumentInfo document(@NotNull final ModuleManifest.Document document,
                                                    @Nullable final ModuleDefinition definition,
                                                    @NotNull final List<ContributedFormat<?>> formats,
                                                    @NotNull final List<ContributedViewFormat<?>> viewFormats) {
        final List<ModuleInfo.ContributedFormatInfo> contributed = new ArrayList<>();
        if (definition != null) {
            final Set<String> names = new HashSet<>(document.formats());
            formats.stream()
                    .filter(format -> format.type().module().equals(definition.id())
                            && format.type().name().equals(document.name()))
                    .filter(format -> names.add(format.name()))
                    .map(format -> new ModuleInfo.ContributedFormatInfo(format.name(), format.contributor().value(),
                            localized(format.displayName()), format.description().map(ModuleMapper::localized)
                            .orElse(null), extensionOf(format.shape())))
                    .forEach(contributed::add);
            viewFormats.stream()
                    .filter(format -> format.view().type().module().equals(definition.id())
                            && format.view().type().name().equals(document.name()))
                    .filter(format -> names.add(format.format().name()))
                    .map(format -> new ModuleInfo.ContributedFormatInfo(format.format().name(),
                            format.contributor().value(), viewed(format.format()), format.format().description()
                            .map(description -> new ModuleInfo.Localized(description,
                                    format.format().descriptionTranslations())).orElse(null),
                            extensionOf(format.format().shape())))
                    .forEach(contributed::add);
        }
        return new ModuleInfo.DocumentInfo(document.name(), document.dataVersion(), document.formats(),
                document.displayName().map(ModuleMapper::localized).orElse(null),
                document.description().map(ModuleMapper::localized).orElse(null),
                document.formatDetails().orElse(List.of()).stream()
                        .map(format -> new ModuleInfo.FormatInfo(format.name(), localized(format.displayName()),
                                format.description().map(ModuleMapper::localized).orElse(null),
                                ownExtension(definition, document.name(), format.name())))
                        .toList(), queues(document, definition), contributed,
                definition == null ? null : definition.documentIcon(document.name()).orElse(null),
                definition != null && definition.documents().stream()
                        .anyMatch(type -> type.type().name().equals(document.name()) && type.onePerProject()),
                definition != null && definition.documents().stream()
                        .anyMatch(type -> type.type().name().equals(document.name()) && type.namedAfterModules()));
    }

    /**
     * Finds the extension of the one file a format of a document type writes.
     *
     * @param definition the module's checked definition, or {@code null} for a module that failed to load
     * @param document   the name of the document type
     * @param format     the name of the format
     * @return the extension with its dot, or {@code null} if the format is unknown, writes a folder or has none
     */
    @Nullable
    private static String ownExtension(@Nullable final ModuleDefinition definition, @NotNull final String document,
                                       @NotNull final String format) {
        if (definition == null) {
            return null;
        }
        return definition.documents().stream()
                .filter(type -> type.type().name().equals(document))
                .flatMap(type -> type.formats().stream())
                .filter(each -> each.name().equals(format))
                .findFirst()
                .map(each -> extensionOf(each.shape()))
                .orElse(null);
    }

    /**
     * Reads the extension off the shape of a format.
     *
     * @param shape the shape
     * @return the extension with its dot, or {@code null} for a folder or a file without one
     */
    @Nullable
    private static String extensionOf(@NotNull final ExportShape shape) {
        final String extension = shape.extension();
        return extension.isEmpty() ? null : extension;
    }

    /**
     * Describes the name of a format contributed for an export view.
     *
     * @param format the format
     * @return its display name with its translations
     */
    @NotNull
    private static ModuleInfo.Localized viewed(@NotNull final ViewFormat<?> format) {
        return new ModuleInfo.Localized(format.displayName(), format.displayNameTranslations());
    }

    /**
     * Describes a localized text.
     *
     * @param text the text with its translations
     * @return its description
     */
    @NotNull
    private static ModuleInfo.Localized localized(@NotNull final LocalizedText text) {
        return new ModuleInfo.Localized(text.text(), text.translations());
    }
}
