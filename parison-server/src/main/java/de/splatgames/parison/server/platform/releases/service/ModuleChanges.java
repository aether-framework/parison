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

package de.splatgames.parison.server.platform.releases.service;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.release.ChangeKind;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.release.ReleaseNotes;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DataVersionCount;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import de.splatgames.parison.server.platform.modules.dto.ModuleName;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.service.ModuleNames;
import de.splatgames.parison.server.platform.releases.dto.ReleaseViews;
import de.splatgames.parison.server.platform.releases.persistence.ReleaseStore;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tells the server's administrators what is installed and what changed: the changes of the last restart, every
 * module with its state and versions, the entries needing action until one of them marks each done, and the document
 * types whose stored documents an update left in an older data version.
 *
 * <p>Security entries are listed apart, whomever else they concern, so an administrator sees them even when nothing
 * has to be done.
 *
 * <p>The notes on converted data are derived, not declared: from the data version each module declares for its
 * document types, the one recorded before the last update, and the data versions the stored documents carry. A module
 * author cannot forget them.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ModuleChanges {

    /**
     * The owners the server runs.
     */
    @NotNull
    private final ReleaseOwners owners;

    /**
     * The installed modules, failed ones included.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The recorded versions and the changes of the current start.
     */
    @NotNull
    private final InstalledVersions versions;

    /**
     * Stores the entries marked done.
     */
    @NotNull
    private final ReleaseStore store;

    /**
     * Counts stored documents by data version.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * The names of every module the server has loaded.
     */
    @NotNull
    private final ModuleNames names;

    /**
     * Names the administrators who marked entries done.
     */
    @NotNull
    private final UserRepository users;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param owners    the owners the server runs
     * @param registry  the installed modules
     * @param versions  the recorded versions and the changes of the current start
     * @param store     stores the entries marked done
     * @param documents counts stored documents by data version
     * @param names     the names of every module the server has loaded
     * @param users     names the administrators who marked entries done
     * @param clock     the source of timestamps
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleChanges(@NotNull final ReleaseOwners owners,
                         @NotNull final ModuleRegistry registry,
                         @NotNull final InstalledVersions versions,
                         @NotNull final ReleaseStore store,
                         @NotNull final DocumentRepository documents,
                         @NotNull final ModuleNames names,
                         @NotNull final UserRepository users,
                         @NotNull final Clock clock) {
        this.owners = Objects.requireNonNull(owners, "owners");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.versions = Objects.requireNonNull(versions, "versions");
        this.store = Objects.requireNonNull(store, "store");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.names = Objects.requireNonNull(names, "names");
        this.users = Objects.requireNonNull(users, "users");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns what is installed and what changed.
     *
     * @param actor the acting user, a server administrator
     * @return the administrators' view
     * @throws ApiException with status 403 if the actor is no administrator
     */
    @NotNull
    @Transactional(readOnly = true)
    public ReleaseViews.ServerModules view(@NotNull final UserEntity actor) {
        requireAdministrator(actor);
        final Map<String, ReleaseStore.OwnerRow> rows = this.versions.rows();
        final Map<String, LocalizedText> known = this.knownNames();
        final List<ReleaseViews.Change> changes = this.versions.changes().stream().map(change ->
                new ReleaseViews.Change(change.owner(), ReleaseMapper.localized(known.getOrDefault(change.owner(),
                        LocalizedText.of(change.owner()))), change.from(), change.to(), change.kind().name()))
                .toList();
        return new ReleaseViews.ServerModules(this.versions.startedAt().orElse(null), changes,
                this.states(rows, known), this.actions(), this.security(), this.dataNotes(rows));
    }

    /**
     * Marks an entry needing action done, for every administrator.
     *
     * @param ownerId the owner
     * @param version the release version
     * @param entryId the entry id
     * @param actor   the acting user, a server administrator
     * @throws ApiException with status 403 if the actor is no administrator, 404 if the server runs no such owner or
     *                      it has no entry needing action of that id in that release
     */
    @Transactional
    public void markDone(@NotNull final String ownerId,
                         @NotNull final String version,
                         @NotNull final String entryId,
                         @NotNull final UserEntity actor) {
        requireAdministrator(actor);
        final ReleaseOwner owner = this.owners.find(ownerId).orElseThrow(() -> notFound(ownerId, version, entryId));
        final ReleaseDefinition release = owner.releases().stream()
                .filter(candidate -> candidate.version().toString().equals(version)).findFirst()
                .orElseThrow(() -> notFound(ownerId, version, entryId));
        final ReleaseEntry entry = release.entry(entryId).filter(candidate -> candidate.kind()
                == ChangeKind.ACTION_NEEDED).orElseThrow(() -> notFound(ownerId, version, entryId));
        this.store.markDone(owner.id(), version, entry.id(), actor.id(), this.clock.instant());
    }

    /**
     * Describes the state of every owner the server knows.
     *
     * @param rows  the recorded versions by owner
     * @param known the names of every owner
     * @return Parison first, then every module by id
     */
    @NotNull
    private List<ReleaseViews.OwnerState> states(@NotNull final Map<String, ReleaseStore.OwnerRow> rows,
                                                 @NotNull final Map<String, LocalizedText> known) {
        final List<ReleaseViews.OwnerState> states = new ArrayList<>();
        final Set<String> listed = new LinkedHashSet<>();
        final ReleaseOwner shell = this.owners.shell();
        final ReleaseStore.OwnerRow shellRow = rows.get(shell.id());
        states.add(new ReleaseViews.OwnerState(shell.id(), ReleaseMapper.localized(shell.name()), "ACTIVE",
                shell.version().toString(), shellRow == null ? null : shellRow.since(),
                shellRow == null ? null : shellRow.previousVersion(), List.of(), shell.notes().warnings(),
                untranslated(shell.notes())));
        listed.add(shell.id());
        final List<InstalledModule> modules = this.registry.modules().stream().filter(module -> module.manifest()
                != null).sorted(Comparator.comparing(module -> Objects.requireNonNull(module.manifest()).id().value()))
                .toList();
        for (final InstalledModule module : modules) {
            final ModuleManifest manifest = Objects.requireNonNull(module.manifest());
            final String id = manifest.id().value();
            if (!listed.add(id)) {
                continue;
            }
            final ReleaseStore.OwnerRow row = rows.get(id);
            final ModuleDefinition definition = module.definition();
            final boolean active = module.state() == InstalledModule.State.ACTIVE;
            states.add(new ReleaseViews.OwnerState(id, ReleaseMapper.localized(known.getOrDefault(id,
                    LocalizedText.of(manifest.displayName()))), active ? "ACTIVE" : "FAILED",
                    manifest.version().toString(), row == null ? null : row.since(),
                    row == null ? null : row.previousVersion(), module.problems(), module.warnings(),
                    definition == null ? List.of() : untranslated(definition.releaseNotes())));
        }
        rows.values().stream().filter(row -> !listed.contains(row.owner())).sorted(Comparator.comparing(
                ReleaseStore.OwnerRow::owner)).forEach(row -> states.add(new ReleaseViews.OwnerState(row.owner(),
                        ReleaseMapper.localized(known.getOrDefault(row.owner(), LocalizedText.of(row.owner()))),
                        "REMOVED", row.version(), row.since(), row.previousVersion(), List.of(), List.of(),
                        List.of())));
        return List.copyOf(states);
    }

    /**
     * Lists the texts of release notes that lack a translation, as the page names them.
     *
     * @param notes the release notes
     * @return the texts with the languages each lacks
     */
    @NotNull
    private static List<ReleaseViews.Untranslated> untranslated(@NotNull final ReleaseNotes notes) {
        return notes.untranslatedTexts().stream().map(missing -> new ReleaseViews.Untranslated(
                ReleaseMapper.localized(missing.text()), missing.languages())).toList();
    }

    /**
     * Reads a recorded version as the release it is, without a snapshot marker.
     *
     * @param text the version text
     * @return the version, or {@code null} if the text is no version
     */
    @Nullable
    private static SemanticVersion released(@NotNull final String text) {
        try {
            return ModuleApi.withoutSnapshot(SemanticVersion.parse(text));
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Lists every entry needing action of the installed releases from the first version this server ran of each
     * owner on; an older release's actions were never this server's to take.
     *
     * @return open entries first, then the done ones; within each, the owners in catalog order, newest release first
     */
    @NotNull
    private List<ReleaseViews.Action> actions() {
        final Map<String, ReleaseStore.DoneRow> done = new LinkedHashMap<>();
        this.store.done().forEach(row -> done.put(key(row.owner(), row.version(), row.entry()), row));
        final List<ReleaseViews.Action> open = new ArrayList<>();
        final List<ReleaseViews.Action> closed = new ArrayList<>();
        final Map<String, String> first = this.store.firstVersions();
        for (final ReleaseOwner owner : this.owners.all()) {
            final SemanticVersion since = first.containsKey(owner.id()) ? released(first.get(owner.id())) : null;
            for (final ReleaseDefinition release : owner.releases()) {
                if (since != null && release.version().compareTo(since) < 0) {
                    // Older than the first version this server ran: nothing of it was ever this server's to act on.
                    continue;
                }
                for (final ReleaseEntry entry : release.all()) {
                    if (entry.kind() != ChangeKind.ACTION_NEEDED) {
                        continue;
                    }
                    final ReleaseStore.DoneRow row = done.get(key(owner.id(), release.version().toString(),
                            entry.id()));
                    final ReleaseViews.Action action = new ReleaseViews.Action(owner.id(),
                            ReleaseMapper.localized(owner.name()), release.version().toString(),
                            ReleaseMapper.entry(owner, entry, null), row == null ? null
                            : new ReleaseViews.Done(this.reference(row.doneBy()), row.doneAt()));
                    (row == null ? open : closed).add(action);
                }
            }
        }
        open.addAll(closed);
        return List.copyOf(open);
    }

    /**
     * Lists every security entry of the installed releases.
     *
     * @return the entries, the owners in catalog order, newest release first
     */
    @NotNull
    private List<ReleaseViews.NewsEntry> security() {
        final List<ReleaseViews.NewsEntry> security = new ArrayList<>();
        for (final ReleaseOwner owner : this.owners.all()) {
            for (final ReleaseDefinition release : owner.releases()) {
                release.all().stream().filter(entry -> entry.kind() == ChangeKind.SECURITY).forEach(entry ->
                        security.add(new ReleaseViews.NewsEntry(owner.id(), ReleaseMapper.localized(owner.name()),
                                release.version().toString(), ReleaseMapper.entry(owner, entry, null))));
            }
        }
        return List.copyOf(security);
    }

    /**
     * Lists the document types whose documents are upgraded to a newer data version when opened.
     *
     * @param rows the recorded versions by owner
     * @return the notes, by module and type
     */
    @NotNull
    private List<ReleaseViews.DataNote> dataNotes(@NotNull final Map<String, ReleaseStore.OwnerRow> rows) {
        final Map<String, Long> below = new LinkedHashMap<>();
        final Map<String, Integer> current = new LinkedHashMap<>();
        for (final ReleaseOwner owner : this.owners.all()) {
            owner.dataVersions().forEach((type, version) -> current.put(key(owner.id(), type), version));
        }
        for (final DataVersionCount count : this.documents.countDataVersions()) {
            final Integer version = current.get(key(count.moduleId(), count.typeName()));
            if (version != null && count.dataVersion() < version) {
                below.merge(key(count.moduleId(), count.typeName()), count.documents(), Long::sum);
            }
        }
        final List<ReleaseViews.DataNote> notes = new ArrayList<>();
        for (final ReleaseOwner owner : this.owners.all()) {
            if (owner.shell()) {
                continue;
            }
            final ReleaseStore.OwnerRow row = rows.get(owner.id());
            final Map<String, Integer> previous = row == null || !row.version().equals(owner.version().toString())
                    ? Map.of() : InstalledVersions.read(row.previousDataVersions());
            final ModuleManifest manifest = this.registry.modules().stream()
                    .map(InstalledModule::manifest).filter(Objects::nonNull)
                    .filter(candidate -> candidate.id().value().equals(owner.id())).findFirst().orElse(null);
            for (final Map.Entry<String, Integer> type : owner.dataVersions().entrySet()) {
                final Integer before = previous.get(type.getKey());
                final boolean rose = before != null && before < type.getValue();
                final long toUpgrade = below.getOrDefault(key(owner.id(), type.getKey()), 0L);
                if (!rose && toUpgrade == 0) {
                    continue;
                }
                final ModuleInfo.Localized typeName = manifest == null ? null : manifest.documents().stream()
                        .filter(document -> document.name().equals(type.getKey())).findFirst()
                        .flatMap(ModuleManifest.Document::displayName).map(ReleaseMapper::localized).orElse(null);
                notes.add(new ReleaseViews.DataNote(owner.id(), ReleaseMapper.localized(owner.name()),
                        type.getKey(), typeName, rose ? before : null, type.getValue(), toUpgrade));
            }
        }
        return List.copyOf(notes);
    }

    /**
     * Returns the name of every owner the server knows: Parison, the modules it runs, and every module it ran.
     *
     * @return the names by owner id
     */
    @NotNull
    private Map<String, LocalizedText> knownNames() {
        final Map<String, LocalizedText> known = new LinkedHashMap<>();
        for (final ModuleName name : this.names.names()) {
            known.put(name.id(), LocalizedText.of(name.displayName(), name.displayNames()));
        }
        this.owners.all().forEach(owner -> known.put(owner.id(), owner.name()));
        return known;
    }

    /**
     * Names the administrator who marked an entry done.
     *
     * @param id the account id, or {@code null}
     * @return the reference, or {@code null} if the account is gone
     */
    @Nullable
    private AccountViews.UserReference reference(@Nullable final UUID id) {
        return id == null ? null : this.users.findById(id).map(user -> new AccountViews.UserReference(
                user.username(), user.displayName())).orElse(null);
    }

    /**
     * Refuses anyone but an active server administrator.
     *
     * @param actor the acting user
     * @throws ApiException with status 403 otherwise
     */
    private static void requireAdministrator(@NotNull final UserEntity actor) {
        if (!actor.active() || !actor.administrator()) {
            throw ApiException.forbidden("Only administrators see and manage the server's modules");
        }
    }

    /**
     * Joins parts to a key.
     *
     * @param parts the parts
     * @return the parts joined by a character no part contains
     */
    @NotNull
    private static String key(@NotNull final String... parts) {
        return String.join("\n", parts);
    }

    /**
     * Builds the answer for an entry needing action that does not exist.
     *
     * @param owner   the owner
     * @param version the release version
     * @param entry   the entry id
     * @return the exception
     */
    @NotNull
    private static ApiException notFound(@NotNull final String owner,
                                         @NotNull final String version,
                                         @NotNull final String entry) {
        return ApiException.notFound("The server runs no release " + version + " of " + owner + " with an entry "
                + entry + " that needs action");
    }
}
