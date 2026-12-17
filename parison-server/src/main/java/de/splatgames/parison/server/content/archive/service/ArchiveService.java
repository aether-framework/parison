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

package de.splatgames.parison.server.content.archive.service;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.dynamic.TaggedDynamic;
import de.splatgames.aether.datafixers.core.AetherDataFixer;
import de.splatgames.aether.datafixers.core.bootstrap.DataFixerRuntimeFactory;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.module.api.format.text.TreeText;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceException;
import de.splatgames.parison.module.api.service.ServiceFailure;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.names.ExportPaths;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.archive.dto.ArchiveViews;
import de.splatgames.parison.server.content.archive.service.export.DocumentViews;
import de.splatgames.parison.server.content.archive.service.export.ExportFormats;
import de.splatgames.parison.server.content.archive.service.export.ExportLog;
import de.splatgames.parison.server.content.archive.service.export.ExportPlaces;
import de.splatgames.parison.server.content.archive.service.export.ExportProfiles;
import de.splatgames.parison.server.content.archive.service.export.ViewMappingException;
import de.splatgames.parison.server.content.archive.service.export.ViewedFormat;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.asset.persistence.PendingFileStore;
import de.splatgames.parison.server.content.asset.service.AssetService;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import de.splatgames.parison.server.content.reference.service.RemapLosses;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.agent.HeldLookup;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.loading.ProjectServices;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectModuleEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Exports projects as ZIP archives and imports them as new projects.
 *
 * <h2>Export</h2>
 * Every member of a project may export it. The caller picks one format per document type, keyed
 * {@code <module>:<type>}; a type without a choice gets its first format, and {@value #NO_FORMAT} exports only
 * Parison's own data. Documents are read the normal way, so older ones are migrated first. The archive is the same for
 * the same project, byte for byte: entries have a fixed time and a fixed order, and {@code project.json} has no
 * timestamp. Every export is recorded in the {@link ExportLog} with the format used per document type.
 *
 * <p>The archive mirrors the project's folder tree as the exporting person sees it; {@link ArchiveLayout} has the
 * rule. Folders and documents hidden from the person are not in it at all, not even as a number added to a path.
 * {@code project.json} lists the folders and documents by id, and Parison's own data lies below {@code .parison/},
 * keyed by id: {@code .parison/documents/<id>.json} per document and, in an export by an owner or administrator,
 * {@code .parison/folders/<id>.json} per restricted folder. A project that keeps its limits on exported paths is
 * exported only if everything in the archive keeps them; otherwise the export is refused with the list.
 *
 * <p>Files lie at their places in the tree, so formats name them by relative paths that hold in the archive: every
 * place is laid out from the formats' shapes before any format writes ({@link ExportPlaces}), and each format's
 * {@link FormatContext#assets()} and {@link FormatContext#documents()} answer from its own place. {@code project.json}
 * lists each file with the hash of its current revision; the earlier revisions documents pin lie below
 * {@code .parison/files/}, and the places where documents wait for a file that does not exist yet are listed as
 * {@code pending}.
 *
 * <p>Each format writes with a {@link FormatContext} of the project: the contributions of the modules enabled in it,
 * read once per export, a read-only view of the documents the person sees, and the services of the modules enabled
 * in it, which answer for the exporting person and for the module whose format writes. A contribution that fails
 * while a format calls it is left out of the files and listed in {@link Export#skipped()}; the export itself goes on.
 * A service that fails is listed the same way, against the module that publishes it, and a format whose output a
 * failing service broke is left out without blaming the format's module.
 *
 * <p>A format that cannot write a document says why with a
 * {@link FormatRefusal}: the export asks
 * {@link DocumentFormat#refusal(Object)} before it writes and never writes a refused document; a format that refuses
 * while writing throws a {@link FormatRefusedException}. Either way the format's files of that document are left out,
 * the refusal is logged and listed in {@link Export#refused()} with its reason in the module's words, and the export
 * goes on. {@link #refusals(UUID, UserEntity)} asks every format the same before anyone exports.
 *
 * <h2>Import</h2>
 * An import creates a new project owned by the importer from {@code project.json} and {@code .parison/}, with the
 * name and description of the archive; format files are ignored. An archive of an older format version is first
 * brought to the current one through Aether Datafixers ({@link ArchiveManifestData}); a version 1 archive's documents
 * land in folders named after their module and, for a module with several types, their type. Every module of the
 * archive and of its documents must be installed. The modules the archive names as enabled are enabled; the documents
 * of the others arrive with their module turned off, as they were exported. The folders are recreated with their
 * names and, where the importer may set it, their access; ids are kept where that is safe ({@link ArchiveTree}).
 * Files come first, with the earlier revisions the archive brings, and an archive whose file entries do not hold the
 * bytes their hashes name is refused; each document's file references are pointed at the new files and its pins at
 * the revisions' new numbers, and the places documents wait for are reserved again.
 * Each document is migrated if it is older, checked by its module and stored in its canonical form in its folder.
 * Unless the archive's project had lifted them, the path limits apply, and an archive beyond them is refused with the
 * list. Any problem aborts the whole import, so no half-imported project remains.
 *
 * <h2>Memory</h2>
 * Neither direction holds a whole archive in memory. An export writes the archive into a {@link TemporaryFile} that
 * the caller streams out and closes; the documents' own data and format files are spilled to disk as each document is
 * written, and files are streamed from the store into the archive. An import reads the archive from a
 * temporary file and unpacks the entries it needs into temporary files of their own, removed before it returns. One
 * entry may be as large as one file may be ({@link ServerSettings#fileLimits()}).
 *
 * <p>An export runs in its own transaction. An import unpacks and checks its upload first, with no transaction and no
 * database connection held, and only then writes the project in a transaction of its own, so a large or slow upload
 * never ties up the connection pool. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ArchiveService {

    /**
     * Logs contributions that failed during an export and documents the project view cannot read.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ArchiveService.class);

    /**
     * The format choice that exports only Parison's own data.
     */
    public static final String NO_FORMAT = "none";

    /**
     * The largest archive an import accepts, in bytes: 1 GiB.
     */
    public static final long MAX_ARCHIVE_BYTES = 1L << 30;

    /**
     * The most bytes of one entry of Parison's own data, {@code project.json} and each file below {@code .parison/},
     * which are read into memory to be parsed.
     */
    static final int MAX_DATA_BYTES = 64 << 20;

    /**
     * The most files a contributed format may write for one document, as many as an import reads from an archive. A
     * format beyond it, or beyond the server's limit of one file in bytes for one document, is left out of the export.
     */
    static final int MAX_CONTRIBUTED_FILES = ArchiveReader.MAX_ENTRIES;

    /**
     * The most places where documents wait for a file that an archive may bring.
     */
    static final int MAX_PENDING = 10_000;

    /**
     * The time of every archive entry, fixed so equal projects give equal archives.
     */
    private static final LocalDateTime ENTRY_TIME = LocalDateTime.of(2026, 1, 1, 0, 0);

    /**
     * Reads and writes JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Builds the fixers that bring an older manifest to the current format version.
     */
    private static final DataFixerRuntimeFactory MANIFEST_FIXERS = new DataFixerRuntimeFactory();

    /**
     * Stands for the top of the project in maps that cannot hold {@code null} keys.
     */
    @NotNull
    private static final UUID TOP = new UUID(0L, 0L);

    /**
     * Checks projects, modules and access.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Reads and creates documents.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Records every export.
     */
    @NotNull
    private final ExportLog exportLog;

    /**
     * Gives the lens on a project's folders.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Lists and reads the files the project keeps as they are, and keeps the ones an import brings.
     */
    @NotNull
    private final AssetService keptFiles;

    /**
     * The folder side of archives.
     */
    @NotNull
    private final ArchiveTree tree;

    /**
     * The source of the date in download names.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the temporary files of exports and imports.
     */
    @NotNull
    private final TemporaryFiles temporary;

    /**
     * The limits of one file, which bound one entry of an archive.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Runs the database side of an import, after its upload is unpacked.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * The projects' export settings.
     */
    @NotNull
    private final ExportProfiles profiles;

    /**
     * Reads the references a document holds, for the revisions its pins need and the reserved files it names.
     */
    @NotNull
    private final ReferenceStore referenceRows;

    /**
     * The places where documents expect a file that does not exist yet.
     */
    @NotNull
    private final PendingFileStore pendingFiles;

    /**
     * Tells the services of an export where something is held, also out of the exporting person's sight.
     */
    @NotNull
    private final HeldLookup held;

    /**
     * Computes the access of whoever exports.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Creates the service.
     *
     * @param projects  checks projects, modules and access
     * @param documents reads and creates documents
     * @param registry  the installed modules
     * @param exportLog records every export
     * @param folders   gives the lens on a project's folders
     * @param keptFiles lists, reads and keeps the files the project keeps as they are
     * @param tree      the folder side of archives
     * @param clock     the source of the date in download names
     * @param temporary creates the temporary files of exports and imports
     * @param settings  the limits of one file, which bound one entry of an archive
     * @param transactions the transaction manager an import writes its project with, once its upload is unpacked
     * @param profiles  the projects' export settings
     * @param referenceRows reads the references a document holds
     * @param pendingFiles the places where documents expect a file that does not exist yet
     * @param held      tells the services of an export where something is held, also out of the person's sight
     * @param guard     computes the access of whoever exports
     * @throws NullPointerException if an argument is {@code null}
     */
    public ArchiveService(@NotNull final ProjectService projects,
                          @NotNull final DocumentService documents,
                          @NotNull final ModuleRegistry registry,
                          @NotNull final ExportLog exportLog,
                          @NotNull final FolderService folders,
                          @NotNull final AssetService keptFiles,
                          @NotNull final ArchiveTree tree,
                          @NotNull final Clock clock,
                          @NotNull final TemporaryFiles temporary,
                          @NotNull final ServerSettings settings,
                          @NotNull final PlatformTransactionManager transactions,
                          @NotNull final ExportProfiles profiles,
                          @NotNull final ReferenceStore referenceRows,
                          @NotNull final PendingFileStore pendingFiles,
                          @NotNull final HeldLookup held,
                          @NotNull final DocumentGuard guard) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.exportLog = Objects.requireNonNull(exportLog, "exportLog");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.keptFiles = Objects.requireNonNull(keptFiles, "keptFiles");
        this.tree = Objects.requireNonNull(tree, "tree");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.temporary = Objects.requireNonNull(temporary, "temporary");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.referenceRows = Objects.requireNonNull(referenceRows, "referenceRows");
        this.pendingFiles = Objects.requireNonNull(pendingFiles, "pendingFiles");
        this.held = Objects.requireNonNull(held, "held");
        this.guard = Objects.requireNonNull(guard, "guard");
    }

    /**
     * Exports a project as a ZIP archive with the formats its export settings name, and records the export.
     *
     * @param projectId the project
     * @param formats   the format per document type, keyed {@code <module>:<type>}; {@code null} for the defaults
     * @param user      the acting user, a member of the project
     * @param tokenName the name of the API token the request was authenticated with, or {@code null} for a browser
     *                  session
     * @return the archive and its download name
     * @throws ApiException under the conditions of {@link #export(UUID, Map, Map, UserEntity, String)}
     */
    @NotNull
    @Transactional
    public Export export(@NotNull final UUID projectId,
                         @Nullable final Map<String, String> formats,
                         @NotNull final UserEntity user,
                         @Nullable final String tokenName) {
        return this.export(projectId, formats, null, user, tokenName);
    }

    /**
     * Exports a project as a ZIP archive and records the export.
     *
     * <p>Each document type goes out in the formats the request names for it, or else in those of the project's export
     * settings, by the rules of {@link ExportFormats}. Each format of a document writes its files at its own path. A
     * format another module contributes sees only the documents of its own module and of the type's module; when it
     * fails, or writes other files than its shape declares, its files are left out and the export names it among the
     * skipped contributions.
     *
     * @param projectId the project
     * @param formats   one format per document type, keyed {@code <module>:<type>}, {@code none} for Parison's data
     *                  only; {@code null} for none
     * @param profile   the formats per document type, keyed {@code <module>:<type>}; {@code null} for none
     * @param user      the acting user, a member of the project
     * @param tokenName the name of the API token the request was authenticated with, or {@code null} for a browser
     *                  session
     * @return the archive and its download name
     * @throws ApiException with status 404 per the project access rules, 409 if a document cannot be read or a format
     *                      of the type's own module writes other files than it declares, 422 if a choice names an
     *                      unknown type or format, a format whose module the project does not use or one type in both
     *                      maps, or chosen formats would write the same path (type format-collision)
     */
    @NotNull
    @Transactional
    public Export export(@NotNull final UUID projectId,
                         @Nullable final Map<String, String> formats,
                         @Nullable final Map<String, List<String>> profile,
                         @NotNull final UserEntity user,
                         @Nullable final String tokenName) {
        final ProjectEntity project = this.projects.get(projectId, user);
        final List<ProjectModuleEntity> modules = this.projects.modules(projectId, user);
        final Set<ModuleId> enabled = modules.stream().map(ProjectModuleEntity::moduleId).filter(ModuleId::isValid)
                .map(ModuleId::of).collect(Collectors.toCollection(LinkedHashSet::new));
        final SortedMap<String, List<ExportFormats.Option>> chosen = ExportFormats.resolve(
                ExportFormats.types(this.registry, enabled), this.profiles.saved(projectId),
                explicit(formats, profile), this.registry, enabled);
        final Set<String> failed = new HashSet<>();
        final List<ArchiveManifest.Module> manifestModules = new ArrayList<>();
        for (final ProjectModuleEntity module : modules) {
            final String version = this.registry.find(ModuleId.of(module.moduleId()))
                    .map(installed -> Objects.requireNonNull(installed.manifest()).version().toString())
                    .orElse("unknown");
            manifestModules.add(new ArchiveManifest.Module(module.moduleId(), version));
        }
        final Set<String> skipped = new LinkedHashSet<>();
        final Set<Skipped> left = new LinkedHashSet<>();
        final List<Refused> refusedFormats = new ArrayList<>();
        final Extensions extensions = this.registry.extensions(enabled, failure -> {
            if (skipped.add(failure.message())) {
                LOG.warn("Export of project {}: {}", projectId, failure.message(), failure.cause());
            }
            left.add(new Skipped(failure.contributor().value(), failure.point()));
        });
        final ExportDocuments projectDocuments = new ExportDocuments(projectId, user, Set.copyOf(enabled));
        final Consumer<ServiceFailure> serviceFailures = failure -> {
            if (skipped.add(failure.message())) {
                LOG.warn("Export of project {}: {}", projectId, failure.message(), failure.cause());
            }
            left.add(new Skipped(failure.provider().value(), failure.service()));
        };
        final ProjectServices.Elsewhere elsewhere = this.held.bind(this.guard.access(projectId, user), projectId);
        final Function<ModuleId, Services> services = module -> new ProjectServices(this.registry, enabled,
                projectId.toString(), new ServiceCaller(user.id().toString(), module), owner -> new OwnDocuments(
                projectDocuments, Set.of(owner)), extensions, serviceFailures, projectDocuments::isOpen, elsewhere);
        try {
            final FolderLens lens = this.folders.lens(projectId, user);
            final List<FolderEntity> visible = new ArrayList<>(lens.visibleFolders());
            visible.sort(Comparator.comparing(FolderEntity::id, ArchiveLayout.BY_ID));
            final List<DocumentEntity> listed = new ArrayList<>(this.documents.list(projectId, user));
            listed.sort(Comparator.comparing(DocumentEntity::id, ArchiveLayout.BY_ID));
            final List<AssetStore.Asset> kept = this.keptFiles.visible(lens);
            this.tree.requireExportWithinLimits(project, lens, visible, listed, kept);
            final List<ArchiveLayout.Folder> layoutFolders = visible.stream().map(folder -> new ArchiveLayout.Folder(
                    folder.id(), folder.parentId(), folder.name())).toList();
            final List<ArchiveLayout.Kept> layoutKept = kept.stream().map(file -> new ArchiveLayout.Kept(file.id(),
                    file.folderId(), file.name())).toList();
            // The formats are chosen before any of them writes, so every place is known while they write paths.
            final Map<UUID, List<ExportFormats.Option>> optionsOf = new HashMap<>();
            for (final DocumentEntity stored : listed) {
                optionsOf.put(stored.id(), this.optionsOf(stored, chosen));
            }
            final ArchiveLayout.Layout places = ArchiveLayout.of(layoutFolders, listed.stream().map(stored ->
                    new ArchiveLayout.Document(stored.id(), stored.folderId(), stored.name(),
                            optionsOf.get(stored.id()).stream().map(option -> new ArchiveLayout.Output(
                                    option.shape(), List.of())).toList())).toList(), layoutKept);
            final ExportPlaces exportPlaces = this.exportPlaces(projectId, lens, kept, places);
            try (Spill data = new Spill(this.temporary.create());
                 Spill files = new Spill(this.temporary.create())) {
                final List<Written> written = new ArrayList<>();
                final Map<UUID, Set<Integer>> pins = new HashMap<>();
                final Set<String> referenced = new HashSet<>();
                for (final DocumentEntity stored : listed) {
                    final DocumentContent read = this.documents.read(projectId, stored.id(), user);
                    final DocumentEntity document = read.document();
                    final DocumentDefinition<?> definition = this.documents.definition(document.moduleId(),
                            document.typeName());
                    data.add(ArchiveManifest.DATA + "/documents/" + document.id() + ".json",
                            TreeText.json(read.content()).getBytes(StandardCharsets.UTF_8));
                    for (final ReferenceStore.Row row : this.referenceRows.ofDocument(document.id())) {
                        if (row.kind().equals(ReferenceKind.ASSET.id())) {
                            referenced.add(row.target());
                            final UUID target = uuidOrNull(row.target());
                            if (target != null && row.revision() != null) {
                                pins.computeIfAbsent(target, key -> new TreeSet<>()).add(row.revision());
                            }
                        }
                    }
                    final List<ExportFormats.Option> options = optionsOf.getOrDefault(document.id(), List.of());
                    final List<String> claims = places.claims().getOrDefault(document.id(), List.of());
                    final List<Output> outputs = new ArrayList<>();
                    final FormatContext base = FormatContext.of(extensions, projectDocuments,
                            services.apply(definition.type().module()));
                    // Each export view of the document is mapped once, on first use, for all of its formats, with the
                    // export's files to read: a view that draws images reads them while a format writes it.
                    DocumentViews views = null;
                    for (int index = 0; index < options.size(); index++) {
                        final ExportFormats.Option option = options.get(index);
                        final String place = ExportPlaces.placeOf(claims.get(index), option.shape().isFile());
                        final ContributedFormat<?> contributed = option.contributed();
                        final ViewedFormat viewed = option.viewed();
                        if (viewed != null && views == null) {
                            views = DocumentViews.of(projectDocument(definition, document, read.content()),
                                    exportPlaces.views(base));
                        }
                        FormatRefusal refusal;
                        try {
                            refusal = viewed == null ? refusalOf(definition, option, read.content(), document.name())
                                    : Objects.requireNonNull(views, "views").refusal(viewed);
                        } catch (final ViewMappingException mapping) {
                            final String message = "Export: the formats of the export view " + mapping.view()
                                    + " are left out for the document \"" + document.name() + "\" because "
                                    + mapping.getMessage();
                            if (skipped.add(message)) {
                                LOG.warn("{}", message, mapping.getCause());
                            }
                            left.add(new Skipped(mapping.host().value(), mapping.view()));
                            failed.add(definition.type().id() + "/" + option.name());
                            outputs.add(new Output(option, List.of(), false));
                            continue;
                        }
                        FileSet formatFiles = null;
                        if (refusal == null) {
                            try {
                                if (viewed != null) {
                                    final ModuleId contributor = viewed.contributor();
                                    formatFiles = this.writeViewed(viewed, Objects.requireNonNull(views, "views"),
                                            exportPlaces.context(FormatContext.of(extensions, new OwnDocuments(
                                                    projectDocuments, Set.of(definition.type().module(),
                                                    contributor)), services.apply(contributor)), place), document,
                                            skipped);
                                    if (formatFiles == null) {
                                        left.add(new Skipped(contributor.value(), viewed.id()));
                                        failed.add(definition.type().id() + "/" + option.name());
                                        outputs.add(new Output(option, List.of(), false));
                                        continue;
                                    }
                                } else if (contributed == null) {
                                    try {
                                        formatFiles = write(definition, option.format(), read.content(),
                                                exportPlaces.context(base, place));
                                    } catch (final ServiceException failure) {
                                        final String message = "Export: the format " + option.name() + " of "
                                                + definition.type().id() + " is left out for the document \""
                                                + document.name() + "\" because " + failure.failure().message();
                                        if (skipped.add(message)) {
                                            LOG.warn("{}", message, failure);
                                        }
                                        failed.add(definition.type().id() + "/" + option.name());
                                        outputs.add(new Output(option, List.of(), false));
                                        continue;
                                    }
                                    requireShape(definition.type(), option.format(), document, formatFiles);
                                } else {
                                    formatFiles = this.writeContributed(definition, contributed, read.content(),
                                            exportPlaces.context(FormatContext.of(extensions, new OwnDocuments(
                                                    projectDocuments, Set.of(definition.type().module(),
                                                    contributed.contributor())), services.apply(
                                                    contributed.contributor())), place), document, skipped);
                                    if (formatFiles == null) {
                                        left.add(new Skipped(contributed.contributor().value(), contributed.id()));
                                        failed.add(definition.type().id() + "/" + option.name());
                                        outputs.add(new Output(option, List.of(), false));
                                        continue;
                                    }
                                }
                            } catch (final FormatRefusedException refused) {
                                refusal = refused.refusal();
                            }
                        }
                        if (refusal != null) {
                            LOG.info("Export of project {}: the format {} of {} refuses the document \"{}\" and is "
                                    + "left out: {}", projectId, option.name(), definition.type().id(),
                                    document.name(), refusal.reason().text());
                            refusedFormats.add(this.refused(definition, option, document, refusal, enabled));
                            failed.add(definition.type().id() + "/" + option.name());
                            outputs.add(new Output(option, List.of(), false));
                            continue;
                        }
                        final FileSet output = Objects.requireNonNull(formatFiles, "formatFiles");
                        // The bytes follow one another in the spill, format after format, as the layout lists them.
                        for (final String path : output.paths()) {
                            files.add(path, Objects.requireNonNull(output.bytes(path)));
                        }
                        outputs.add(new Output(option, output.paths(), true));
                    }
                    written.add(new Written(document, List.copyOf(outputs)));
                }
                final ArchiveLayout.Layout layout = ArchiveLayout.of(layoutFolders, written.stream().map(each ->
                        new ArchiveLayout.Document(each.document().id(), each.document().folderId(),
                                each.document().name(), each.outputs().stream().map(output -> new ArchiveLayout.Output(
                                        output.option().shape(), output.paths(), output.written())).toList()))
                        .toList(), layoutKept);
                final Map<UUID, ArchiveManifest.Access> access = this.tree.accessOf(lens, visible);
                final List<ArchiveManifest.Folder> manifestFolders = new ArrayList<>();
                for (final FolderEntity folder : visible) {
                    final ArchiveManifest.Folder entry = new ArchiveManifest.Folder(folder.id().toString(),
                            Optional.ofNullable(folder.parentId()).map(UUID::toString), folder.name(),
                            Objects.requireNonNull(layout.folders().get(folder.id())));
                    manifestFolders.add(entry);
                    final ArchiveManifest.Access rules = access.get(folder.id());
                    if (rules != null) {
                        data.add(entry.accessPath(), TreeText.json(ArchiveManifest.Access.CODEC.encodeStart(
                                JsonNodeOps.INSTANCE, rules).getOrThrow(IllegalStateException::new))
                                .getBytes(StandardCharsets.UTF_8));
                    }
                }
                final List<String> filePaths = new ArrayList<>();
                final List<ArchiveManifest.Document> manifestDocuments = new ArrayList<>();
                for (final Written each : written) {
                    final DocumentEntity document = each.document();
                    final List<List<String>> placed = layout.outputs().getOrDefault(document.id(), List.of());
                    final List<ArchiveManifest.FormatFiles> formatFiles = new ArrayList<>();
                    for (int output = 0; output < placed.size(); output++) {
                        if (!each.outputs().get(output).written()) {
                            continue;
                        }
                        filePaths.addAll(placed.get(output));
                        formatFiles.add(new ArchiveManifest.FormatFiles(each.outputs().get(output).option().name(),
                                placed.get(output)));
                    }
                    manifestDocuments.add(new ArchiveManifest.Document(document.id().toString(), document.moduleId(),
                            document.typeName(), document.name(), Optional.ofNullable(document.folderId())
                            .map(UUID::toString), document.dataVersion(), formatFiles.stream().findFirst()
                            .map(ArchiveManifest.FormatFiles::name), layout.files().getOrDefault(document.id(),
                            List.of()), formatFiles.size() > 1 ? Optional.of(List.copyOf(formatFiles))
                            : Optional.empty()));
                }
                // The log names what was written: a contributed format left out of any document of its type is not.
                final SortedMap<String, List<String>> used = new TreeMap<>();
                chosen.forEach((type, chosenOptions) -> used.put(type, chosenOptions.stream()
                        .map(ExportFormats.Option::name).filter(name -> !failed.contains(type + "/" + name)).toList()));
                final List<ArchiveManifest.File> manifestFiles = new ArrayList<>();
                final Map<String, AssetStore.Revision> pinnedRevisions = new LinkedHashMap<>();
                for (final AssetStore.Asset file : kept) {
                    final String path = Objects.requireNonNull(layout.kept().get(file.id()));
                    final List<ArchiveManifest.Revision> earlier = new ArrayList<>();
                    for (final int number : pins.getOrDefault(file.id(), Set.of())) {
                        if (number == file.currentRevision()) {
                            continue;
                        }
                        final Optional<AssetStore.Revision> revision = this.keptFiles.revisionOf(file.id(), number);
                        if (revision.isPresent()) {
                            earlier.add(new ArchiveManifest.Revision(number, revision.get().hash().hex()));
                            pinnedRevisions.put(ArchiveManifest.File.revisionPath(file.id().toString(), number),
                                    revision.get());
                        }
                    }
                    manifestFiles.add(new ArchiveManifest.File(file.id().toString(), file.name(),
                            Optional.ofNullable(file.folderId()).map(UUID::toString), path,
                            Optional.of(file.hash().hex()), Optional.of(file.media().mediaType()),
                            Optional.of(file.currentRevision()), earlier.isEmpty() ? Optional.empty()
                            : Optional.of(List.copyOf(earlier))));
                }
                final List<ArchiveManifest.Pending> manifestPending = new ArrayList<>();
                for (final PendingFileStore.Pending reservation : this.pendingFiles.inProject(projectId)) {
                    if (referenced.contains(reservation.id().toString())
                            && exportPlaces.reserves(reservation.id())) {
                        manifestPending.add(new ArchiveManifest.Pending(reservation.id().toString(),
                                reservation.path()));
                    }
                }
                final ArchiveManifest manifest = new ArchiveManifest(ArchiveManifest.FORMAT_VERSION,
                        ModuleApi.version().toString(), project.name(), Optional.ofNullable(project.description()),
                        project.pathLimitsLiftedAt() != null, manifestModules, manifestFolders, manifestDocuments,
                        manifestFiles, manifestPending);
                final TemporaryFile archive = this.temporary.create();
                boolean done = false;
                try {
                    try (ZipOutputStream zip = new ZipOutputStream(archive.output(), StandardCharsets.UTF_8)) {
                        put(zip, ArchiveManifest.PATH, TreeText.json(ArchiveManifest.CODEC.encodeStart(
                                JsonNodeOps.INSTANCE, manifest).getOrThrow(IllegalStateException::new))
                                .getBytes(StandardCharsets.UTF_8));
                        data.writeTo(zip, null);
                        for (final Map.Entry<String, AssetStore.Revision> revision : pinnedRevisions.entrySet()) {
                            putEntry(zip, revision.getKey());
                            try (InputStream input = this.keptFiles.open(revision.getValue())) {
                                input.transferTo(zip);
                            }
                            zip.closeEntry();
                        }
                        files.writeTo(zip, filePaths);
                        for (final AssetStore.Asset file : kept) {
                            putEntry(zip, Objects.requireNonNull(layout.kept().get(file.id())));
                            this.keptFiles.copyContentOf(file, zip);
                            zip.closeEntry();
                        }
                        for (final String directory : layout.empty()) {
                            put(zip, directory, null);
                        }
                    }
                    this.exportLog.record(projectId, user, tokenName, used);
                    final String date = LocalDate.ofInstant(this.clock.instant(), ZoneOffset.UTC).toString();
                    final Export export = new Export(slug(project.name(), "project") + "-" + date + ".zip", archive,
                            List.copyOf(skipped), List.copyOf(left), List.copyOf(refusedFormats));
                    if (TransactionSynchronizationManager.isSynchronizationActive()) {
                        TransactionSynchronizationManager.registerSynchronization(new CloseOnRollback(export));
                    }
                    done = true;
                    return export;
                } finally {
                    if (!done) {
                        archive.close();
                    }
                }
            } catch (final IOException exception) {
                throw new UncheckedIOException(exception);
            }
        } finally {
            projectDocuments.close();
        }
    }

    /**
     * Asks every format a project offers whether it refuses one of the documents the person sees, before anyone
     * exports.
     *
     * <p>Every format of every document type of the modules the project uses counts, chosen or not, so the export
     * settings show the reason beside a format before it is checked. Only formats that answer
     * {@link DocumentFormat#refusal(Object)} themselves are asked, so documents of types whose formats never refuse
     * are not read. A format for an export view is asked about the document's view, which the view's module maps as
     * an export would. A format whose answer throws, or whose view cannot be made, is logged and counts as not
     * refusing; the export finds out.
     *
     * @param projectId the project
     * @param user      the acting user, a member of the project
     * @return the refusals by document id, then by the type's order of formats; a document that cannot be read is
     *         left out and logged
     * @throws ApiException with status 404 per the project access rules
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<Refused> refusals(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        this.projects.get(projectId, user);
        final Set<ModuleId> enabled = this.projects.modules(projectId, user).stream()
                .map(ProjectModuleEntity::moduleId).filter(ModuleId::isValid).map(ModuleId::of)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        final SortedMap<String, DocumentDefinition<?>> types = ExportFormats.types(this.registry, enabled);
        final Map<String, List<ExportFormats.Option>> asking = new HashMap<>();
        types.forEach((id, definition) -> asking.put(id, ExportFormats.available(definition, this.registry, enabled)
                .stream().filter(option -> answersRefusal(option.format())).toList()));
        final List<DocumentEntity> listed = new ArrayList<>(this.documents.list(projectId, user));
        listed.sort(Comparator.comparing(DocumentEntity::id, ArchiveLayout.BY_ID));
        final List<Refused> refusals = new ArrayList<>();
        // View formats judge the view, so the module that declares it maps the document as an export would.
        final ExportDocuments projectDocuments = new ExportDocuments(projectId, user, Set.copyOf(enabled));
        try {
            final Extensions extensions = this.registry.extensions(enabled, failure -> LOG.debug("Export refusals "
                    + "of project {}: {}", projectId, failure.message()));
            final ProjectServices.Elsewhere elsewhere = this.held.bind(this.guard.access(projectId, user),
                    projectId);
            final Function<ModuleId, Services> services = module -> new ProjectServices(this.registry, enabled,
                    projectId.toString(), new ServiceCaller(user.id().toString(), module), owner -> new OwnDocuments(
                    projectDocuments, Set.of(owner)), extensions, failure -> LOG.debug("Export refusals of project "
                    + "{}: {}", projectId, failure.message()), projectDocuments::isOpen, elsewhere);
            for (final DocumentEntity stored : listed) {
                final String type = stored.moduleId() + ":" + stored.typeName();
                final List<ExportFormats.Option> options = asking.getOrDefault(type, List.of());
                if (options.isEmpty()) {
                    continue;
                }
                final DocumentDefinition<?> definition = Objects.requireNonNull(types.get(type));
                final JsonNode content;
                try {
                    content = this.documents.read(projectId, stored.id(), user).content();
                } catch (final ApiException unreadable) {
                    // The export itself names a document it cannot read; the settings stay usable.
                    LOG.warn("Export refusals of project {}: the document {} cannot be read: {}", projectId,
                            stored.id(), unreadable.getMessage());
                    continue;
                }
                DocumentViews views = null;
                for (final ExportFormats.Option option : options) {
                    final ViewedFormat viewed = option.viewed();
                    final FormatRefusal refusal;
                    if (viewed == null) {
                        refusal = refusalOf(definition, option, content, stored.name());
                    } else {
                        if (views == null) {
                            views = DocumentViews.of(projectDocument(definition, stored, content), FormatContext.of(
                                    extensions, projectDocuments, services.apply(definition.type().module())));
                        }
                        refusal = viewRefusalOf(views, viewed, stored.name());
                    }
                    if (refusal != null) {
                        refusals.add(this.refused(definition, option, stored, refusal, enabled));
                    }
                }
            }
        } finally {
            projectDocuments.close();
        }
        return List.copyOf(refusals);
    }

    /**
     * Asks a view format before writing whether it refuses a document's view.
     *
     * @param views        the document's views
     * @param viewed       the view format
     * @param documentName the document's name, for the log
     * @return the refusal, or {@code null} if the format does not refuse the view, its answer failed, or the view
     *         cannot be made, which the export reports
     */
    @Nullable
    private static FormatRefusal viewRefusalOf(@NotNull final DocumentViews views,
                                               @NotNull final ViewedFormat viewed,
                                               @NotNull final String documentName) {
        try {
            return views.refusal(viewed);
        } catch (final ViewMappingException mapping) {
            LOG.warn("Export refusals: the document \"{}\" has no view for {}: {}", documentName, viewed.id(),
                    mapping.getMessage());
            return null;
        }
    }

    /**
     * Tells whether a format answers {@link DocumentFormat#refusal(Object)} itself rather than with the default that
     * refuses nothing.
     *
     * @param format the format
     * @return {@code true} if its class or a superclass other than the interface declares the method
     */
    static boolean answersRefusal(@NotNull final DocumentFormat<?> format) {
        try {
            return format.getClass().getMethod("refusal", Object.class).getDeclaringClass() != DocumentFormat.class;
        } catch (final NoSuchMethodException | SecurityException missing) {
            return true;
        }
    }

    /**
     * Asks a format before writing whether it refuses a document.
     *
     * @param <T>          the content type
     * @param definition   the document type
     * @param option       the format
     * @param content      the stored content
     * @param documentName the document's name, for the log
     * @return the refusal, or {@code null} if the format does not refuse the document or its answer failed
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private static <T> FormatRefusal refusalOf(@NotNull final DocumentDefinition<T> definition,
                                               @NotNull final ExportFormats.Option option,
                                               @NotNull final JsonNode content,
                                               @NotNull final String documentName) {
        if (!answersRefusal(option.format())) {
            return null;
        }
        try {
            return ((DocumentFormat<T>) option.format()).refusal(decode(definition, content)).orElse(null);
        } catch (final RuntimeException | LinkageError failure) {
            LOG.warn("The format {} of {} could not tell whether it refuses the document \"{}\"; it is asked to "
                    + "write it", option.name(), definition.type().id(), documentName, failure);
            return null;
        }
    }

    /**
     * Makes the listed form of a refusal, keeping the format it names instead only when the type offers that format
     * in the project and it is another one.
     *
     * @param definition the document type
     * @param option     the refusing format
     * @param document   the document
     * @param refusal    the refusal
     * @param enabled    the ids of the modules the project uses
     * @return the refusal as listed
     */
    @NotNull
    private Refused refused(@NotNull final DocumentDefinition<?> definition,
                            @NotNull final ExportFormats.Option option,
                            @NotNull final DocumentEntity document,
                            @NotNull final FormatRefusal refusal,
                            @NotNull final Set<ModuleId> enabled) {
        final Optional<String> instead = refusal.instead().filter(name -> !name.equals(option.name())
                && ExportFormats.available(definition, this.registry, enabled).stream()
                .anyMatch(other -> other.name().equals(name)));
        final ModuleId contributor = option.contributor();
        return new Refused(definition.type().id(), option.name(), contributor == null ? null : contributor.value(),
                document.id(), document.name(), refusal.reason(), instead);
    }

    /**
     * Returns the formats a document goes out in.
     *
     * @param stored the document
     * @param chosen the formats chosen per type id
     * @return the formats, in order; empty for Parison's data only, and for a document whose type is not installed,
     *         whose reading then fails with the reason
     */
    @NotNull
    private List<ExportFormats.Option> optionsOf(@NotNull final DocumentEntity stored,
                                                 @NotNull final SortedMap<String, List<ExportFormats.Option>> chosen) {
        final DocumentDefinition<?> definition;
        try {
            definition = this.documents.definition(stored.moduleId(), stored.typeName());
        } catch (final ApiException missing) {
            return List.of();
        }
        return chosen.getOrDefault(definition.type().id(), definition.formats().stream().findFirst()
                .map(format -> List.of(new ExportFormats.Option(format, null))).orElse(List.of()));
    }

    /**
     * Collects where the files and documents of an export lie, for the formats that write paths to them.
     *
     * <p>A reserved file is expected at its place in the tree: below the deepest of its folders that exists, at that
     * folder's archive path, and below that with its names made safe for archives. A place below a folder the person
     * does not see is left out, so neither the folder's name nor the expected file reaches the archive; formats get
     * no path for it, as for a hidden file.
     *
     * @param projectId the project
     * @param lens      the exporting person's lens
     * @param kept      the files the person sees
     * @param places    the layout of the formats' shapes
     * @return the places
     */
    @NotNull
    private ExportPlaces exportPlaces(@NotNull final UUID projectId,
                                      @NotNull final FolderLens lens,
                                      @NotNull final List<AssetStore.Asset> kept,
                                      @NotNull final ArchiveLayout.Layout places) {
        final Map<UUID, AssetStore.Asset> files = new HashMap<>();
        kept.forEach(file -> files.put(file.id(), file));
        final Map<UUID, String> pending = new HashMap<>();
        for (final PendingFileStore.Pending reservation : this.pendingFiles.inProject(projectId)) {
            // The folders of the place that exist: one the person does not see hides the place, name and all.
            final List<UUID> along = this.pendingFiles.foldersAlong(projectId, reservation.key());
            if (along.stream().anyMatch(folder -> !lens.sees(folder))) {
                continue;
            }
            final List<String> names = List.of(reservation.path().split("/", -1));
            final String base = along.isEmpty() ? "" : Objects.requireNonNull(places.folders().get(along.getLast()));
            final List<String> rest = new ArrayList<>();
            for (final String name : names.subList(along.size(), names.size())) {
                rest.add(ExportPaths.segment(name));
            }
            pending.put(reservation.id(), ProjectPaths.join(base, String.join("/", rest)));
        }
        final Map<String, String> documents = new HashMap<>();
        places.claims().forEach((id, claims) -> {
            if (!claims.isEmpty()) {
                documents.put(id.toString(), claims.getFirst());
            }
        });
        return new ExportPlaces(files, places.kept(), pending, documents, new StoredRevisions());
    }

    /**
     * Reads a text as a file id.
     *
     * @param text the text
     * @return the id, or {@code null} if the text is none
     */
    @Nullable
    private static UUID uuidOrNull(@NotNull final String text) {
        try {
            return UUID.fromString(text);
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Joins a request's two ways of choosing formats.
     *
     * @param formats one format per type id, or {@code null}
     * @param profile the formats per type id, or {@code null}
     * @return the formats per type id
     * @throws ApiException with status 422 if a type is in both maps or a list is {@code null}
     */
    @NotNull
    private static Map<String, List<String>> explicit(@Nullable final Map<String, String> formats,
                                                      @Nullable final Map<String, List<String>> profile) {
        final Map<String, List<String>> explicit = ExportFormats.lists(formats);
        if (profile == null) {
            return explicit;
        }
        for (final Map.Entry<String, List<String>> choice : profile.entrySet()) {
            if (choice.getValue() == null) {
                throw ApiException.invalid("The document type " + choice.getKey() + " needs a list of formats; send "
                        + "an empty list for Parison's data only");
            }
            if (explicit.put(choice.getKey(), choice.getValue()) != null) {
                throw ApiException.invalid("The document type " + choice.getKey() + " is named in formats and in "
                        + "profile; name it in one of them");
            }
        }
        return explicit;
    }

    /**
     * Writes a document with a format another module contributes, containing its failure.
     *
     * <p>The format's context reads only documents of the contributing module's and the type's module's types, and
     * its services call as the contributing module. A {@link ServiceException} leaves the format out with a message
     * that names the failed service, whose failure was already listed against its publisher.
     *
     * @param <T>         the content type
     * @param definition  the document type
     * @param contributed the contributed format
     * @param content     the stored content
     * @param context     the format's context: the contributions, the documents of the contributing module and of the
     *                    type's module, the services as the contributing module calls them, and the files and links
     *                    from the format's place
     * @param document    the document, for the messages
     * @param skipped     receives the message of a failure
     * @return the files, or {@code null} if the format failed or wrote other files than its shape declares
     * @throws FormatRefusedException if the format refuses the document while it writes, which is no failure
     */
    @Nullable
    private <T> FileSet writeContributed(@NotNull final DocumentDefinition<T> definition,
                                         @NotNull final ContributedFormat<?> contributed,
                                         @NotNull final JsonNode content,
                                         @NotNull final FormatContext context,
                                         @NotNull final DocumentEntity document,
                                         @NotNull final Set<String> skipped) {
        final String what = "the format " + contributed.name() + " that " + contributed.contributor()
                + " contributes to " + definition.type().id();
        final FileSet files;
        final String problem;
        try {
            files = write(definition, contributed.format(), content, context);
            problem = contributedProblem(contributed, files, this.settings.fileLimits().fileBytes());
        } catch (final ServiceException failure) {
            final String message = "Export: " + what + " is left out for the document \"" + document.name()
                    + "\" because " + failure.failure().message();
            if (skipped.add(message)) {
                LOG.warn("{}", message, failure);
            }
            return null;
        } catch (final FormatRefusedException refused) {
            throw refused;
        } catch (final RuntimeException | LinkageError failure) {
            final String message = "Export: " + what + " failed for the document \"" + document.name() + "\" and "
                    + "is left out: " + failure;
            if (skipped.add(message)) {
                LOG.warn("{}", message, failure);
            }
            return null;
        }
        if (problem != null) {
            final String message = "Export: " + what + " " + problem + " for the document \"" + document.name()
                    + "\" and is left out";
            if (skipped.add(message)) {
                LOG.warn("{}", message);
            }
            return null;
        }
        return files;
    }

    /**
     * Checks what a contributed format wrote: that it wrote a file set, within the limits, in its declared shape.
     *
     * @param contributed the format
     * @param files       what it returned, {@code null} included
     * @param maxBytes    the most bytes it may write for one document, all files together: the server's limit of one
     *                    file, which is also what an import reads of one entry
     * @return the problem, or {@code null} if the files can be placed
     */
    @Nullable
    static String contributedProblem(@NotNull final ContributedFormat<?> contributed,
                                     @Nullable final FileSet files,
                                     final long maxBytes) {
        if (files == null) {
            return "returned no file set";
        }
        if (files.size() > MAX_CONTRIBUTED_FILES) {
            return "wrote " + files.size() + " files, more than the " + MAX_CONTRIBUTED_FILES + " a format may write";
        }
        if (files.byteCount() > maxBytes) {
            return "wrote " + files.byteCount() + " bytes, more than the " + maxBytes + " a format may write";
        }
        return contributed.shape().problemWith(files);
    }

    /**
     * Imports an archive as a new project.
     *
     * <p>The entries the import needs are unpacked into temporary files, which are removed before the method
     * returns, whether it succeeds or not.
     *
     * @param archive the archive
     * @param name    the name of the new project, or {@code null} for the name in the archive
     * @param user    the acting user, who becomes the owner
     * @return the new project
     * @throws ApiException with status 413 if the archive is too large, 422 if it is not a valid Parison archive, needs
     *                      modules that are not installed, or a document is invalid
     */
    @NotNull
    public Imported importArchive(@NotNull final TemporaryFile archive,
                                  @Nullable final String name,
                                  @NotNull final UserEntity user) {
        if (archive.size() > MAX_ARCHIVE_BYTES) {
            throw ApiException.tooLarge("The archive is larger than " + MAX_ARCHIVE_BYTES + " bytes");
        }
        final ArchiveReader.Budget budget = ArchiveReader.Budget.forFiles(this.settings.fileLimits().fileBytes());
        try (ArchiveReader.Entries entries = ArchiveReader.read(archive, path -> path.equals(ArchiveManifest.PATH)
                || (path.startsWith(ArchiveManifest.DATA + "/") && !path.startsWith(ArchiveManifest.REVISIONS + "/")),
                budget, this.temporary)) {
            return this.importArchive(archive, entries, budget, name, user);
        }
    }

    /**
     * Imports an archive whose manifest and data entries are unpacked.
     *
     * @param archive the archive
     * @param entries the unpacked manifest and data entries
     * @param budget  the limits the archive is read within
     * @param name    the name of the new project, or {@code null} for the name in the archive
     * @param user    the acting user, who becomes the owner
     * @return the new project
     * @throws ApiException as {@link #importArchive(TemporaryFile, String, UserEntity)} does
     */
    @NotNull
    private Imported importArchive(@NotNull final TemporaryFile archive,
                                   @NotNull final ArchiveReader.Entries entries,
                                   @NotNull final ArchiveReader.Budget budget,
                                   @Nullable final String name,
                                   @NotNull final UserEntity user) {
        final ArchiveManifest manifest = this.readManifest(bytesOf(entries.get(ArchiveManifest.PATH)));
        final List<String> missing = Stream.concat(manifest.modules().stream().map(ArchiveManifest.Module::id),
                        manifest.documents().stream().map(ArchiveManifest.Document::module)).distinct()
                .filter(id -> !ModuleId.isValid(id) || this.registry.find(ModuleId.of(id)).isEmpty()).toList();
        if (!missing.isEmpty()) {
            throw ApiException.invalid("The archive needs the modules " + String.join(", ", missing)
                    + ", which are not installed on this server or failed to load");
        }
        for (final ArchiveManifest.Document document : manifest.documents()) {
            if (entries.get(document.dataPath()) == null) {
                throw ApiException.invalid("The archive has no data for the document \"" + document.name()
                        + "\"; expected " + document.dataPath());
            }
        }
        final Set<String> keptPaths = new HashSet<>();
        for (final ArchiveManifest.File file : manifest.files()) {
            keptPaths.add(file.path());
            file.revisions().orElse(List.of()).forEach(revision -> keptPaths.add(ArchiveManifest.File.revisionPath(
                    file.id(), revision.number())));
        }
        try (ArchiveReader.Entries keptEntries = keptPaths.isEmpty() ? new ArchiveReader.Entries()
                : ArchiveReader.read(archive, keptPaths::contains, budget, this.temporary)) {
            // The bytes are checked against their hashes before anything is stored.
            requireHashes(manifest.files(), keptEntries.files());
            final Map<String, BlobService.Blob> kept = this.storeKept(keptEntries.files(), keptPaths);
            return Objects.requireNonNull(this.transactions.execute(status -> this.importArchive(manifest, entries,
                    kept, name, user)));
        }
    }

    /**
     * Creates the project of an archive whose entries are unpacked.
     *
     * @param manifest the manifest in the current format version
     * @param entries  the unpacked data entries
     * @param kept     the kept files' stored content by archive path
     * @param name     the name of the new project, or {@code null} for the name in the archive
     * @param user     the acting user, who becomes the owner
     * @return the new project
     * @throws ApiException as {@link #importArchive(TemporaryFile, String, UserEntity)} does
     */
    @NotNull
    private Imported importArchive(@NotNull final ArchiveManifest manifest,
                                   @NotNull final ArchiveReader.Entries entries,
                                   @NotNull final Map<String, BlobService.Blob> kept,
                                   @Nullable final String name,
                                   @NotNull final UserEntity user) {
        final ArchiveTree.Plan plan = this.tree.plan(manifest);
        final ProjectEntity project = this.projects.create(name == null ? manifest.projectName() : name,
                manifest.projectDescription().orElse(null), user);
        for (final ArchiveManifest.Module module : manifest.modules()) {
            this.projects.enable(project.id(), module.id(), user);
        }
        if (manifest.pathLimitsLifted()) {
            this.tree.liftLimits(project, user);
        }
        final List<ArchiveViews.Note> notes = new ArrayList<>(plan.notes());
        this.tree.create(project, plan, path -> bytesOf(entries.get(path)), user, notes);
        // Files come first: they get new ids, and the documents' references are pointed at them.
        final Map<UUID, UUID> fileIds = new HashMap<>();
        final Map<UUID, Map<Integer, Integer>> revisionNumbers = new HashMap<>();
        final Map<String, UUID> filesAt = new HashMap<>();
        for (final KeptFile file : this.keepFiles(project, plan, manifest.files(), kept, user, notes)) {
            filesAt.put(PendingFileStore.keyOf(file.names()), file.id());
            final UUID archived = uuidOrNull(file.archived());
            // An id that is no UUID cannot be what a file reference holds.
            if (archived != null) {
                fileIds.put(archived, file.id());
                revisionNumbers.put(archived, file.revisions());
            }
        }
        // Places where documents wait for a file are reserved again; a file the archive brings there ends the wait.
        for (final ArchiveManifest.Pending reservation : manifest.pending()) {
            final UUID archived = uuidOrNull(reservation.id());
            final List<String> names = List.of(reservation.path().split("/", -1));
            if (archived == null || !ImportPlaces.isPlace(reservation.path())) {
                continue;
            }
            final UUID present = filesAt.get(PendingFileStore.keyOf(names));
            fileIds.put(archived, present != null ? present : this.pendingFiles.reserve(project.id(),
                    UUID.fromString(OrderedIds.next(this.clock)), names));
        }
        final Map<UUID, List<String>> placeNames = new HashMap<>();
        plan.folders().forEach(folder -> placeNames.put(folder.id(), folder.names()));
        // Documents that got new ids take the references to them along.
        final Map<String, String> documentIds = new HashMap<>();
        final Map<String, String> archivedNames = archivedNames(manifest, plan);
        for (final ArchiveTree.PlannedDocument planned : plan.documents()) {
            if (!planned.archived().id().equals(planned.id().toString())) {
                documentIds.put(planned.archived().id(), planned.id().toString());
            }
        }
        for (final ArchiveTree.PlannedDocument planned : plan.documents()) {
            final ArchiveManifest.Document document = planned.archived();
            final String place = planned.folder() == null ? ""
                    : String.join("/", placeNames.getOrDefault(planned.folder(), List.of()));
            this.documents.createWithContent(project.id(), planned.id(), planned.folder(), document.module(),
                    document.type(), planned.name(), document.dataVersion(),
                    parse(Objects.requireNonNull(bytesOf(entries.get(document.dataPath()))), document.dataPath()),
                    fileIds, revisionNumbers, documentIds,
                    lost -> {
                        if (lost.pinLost()) {
                            notes.add(ArchiveViews.Note.pinDropped(place, planned.name()));
                        }
                        noteLeft(lost, place, planned.name(), archivedNames, notes);
                    }, user);
        }
        return new Imported(project, plan.documents().size(), plan.folders().size(), notes);
    }

    /**
     * Returns the names of what an archive holds, by the ids it has there.
     *
     * @param manifest the archive's manifest
     * @param plan     the import's plan, whose names the documents get
     * @return the names of files and documents and the paths of awaited files, by archive id in lower case
     */
    @NotNull
    static Map<String, String> archivedNames(@NotNull final ArchiveManifest manifest,
                                             @NotNull final ArchiveTree.Plan plan) {
        final Map<String, String> names = new HashMap<>();
        manifest.files().forEach(file -> names.put(file.id().toLowerCase(Locale.ROOT), file.name()));
        manifest.pending().forEach(file -> names.put(file.id().toLowerCase(Locale.ROOT), file.path()));
        plan.documents().forEach(document -> names.put(document.archived().id().toLowerCase(Locale.ROOT),
                document.name()));
        return names;
    }

    /**
     * Notes which documents and files an imported document still names by their ids in the archive.
     *
     * @param lost     what the import could not carry over
     * @param place    the document's place, its folders' names joined by {@code /}; {@code ""} for the top
     * @param document the document's name
     * @param names    the names by archive id, as {@link #archivedNames(ArchiveManifest, ArchiveTree.Plan)}
     * @param notes    receives the note; nothing if no id is left
     */
    static void noteLeft(@NotNull final RemapLosses lost,
                         @NotNull final String place,
                         @NotNull final String document,
                         @NotNull final Map<String, String> names,
                         @NotNull final List<ArchiveViews.Note> notes) {
        if (!lost.left().isEmpty()) {
            notes.add(ArchiveViews.Note.referencesLeft(place, document, lost.left().stream()
                    .map(id -> names.getOrDefault(id.toLowerCase(Locale.ROOT), id)).sorted().toList()));
        }
    }

    /**
     * Stores the files of an import in the folders the plan created, each under a name free in its folder.
     *
     * <p>A name taken in its folder by a planned folder, a planned document or a file placed before gets
     * {@code " (2)"}, {@code " (3)"} before its extension, with a note. Files always get new ids, which the answer maps
     * their archive ids to. A file whose entry lists earlier revisions gets them as its first revisions, in the order
     * of their numbers, and its current revision as the last, so references that pin them still find them.
     *
     * @param project the new project
     * @param plan    the plan, whose folders and documents are created
     * @param files   the files, in id order
     * @param contents their stored content by archive path, earlier revisions included
     * @param user    the importer
     * @param notes   receives a sentence for every name a number was added to
     * @return each stored file, in the order given
     * @throws ApiException with status 422 if a file has an invalid name, sits in a folder the archive does not list,
     *                      or its bytes are missing
     */
    @NotNull
    List<KeptFile> keepFiles(@NotNull final ProjectEntity project,
                             @NotNull final ArchiveTree.Plan plan,
                             @NotNull final List<ArchiveManifest.File> files,
                             @NotNull final Map<String, BlobService.Blob> contents,
                             @NotNull final UserEntity user,
                             @NotNull final List<ArchiveViews.Note> notes) {
        final List<KeptFile> created = new ArrayList<>();
        if (files.isEmpty()) {
            return created;
        }
        final Map<String, ArchiveTree.PlannedFolder> folderOf = new HashMap<>();
        final Map<UUID, Set<String>> taken = new HashMap<>();
        for (final ArchiveTree.PlannedFolder folder : plan.folders()) {
            folderOf.put(folder.archiveId(), folder);
            taken.computeIfAbsent(folder.parent() == null ? TOP : folder.parent(), key -> new HashSet<>())
                    .add(EntryNames.key(folder.name()));
        }
        for (final ArchiveTree.PlannedDocument document : plan.documents()) {
            taken.computeIfAbsent(document.folder() == null ? TOP : document.folder(), key -> new HashSet<>())
                    .add(EntryNames.key(document.name()));
        }
        for (final ArchiveManifest.File file : files) {
            final String wanted = EntryNames.require("file name \"" + file.name() + "\" in the archive", file.name());
            final ArchiveTree.PlannedFolder folder = file.folder().map(folderOf::get).orElse(null);
            if (file.folder().isPresent() && folder == null) {
                throw ApiException.invalid("The file \"" + file.name() + "\" sits in the folder "
                        + file.folder().get() + ", which the archive does not list");
            }
            final BlobService.Blob content = contents.get(file.path());
            if (content == null) {
                throw ApiException.invalid("The archive has no entry " + file.path() + " for the file \""
                        + file.name() + "\"");
            }
            final Set<String> inFolder = taken.computeIfAbsent(folder == null ? TOP : folder.id(),
                    key -> new HashSet<>());
            String chosen = wanted;
            for (int number = 2; !inFolder.add(EntryNames.key(chosen)); number++) {
                chosen = AssetService.numbered(wanted, number);
            }
            if (!chosen.equals(wanted)) {
                notes.add(ArchiveViews.Note.numbered(folder == null ? "" : String.join("/", folder.names()), "file",
                        wanted, chosen));
            }
            final List<BlobService.Blob> revisions = new ArrayList<>();
            final Map<Integer, Integer> numbers = new HashMap<>();
            for (final ArchiveManifest.Revision earlier : file.revisions().orElse(List.of()).stream()
                    .sorted(Comparator.comparingInt(ArchiveManifest.Revision::number)).toList()) {
                final BlobService.Blob bytes = contents.get(ArchiveManifest.File.revisionPath(file.id(),
                        earlier.number()));
                if (bytes == null || numbers.containsKey(earlier.number())) {
                    continue;
                }
                revisions.add(bytes);
                numbers.put(earlier.number(), revisions.size());
            }
            revisions.add(content);
            file.revision().ifPresent(number -> numbers.put(number, revisions.size()));
            final List<String> names = new ArrayList<>(folder == null ? List.of() : folder.names());
            names.add(chosen);
            created.add(new KeptFile(file.id(), this.keptFiles.keep(project.id(), folder == null ? null
                    : folder.id(), chosen, revisions, user), numbers, names));
        }
        return created;
    }

    /**
     * Refuses an archive whose files do not hold the bytes its manifest names by their hash, reading the unpacked
     * entries before anything is stored.
     *
     * <p>The hashes guard against an archive changed or damaged on its way, not against a forged one: whoever changes
     * the bytes can change the hashes too.
     *
     * @param files    the files of the manifest
     * @param unpacked the unpacked entries by archive path, earlier revisions included
     * @throws ApiException with status 422 if a hash does not match
     */
    static void requireHashes(@NotNull final List<ArchiveManifest.File> files,
                              @NotNull final Map<String, TemporaryFile> unpacked) {
        for (final ArchiveManifest.File file : files) {
            final TemporaryFile current = unpacked.get(file.path());
            if (current != null && file.sha256().isPresent()) {
                requireHash(file.path(), file.sha256().get(), current);
            }
            for (final ArchiveManifest.Revision earlier : file.revisions().orElse(List.of())) {
                final String path = ArchiveManifest.File.revisionPath(file.id(), earlier.number());
                final TemporaryFile bytes = unpacked.get(path);
                if (bytes != null) {
                    requireHash(path, earlier.sha256(), bytes);
                }
            }
        }
    }

    /**
     * Refuses an entry whose bytes do not have the hash its manifest names.
     *
     * @param path     the entry's archive path
     * @param expected the SHA-256 the manifest names, in hex
     * @param content  the entry's unpacked bytes
     * @throws ApiException with status 422 if the hash does not match
     */
    private static void requireHash(@NotNull final String path,
                                    @NotNull final String expected,
                                    @NotNull final TemporaryFile content) {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java platform has SHA-256", exception);
        }
        try (InputStream input = new DigestInputStream(content.open(), digest)) {
            input.transferTo(OutputStream.nullOutputStream());
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        if (!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(expected)) {
            throw ApiException.invalid("The archive's entry " + path + " does not hold the bytes "
                    + ArchiveManifest.PATH + " names; the archive was changed or damaged since it was exported");
        }
    }

    /**
     * Stores the content of an import's kept files before the import's transaction begins, so no transaction is
     * open while the bytes are copied into the store.
     *
     * <p>Content stored for an import that then fails is used by nobody and is collected after the grace period.
     *
     * @param unpacked the unpacked entries by archive path
     * @param paths    the paths of the kept files
     * @return the stored content by archive path; a path without an entry is left out
     * @throws ApiException with status 413 if a file is larger than any file may be
     */
    @NotNull
    Map<String, BlobService.Blob> storeKept(@NotNull final Map<String, TemporaryFile> unpacked,
                                            @NotNull final Collection<String> paths) {
        final Map<String, BlobService.Blob> stored = new HashMap<>();
        for (final String path : paths) {
            final TemporaryFile content = unpacked.get(path);
            if (content != null && !stored.containsKey(path)) {
                stored.put(path, this.keptFiles.storeKept(content));
            }
        }
        return stored;
    }

    /**
     * Refuses an export whose format wrote other files than its shape declares, since the archive would place the
     * document by a shape its files do not have.
     *
     * @param type     the document type
     * @param format   the format
     * @param document the document
     * @param files    the files the format wrote
     * @throws ApiException with status 409 and {@link ProblemType#FORMAT_MISMATCH} if the files do not match
     */
    static void requireShape(@NotNull final DocumentType<?> type,
                             @NotNull final DocumentFormat<?> format,
                             @NotNull final DocumentEntity document,
                             @NotNull final FileSet files) {
        final String problem = format.shape().problemWith(files);
        if (problem != null) {
            LOG.warn("The format {} of {} {} for the document {}", format.name(), type.id(), problem, document.id());
            throw ApiException.conflict(ProblemType.FORMAT_MISMATCH, "The format " + format.name() + " of "
                    + type.id() + " " + problem + " for the document \"" + document.name() + "\", so "
                    + "the export would not know where to put its files. Export this type with another format or as "
                    + "\"" + NO_FORMAT + "\" until the module " + type.module().value()
                    + " is fixed.");
        }
    }

    /**
     * Lets a view format write a document's view and checks what it wrote, as for a contributed format.
     *
     * @param viewed   the view format
     * @param views    the document's views
     * @param context  the context of the format's contributor
     * @param document the document, for the log
     * @param skipped  the messages already logged; a new one is added and logged
     * @return the files, or {@code null} if the format failed or wrote what it may not, which is logged
     * @throws FormatRefusedException if the format refuses the document while writing
     */
    @Nullable
    private FileSet writeViewed(@NotNull final ViewedFormat viewed,
                                @NotNull final DocumentViews views,
                                @NotNull final FormatContext context,
                                @NotNull final DocumentEntity document,
                                @NotNull final Set<String> skipped) {
        final String what = "the format " + viewed.name() + " that " + viewed.contributor()
                + " contributes for the export view " + viewed.view().ref().id();
        final FileSet files;
        final String problem;
        try {
            files = views.write(viewed, context);
            problem = viewed.problem(files, MAX_CONTRIBUTED_FILES, this.settings.fileLimits().fileBytes());
        } catch (final ServiceException failure) {
            final String message = "Export: " + what + " is left out for the document \"" + document.name()
                    + "\" because " + failure.failure().message();
            if (skipped.add(message)) {
                LOG.warn("{}", message, failure);
            }
            return null;
        } catch (final FormatRefusedException refused) {
            throw refused;
        } catch (final RuntimeException | LinkageError failure) {
            final String message = "Export: " + what + " failed for the document \"" + document.name() + "\" and "
                    + "is left out: " + failure;
            if (skipped.add(message)) {
                LOG.warn("{}", message, failure);
            }
            return null;
        }
        if (problem != null) {
            final String message = "Export: " + what + " " + problem + " for the document \"" + document.name()
                    + "\" and is left out";
            if (skipped.add(message)) {
                LOG.warn("{}", message);
            }
            return null;
        }
        return files;
    }

    /**
     * Decodes a stored document into the form a mapper of its export views gets.
     *
     * @param <T>        the content type
     * @param definition the document type's definition
     * @param document   the document
     * @param content    the content in the current data version
     * @return the document with its decoded content
     * @throws IllegalStateException if the module's codec cannot decode content it stored itself
     */
    @NotNull
    private static <T> ProjectDocument<T> projectDocument(@NotNull final DocumentDefinition<T> definition,
                                                          @NotNull final DocumentEntity document,
                                                          @NotNull final JsonNode content) {
        return new ProjectDocument<>(definition.type(), document.id().toString(), document.name(),
                decode(definition, content));
    }

    /**
     * Writes a document's content with a format.
     *
     * @param <T>        the content type
     * @param definition the document type's definition
     * @param format     the format
     * @param content    the content in the current data version
     * @param context    the contributions and documents of the project
     * @return the files the format writes
     * @throws IllegalStateException if the module's codec cannot decode content it stored itself
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <T> FileSet write(@NotNull final DocumentDefinition<T> definition,
                                     @NotNull final DocumentFormat<?> format,
                                     @NotNull final JsonNode content,
                                     @NotNull final FormatContext context) {
        return ((DocumentFormat<T>) format).write(decode(definition, content), context);
    }

    /**
     * Decodes stored content with its module's codec.
     *
     * @param <T>        the content type
     * @param definition the document type's definition
     * @param content    the content in the current data version
     * @return the content
     * @throws IllegalStateException if the codec cannot decode content the module stored itself
     */
    @NotNull
    private static <T> T decode(@NotNull final DocumentDefinition<T> definition, @NotNull final JsonNode content) {
        final Codec<T> codec = definition.codec();
        return codec.parse(JsonNodeOps.INSTANCE, content).getOrThrow(message -> new IllegalStateException(
                "Stored content of " + definition.type().id() + " does not decode: " + message));
    }

    /**
     * Turns a name into a lower-case path segment of {@code a-z}, {@code 0-9} and single hyphens, for download names.
     *
     * @param name     the name
     * @param fallback the segment to use if nothing of the name remains
     * @return the slug, at most 60 characters
     */
    @NotNull
    static String slug(@NotNull final String name, @NotNull final String fallback) {
        final StringBuilder slug = new StringBuilder();
        boolean hyphen = false;
        for (final char character : name.toLowerCase(Locale.ROOT).toCharArray()) {
            if ((character >= 'a' && character <= 'z') || (character >= '0' && character <= '9')) {
                slug.append(character);
                hyphen = false;
            } else if (!hyphen && slug.length() > 0) {
                slug.append('-');
                hyphen = true;
            }
            if (slug.length() >= 60) {
                break;
            }
        }
        while (slug.length() > 0 && slug.charAt(slug.length() - 1) == '-') {
            slug.setLength(slug.length() - 1);
        }
        return slug.length() == 0 ? fallback : slug.toString();
    }

    /**
     * Adds one entry with the fixed entry time.
     *
     * @param zip   the archive being written
     * @param path  the entry name; a name ending in {@code /} is a directory
     * @param bytes the content, or {@code null} for a directory
     * @throws IOException if writing fails
     */
    private static void put(@NotNull final ZipOutputStream zip, @NotNull final String path,
                            @Nullable final byte[] bytes) throws IOException {
        putEntry(zip, path);
        if (bytes != null) {
            zip.write(bytes);
        }
        zip.closeEntry();
    }

    /**
     * Starts one entry with the fixed entry time; the caller writes its content and closes it.
     *
     * @param zip  the archive being written
     * @param path the entry name
     * @throws IOException if writing fails
     */
    private static void putEntry(@NotNull final ZipOutputStream zip, @NotNull final String path) throws IOException {
        final ZipEntry entry = new ZipEntry(path);
        entry.setTimeLocal(ENTRY_TIME);
        zip.putNextEntry(entry);
    }

    /**
     * Reads an unpacked entry of Parison's own data whole, which it is parsed from.
     *
     * @param entry the entry, or {@code null} if the archive has none
     * @return its bytes, or {@code null} without an entry
     * @throws ApiException with status 422 if the entry has more than {@value #MAX_DATA_BYTES} bytes
     */
    @Nullable
    private static byte[] bytesOf(@Nullable final TemporaryFile entry) {
        return bytesOf(entry, MAX_DATA_BYTES);
    }

    /**
     * Reads an unpacked entry whole, if it is within a bound.
     *
     * @param entry the entry, or {@code null} if the archive has none
     * @param most  the most bytes it may have
     * @return its bytes, or {@code null} without an entry
     * @throws ApiException with status 422 if the entry has more than {@code most} bytes
     */
    @Nullable
    static byte[] bytesOf(@Nullable final TemporaryFile entry, final int most) {
        if (entry == null) {
            return null;
        }
        if (entry.size() > most) {
            throw ApiException.invalid("An entry of Parison's own data has " + entry.size() + " bytes, more than "
                    + most + "; the archive was not written by Parison or was changed since");
        }
        return entry.bytes(most);
    }

    /**
     * Reads {@code project.json}, bringing an older format version to the current one through Aether Datafixers.
     *
     * @param bytes the file content, or {@code null} if the archive has none
     * @return the manifest in the current format version
     * @throws ApiException with status 422 if it is missing, invalid, or of a format version this Parison does not read
     */
    @NotNull
    private ArchiveManifest readManifest(@Nullable final byte[] bytes) {
        if (bytes == null) {
            throw ApiException.invalid(ProblemType.NOT_PARISON_ARCHIVE,
                    "The archive has no " + ArchiveManifest.PATH + "; it is not a Parison archive");
        }
        JsonNode tree = parse(bytes, ArchiveManifest.PATH);
        final JsonNode format = tree.get("formatVersion");
        if (format != null && format.isInt() && format.intValue() > ArchiveManifest.FORMAT_VERSION) {
            throw ApiException.invalid("The archive has format version " + format.intValue() + ", but this Parison "
                    + "reads format versions up to " + ArchiveManifest.FORMAT_VERSION + "; update Parison");
        }
        if (format != null && format.isInt() && format.intValue() < ArchiveManifestData.BY_TYPE.getVersion()) {
            throw ApiException.invalid("The archive has format version " + format.intValue() + ", which no Parison "
                    + "wrote; it is not a Parison archive");
        }
        if (format != null && format.isInt() && format.intValue() < ArchiveManifest.FORMAT_VERSION) {
            final AetherDataFixer fixer = MANIFEST_FIXERS.create(ArchiveManifestData.FILES,
                    new ArchiveManifestData(new InstalledArrangement()));
            final TaggedDynamic migrated = fixer.update(new TaggedDynamic(ArchiveManifest.TYPE,
                    new Dynamic<>(JsonNodeOps.INSTANCE, tree)), new DataVersion(format.intValue()),
                    ArchiveManifestData.FILES);
            tree = (JsonNode) migrated.value().value();
        }
        final ArchiveManifest manifest = ArchiveManifest.CODEC.parse(JsonNodeOps.INSTANCE, tree).getOrThrow(
                message -> ApiException.invalid(ArchiveManifest.PATH + " is invalid: " + message));
        final boolean hashed = format == null || !format.isInt()
                || format.intValue() >= ArchiveManifestData.FILES.getVersion();
        for (final ArchiveManifest.File file : manifest.files()) {
            if (hashed && file.sha256().isEmpty()) {
                throw ApiException.invalid(ArchiveManifest.PATH + " names the file " + file.path() + " without the "
                        + "sha256 an archive of format version " + ArchiveManifest.FORMAT_VERSION
                        + " gives every file");
            }
        }
        if (manifest.pending().size() > MAX_PENDING) {
            throw ApiException.invalid(ArchiveManifest.PATH + " names " + manifest.pending().size() + " places where "
                    + "documents wait for a file, more than the " + MAX_PENDING + " an archive may bring");
        }
        return manifest;
    }

    /**
     * Parses a JSON file of the archive.
     *
     * @param bytes the file content
     * @param path  the file path, for the message
     * @return the tree
     * @throws ApiException with status 422 if the file is not JSON
     */
    @NotNull
    static JsonNode parse(@NotNull final byte[] bytes, @NotNull final String path) {
        try {
            return MAPPER.readTree(new String(bytes, StandardCharsets.UTF_8));
        } catch (final JacksonException exception) {
            throw ApiException.invalid(path + " is not valid JSON: " + exception.getOriginalMessage());
        }
    }

    /**
     * A contribution an export left out because it failed.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param contributor the id of the module that contributed
     * @param point       the id of the extension point it contributed to, {@code <owner>/<name>@<major>}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Skipped(@NotNull String contributor, @NotNull String point) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Skipped {
            Objects.requireNonNull(contributor, "contributor");
            Objects.requireNonNull(point, "point");
        }
    }

    /**
     * A format that cannot write a document, with the reason in the module's words.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param type         the document type, {@code <module>:<type>}
     * @param format       the refusing format's name
     * @param contributor  the id of the module that contributes the format, or {@code null} for one of the type's
     *                     own module
     * @param document     the document's id
     * @param documentName the document's name
     * @param reason       why the format cannot write the document, with its translations
     * @param instead      the name of another format of the type, offered in the project, that writes it; empty if
     *                     the refusal names none or one the type does not offer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Refused(@NotNull String type,
                          @NotNull String format,
                          @Nullable String contributor,
                          @NotNull UUID document,
                          @NotNull String documentName,
                          @NotNull LocalizedText reason,
                          @NotNull Optional<String> instead) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component but {@code contributor} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Refused {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(documentName, "documentName");
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(instead, "instead");
        }
    }

    /**
     * An exported archive, written to a temporary file.
     *
     * <p>The caller streams the archive out with {@link #openRemovingOnClose()}, or reads it with {@link #open()}
     * and closes the export, which removes the file; {@link #close()} is idempotent. The lists are immutable; the
     * file is read by one thread at a time.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Export implements AutoCloseable {

        /**
         * The download name.
         */
        @NotNull
        private final String fileName;

        /**
         * The archive.
         */
        @NotNull
        private final TemporaryFile archive;

        /**
         * The contributions left out because they failed, one sentence each.
         */
        @NotNull
        private final List<String> skipped;

        /**
         * The contributions left out because they failed, by contributor and extension point.
         */
        @NotNull
        private final List<Skipped> skippedContributions;

        /**
         * The formats that refused a document, whose files of that document are left out.
         */
        @NotNull
        private final List<Refused> refused;

        /**
         * Creates the export.
         *
         * @param fileName             the download name, for example {@code starely-2026-11-23.zip}
         * @param archive              the archive, owned by the export from now on
         * @param skipped              the contributions left out because they failed, one sentence each, in the
         *                             order they first failed
         * @param skippedContributions the same contributions by contributor and extension point, each once, in the
         *                             order they first failed
         * @param refused              the formats that refused a document, in the order the documents were written
         */
        Export(@NotNull final String fileName,
               @NotNull final TemporaryFile archive,
               @NotNull final List<String> skipped,
               @NotNull final List<Skipped> skippedContributions,
               @NotNull final List<Refused> refused) {
            this.fileName = fileName;
            this.archive = archive;
            this.skipped = List.copyOf(skipped);
            this.skippedContributions = List.copyOf(skippedContributions);
            this.refused = List.copyOf(refused);
        }

        /**
         * Returns the formats that refused a document, whose files of that document are missing from the archive.
         * A refusal is no failure of the format's module: the reason says what about the document the format cannot
         * write.
         *
         * @return the refusals, in the order the documents were written; empty if every format wrote every document
         */
        @NotNull
        @Unmodifiable
        public List<Refused> refused() {
            return this.refused;
        }

        /**
         * Returns which contributions of other modules failed while the formats wrote and are missing from the
         * files, by the module that contributed and the extension point it contributed to.
         *
         * @return each pair once, in the order they first failed; empty if every contribution worked
         */
        @NotNull
        @Unmodifiable
        public List<Skipped> skippedContributions() {
            return this.skippedContributions;
        }

        /**
         * Returns the contributions of other modules that failed while the formats wrote and are missing from the
         * files.
         *
         * @return one sentence each, naming the contributing module and the extension point, each once, in the order
         *         they first failed; empty if every contribution worked
         */
        @NotNull
        @Unmodifiable
        public List<String> skipped() {
            return this.skipped;
        }

        /**
         * Returns the download name.
         *
         * @return the file name
         */
        @NotNull
        public String fileName() {
            return this.fileName;
        }

        /**
         * Returns the size of the archive.
         *
         * @return the size in bytes
         * @throws IllegalStateException if the export was closed
         */
        public long size() {
            return this.archive.size();
        }

        /**
         * Opens the archive for reading.
         *
         * @return the stream; the caller closes it, and closes the export afterwards
         * @throws IllegalStateException if the export was closed
         */
        @NotNull
        public InputStream open() {
            return this.archive.open();
        }

        /**
         * Opens the archive and hands its file to the stream, which removes it when it is closed; the export counts
         * as closed at once.
         *
         * @return the stream; the caller must close it
         * @throws IllegalStateException if the export was closed
         */
        @NotNull
        public InputStream openRemovingOnClose() {
            return this.archive.openRemovingOnClose();
        }

        /**
         * Removes the archive's file; a second call does nothing.
         */
        @Override
        public void close() {
            this.archive.close();
        }

        /**
         * Describes the export.
         *
         * @return the download name
         */
        @NotNull
        @Override
        public String toString() {
            return "Export[" + this.fileName + "]";
        }
    }

    /**
     * Closes an export whose transaction does not commit, so its temporary file does not wait for the next start.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CloseOnRollback implements TransactionSynchronization {

        /**
         * The export to close.
         */
        @NotNull
        private final Export export;

        /**
         * Watches an export.
         *
         * @param export the export to close if its transaction does not commit
         */
        CloseOnRollback(@NotNull final Export export) {
            this.export = export;
        }

        /**
         * Closes the export unless its transaction committed.
         *
         * @param status how the transaction ended
         */
        @Override
        public void afterCompletion(final int status) {
            if (status != STATUS_COMMITTED) {
                this.export.close();
            }
        }
    }

    /**
     * Entries of an archive spilled to a temporary file while an export is written, so the export holds only their
     * names and sizes in memory: the bytes of every entry follow one another in the file, in the order they were
     * added.
     *
     * <p>Closing removes the file; it is idempotent. Instances are confined to the thread of one export.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Spill implements AutoCloseable {

        /**
         * The file the bytes are spilled to.
         */
        @NotNull
        private final TemporaryFile file;

        /**
         * The stream that writes the file, until the entries are read back.
         */
        @Nullable
        private OutputStream output;

        /**
         * The entry names, in the order they were added.
         */
        @NotNull
        private final List<String> names = new ArrayList<>();

        /**
         * The size of each entry, in the order they were added.
         */
        @NotNull
        private final List<Integer> sizes = new ArrayList<>();

        /**
         * Starts a spill.
         *
         * @param file the file to spill to, owned by the spill from now on
         */
        Spill(@NotNull final TemporaryFile file) {
            this.file = Objects.requireNonNull(file, "file");
            this.output = file.output();
        }

        /**
         * Adds an entry.
         *
         * @param name  the entry name
         * @param bytes the entry's content
         * @throws IOException           if the file cannot be written
         * @throws IllegalStateException if the entries were read back already
         */
        void add(@NotNull final String name, @NotNull final byte[] bytes) throws IOException {
            if (this.output == null) {
                throw new IllegalStateException("The spill was read back already");
            }
            this.output.write(bytes);
            this.names.add(name);
            this.sizes.add(bytes.length);
        }

        /**
         * Writes every entry into an archive, in the order they were added.
         *
         * @param zip   the archive being written
         * @param names the entry names to use instead of the names added, in the same order and as many, or
         *              {@code null} for the names added
         * @throws IOException              if the file cannot be read or the archive cannot be written
         * @throws IllegalArgumentException if {@code names} has another number of names than entries were added
         */
        void writeTo(@NotNull final ZipOutputStream zip, @Nullable final List<String> names) throws IOException {
            if (names != null && names.size() != this.names.size()) {
                throw new IllegalArgumentException("The spill has " + this.names.size() + " entries, not "
                        + names.size());
            }
            if (this.output != null) {
                this.output.close();
                this.output = null;
            }
            try (InputStream input = new BufferedInputStream(this.file.open())) {
                for (int index = 0; index < this.names.size(); index++) {
                    putEntry(zip, names == null ? this.names.get(index) : names.get(index));
                    final int size = this.sizes.get(index);
                    final byte[] bytes = input.readNBytes(size);
                    if (bytes.length != size) {
                        throw new IOException("The spill file " + this.file + " ended early");
                    }
                    zip.write(bytes);
                    zip.closeEntry();
                }
            }
        }

        /**
         * Removes the file; a second call does nothing.
         *
         * @throws IOException if the file's stream cannot be closed; the file is removed anyway
         */
        @Override
        public void close() throws IOException {
            try {
                if (this.output != null) {
                    this.output.close();
                    this.output = null;
                }
            } finally {
                this.file.close();
            }
        }

        /**
         * Describes the spill.
         *
         * @return the number of entries
         */
        @NotNull
        @Override
        public String toString() {
            return "Spill[" + this.names.size() + " entries]";
        }
    }

    /**
     * The documents of the project being exported, as formats and their contributions see them.
     *
     * <p>Documents of a type are read the first time a format asks for the type and kept for the rest of the export.
     * The view is confined to the thread of the export and ends with it: a format or a service that keeps it, or a
     * service built on it, and uses it from another thread or after the export, gets an {@link IllegalStateException}
     * instead of the exporting person's documents.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class ExportDocuments implements ProjectDocuments {

        /**
         * The project.
         */
        @NotNull
        private final UUID projectId;

        /**
         * The acting user.
         */
        @NotNull
        private final UserEntity user;

        /**
         * The modules enabled in the project.
         */
        @NotNull
        private final Set<ModuleId> enabled;

        /**
         * The documents read so far, by document type.
         */
        @NotNull
        private final Map<DocumentType<?>, List<ProjectDocument<?>>> read = new HashMap<>();

        /**
         * The thread of the export, the only one that may read.
         */
        @NotNull
        private final Thread owner = Thread.currentThread();

        /**
         * Set when the export ended.
         */
        private volatile boolean closed;

        /**
         * Creates the view.
         *
         * @param projectId the project
         * @param user      the acting user
         * @param enabled   the modules enabled in the project
         */
        ExportDocuments(@NotNull final UUID projectId,
                        @NotNull final UserEntity user,
                        @NotNull final Set<ModuleId> enabled) {
            this.projectId = projectId;
            this.user = user;
            this.enabled = enabled;
        }

        /**
         * Returns the documents of one type, read on first use.
         *
         * @param <T>  the Java type of the content
         * @param type the document type
         * @return the documents ordered by name and then id; empty for a type of a module that is not enabled in the
         *         project or not installed
         */
        @NotNull
        @Override
        @SuppressWarnings("unchecked")
        public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
            Objects.requireNonNull(type, "type");
            if (!this.isOpen()) {
                throw new IllegalStateException("The documents of the export of project " + this.projectId + " were "
                        + "used " + (this.closed ? "after the export ended" : "from another thread than the export's")
                        + "; ask the format's context again instead of keeping it");
            }
            final List<ProjectDocument<?>> known = this.read.get(type);
            if (known != null) {
                return (List<ProjectDocument<T>>) (List<?>) known;
            }
            final List<ProjectDocument<T>> fresh = List.copyOf(this.readAll(type));
            this.read.put(type, List.copyOf(fresh));
            return fresh;
        }

        /**
         * Tells whether the view may be used: on the export's thread, before the export ended.
         *
         * @return {@code true} while the calling thread is the export's and the export runs
         */
        boolean isOpen() {
            return !this.closed && Thread.currentThread().equals(this.owner);
        }

        /**
         * Ends the view with the export.
         */
        void close() {
            this.closed = true;
        }

        /**
         * Reads every document of a type.
         *
         * @param <T>  the Java type of the content
         * @param type the document type
         * @return the documents ordered by name and then id
         */
        @NotNull
        private <T> List<ProjectDocument<T>> readAll(@NotNull final DocumentType<T> type) {
            if (!this.enabled.contains(type.module())) {
                return List.of();
            }
            final Optional<DocumentDefinition<T>> definition = ArchiveService.this.registry.find(type.module())
                    .map(InstalledModule::definition).flatMap(module -> module.document(type));
            if (definition.isEmpty()) {
                return List.of();
            }
            final List<ProjectDocument<T>> result = new ArrayList<>();
            for (final DocumentEntity stored : ArchiveService.this.documents.list(this.projectId, this.user)) {
                if (!stored.moduleId().equals(type.module().value()) || !stored.typeName().equals(type.name())) {
                    continue;
                }
                try {
                    final DocumentContent content = ArchiveService.this.documents.read(this.projectId, stored.id(),
                            this.user);
                    result.add(new ProjectDocument<>(type, stored.id().toString(), stored.name(),
                            decode(definition.get(), content.content())));
                } catch (final ApiException | IllegalStateException exception) {
                    LOG.warn("Export of project {}: the document {} of type {} cannot be read and is left out of the "
                            + "project view: {}", this.projectId, stored.id(), type.id(), exception.getMessage());
                }
            }
            result.sort(Comparator.comparing((ProjectDocument<T> document) -> document.name())
                    .thenComparing(ProjectDocument::id));
            return result;
        }
    }

    /**
     * Names the folders a version 1 archive's documents are put into after the installed modules: a folder per module
     * named by its display name, and a subfolder per type named by the type's display name where the module has
     * several types. A name that is not a valid folder name, or a module that is not installed, falls back to the id.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class InstalledArrangement implements ArchiveManifestData.Arrangement {

        /**
         * Creates the arrangement.
         */
        InstalledArrangement() {
            // Reads the registry on every call.
        }

        /**
         * Returns the folder name of a module.
         *
         * @param module the module id
         * @return its display name, or its id
         */
        @NotNull
        @Override
        public String moduleFolder(@NotNull final String module) {
            final String name = this.definition(module).map(ModuleDefinition::displayName).orElse(module);
            return EntryNames.problem(name) == null ? name : module;
        }

        /**
         * Returns the subfolder name of a document type.
         *
         * @param module the module id
         * @param type   the document type name
         * @return the type's display name, or its name; empty if the module has one type or is not installed
         */
        @NotNull
        @Override
        public Optional<String> typeFolder(@NotNull final String module, @NotNull final String type) {
            final Optional<ModuleDefinition> definition = this.definition(module);
            if (definition.isEmpty() || definition.get().documents().size() < 2) {
                return Optional.empty();
            }
            final String name = definition.get().documents().stream().filter(document -> document.type().name()
                    .equals(type)).findFirst().flatMap(DocumentDefinition::displayName).map(LocalizedText::text)
                    .orElse(type);
            return Optional.of(EntryNames.problem(name) == null ? name : type);
        }

        /**
         * Returns the definition of an installed module.
         *
         * @param module the module id
         * @return the definition, empty if the id is invalid or the module is not installed
         */
        @NotNull
        private Optional<ModuleDefinition> definition(@NotNull final String module) {
            if (!ModuleId.isValid(module)) {
                return Optional.empty();
            }
            return ArchiveService.this.registry.find(ModuleId.of(module)).map(InstalledModule::definition);
        }
    }

    /**
     * A document and what its formats wrote, during an export.
     *
     * @param document the document as read
     * @param outputs  what each format wrote, in the order the formats are chosen, without the formats that failed;
     *                 empty for Parison's data only
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Written(@NotNull DocumentEntity document, @NotNull List<Output> outputs) {
    }

    /**
     * What one format wrote for a document, during an export.
     *
     * @param option  the format
     * @param paths   the paths of the files it wrote, matching its shape, in its order; their bytes are in the
     *                export's spill; empty for a format left out
     * @param written whether its files go into the archive; {@code false} for a format left out
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Output(@NotNull ExportFormats.Option option, @NotNull List<String> paths, boolean written) {
    }

    /**
     * The revisions of the project's files and their bytes, as the formats of an export read them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class StoredRevisions implements ExportPlaces.Revisions {

        /**
         * Creates the reader.
         */
        StoredRevisions() {
        }

        /**
         * Finds a revision of a file.
         *
         * @param fileId the file
         * @param number the revision's number
         * @return the revision, or empty
         */
        @NotNull
        @Override
        public Optional<AssetStore.Revision> revision(@NotNull final UUID fileId, final int number) {
            return ArchiveService.this.keptFiles.revisionOf(fileId, number);
        }

        /**
         * Opens the bytes of a revision.
         *
         * @param revision the revision
         * @return the bytes
         * @throws IOException if the stored bytes cannot be opened
         */
        @NotNull
        @Override
        public InputStream open(@NotNull final AssetStore.Revision revision) throws IOException {
            return ArchiveService.this.keptFiles.open(revision);
        }
    }

    /**
     * The documents a contributed format may read: those of some modules' types only.
     *
     * <p>A class rather than a record, so the view offers no accessor to the project's whole documents.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class OwnDocuments implements ProjectDocuments {

        /**
         * The project's documents.
         */
        @NotNull
        private final ProjectDocuments all;

        /**
         * The modules whose types the format reads.
         */
        @NotNull
        private final Set<ModuleId> modules;

        /**
         * Creates the view.
         *
         * @param all     the project's documents
         * @param modules the modules whose types it reads
         */
        OwnDocuments(@NotNull final ProjectDocuments all, @NotNull final Set<ModuleId> modules) {
            this.all = all;
            this.modules = Set.copyOf(modules);
        }

        /**
         * Lists the documents of a type of one of the modules, and nothing for any other type.
         *
         * @param <T>  the content type
         * @param type the document type
         * @return the documents, or an empty list
         */
        @NotNull
        @Override
        public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
            Objects.requireNonNull(type, "type");
            return this.modules.contains(type.module()) ? this.all.documents(type) : List.of();
        }
    }

    /**
     * A file an import stored.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param archived  the file's id in the archive
     * @param id        its new id
     * @param revisions the new number of each revision the archive brought, by its number in the archive
     * @param names     the names of its folders and of the file in the new project, from the top
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record KeptFile(@NotNull String archived,
                    @NotNull UUID id,
                    @NotNull Map<Integer, Integer> revisions,
                    @NotNull List<String> names) {

        /**
         * Copies the map and the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        KeptFile {
            Objects.requireNonNull(archived, "archived");
            Objects.requireNonNull(id, "id");
            revisions = Map.copyOf(revisions);
            names = List.copyOf(names);
        }
    }

    /**
     * The result of an import.
     *
     * @param project   the new project
     * @param documents the number of imported documents
     * @param folders   the number of imported folders
     * @param notes     what the import changed or left out, one sentence each: names a number was added to, and
     *                  folder access it could not carry over
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Imported(@NotNull ProjectEntity project,
                           int documents,
                           int folders,
                           @NotNull @Unmodifiable List<ArchiveViews.Note> notes) {

        /**
         * Copies the notes.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Imported {
            Objects.requireNonNull(project, "project");
            notes = List.copyOf(notes);
        }
    }
}
