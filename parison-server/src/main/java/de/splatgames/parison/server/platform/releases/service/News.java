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

import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.release.ReleaseAudience;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.profile.persistence.ProjectProfileEntity;
import de.splatgames.parison.server.identity.profile.persistence.ProjectProfileRepository;
import de.splatgames.parison.server.platform.releases.dto.ReleaseViews;
import de.splatgames.parison.server.platform.releases.persistence.ReleaseStore;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tells each person what changed in Parison and in the modules of a project, once, and only what concerns their work.
 *
 * <h2>Heard, and the silent baseline</h2>
 * The server keeps, per person and owner, a version up to which the person has heard everything, and above it each
 * entry they have heard, on every device alike. What a person hears in one project is recorded entry by entry, so
 * news that concerns them only in another project waits there; the version rises only once nothing up to it that
 * concerns the person in any of their projects is left unheard.
 *
 * <p>The first time the server reads a person's state for an owner and finds none, it records a baseline without
 * telling anything. A person whose account is newer than the version the server runs has no past to be told about:
 * the baseline is that version. A person who had an account before it came is told what it brought: the baseline is
 * the version it replaced, or, for an owner new on the server, the release before the running one. Completing a
 * project's onboarding, and being asked about a module turned on later, records the running version of those modules
 * for a person who has no state for them yet, because the onboarding was the person's introduction to them; a state
 * that exists is kept, since its news may concern the person elsewhere.
 *
 * <h2>What concerns a person in a project</h2>
 * Parison's own news and that of the modules turned on in the project count; a module turned off there drops out. Of
 * every release above the version the person heard up to, the highlights and entries count whose audience
 * {@linkplain ReleaseAudience#concerns(ReleaseAudience.Reader) concerns} the person: by the activities they chose in
 * the project (a person who never chose counts as doing every activity of the module), by the areas of those
 * activities and the document types the project holds, and by their role, a viewer hearing only what is for
 * everyone. The page of news opens for the highlights among them, at most five, Parison's first; a patch release has
 * no highlights, so it never opens the page.
 *
 * <p>The service is thread-safe; the database orders concurrent writes, and a baseline written twice keeps the first.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class News {

    /**
     * The most highlights on the page of news.
     */
    public static final int MAX_CARDS = 5;

    /**
     * The most owners one request marks seen.
     */
    public static final int MAX_SEEN = 100;

    /**
     * The version below every other, the baseline of an owner new on the server without an earlier release.
     */
    @NotNull
    private static final SemanticVersion NOTHING = SemanticVersion.parse("0.0.0");

    /**
     * The owners the server runs.
     */
    @NotNull
    private final ReleaseOwners owners;

    /**
     * Stores what people have heard.
     */
    @NotNull
    private final ReleaseStore store;

    /**
     * Checks project access and tells which modules a project has on.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Reads the activities people chose.
     */
    @NotNull
    private final ProjectProfileRepository profiles;

    /**
     * Tells which document types a project holds.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Leaves out document types the person sees no document of.
     */
    @NotNull
    private final FolderAccess folders;

    /**
     * Lists the projects a person is a member of.
     */
    @NotNull
    private final ProjectRepository memberships;

    /**
     * Tells since when each owner runs in its version.
     */
    @NotNull
    private final InstalledVersions versions;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param owners    the owners the server runs
     * @param store     stores what people have heard
     * @param projects  checks project access and tells which modules a project has on
     * @param profiles  reads the activities people chose
     * @param documents   tells which document types a project holds
     * @param memberships lists the projects a person is a member of
     * @param versions  tells since when each owner runs in its version
     * @param clock     the source of timestamps
     * @param folders   leaves out document types the person sees no document of
     * @throws NullPointerException if an argument is {@code null}
     */
    public News(@NotNull final ReleaseOwners owners,
                @NotNull final ReleaseStore store,
                @NotNull final ProjectService projects,
                @NotNull final ProjectProfileRepository profiles,
                @NotNull final DocumentRepository documents,
                @NotNull final ProjectRepository memberships,
                @NotNull final InstalledVersions versions,
                @NotNull final Clock clock,
                @NotNull final FolderAccess folders) {
        this.folders = Objects.requireNonNull(folders, "folders");
        this.owners = Objects.requireNonNull(owners, "owners");
        this.store = Objects.requireNonNull(store, "store");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.memberships = Objects.requireNonNull(memberships, "memberships");
        this.versions = Objects.requireNonNull(versions, "versions");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns what a person should hear about now in a project, and records the silent baseline for every owner they
     * have no state for.
     *
     * @param projectId the project the person is in
     * @param user      the person
     * @return the news
     * @throws ApiException with status 404 if the project does not exist or the person cannot reach it
     */
    @NotNull
    @Transactional
    public ReleaseViews.News news(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final List<ReleaseOwner> here = this.ordered(this.ownersIn(projectId));
        final Map<String, SemanticVersion> floors = this.floorsWithBaseline(user, here);
        final List<Item> unheard = this.unheard(projectId, user, here, floors, this.store.heard(user.id()));
        final List<ReleaseViews.NewsEntry> highlights = new ArrayList<>();
        final List<ReleaseViews.NewsEntry> entries = new ArrayList<>();
        final Set<String> withNews = new LinkedHashSet<>();
        for (final Item item : unheard) {
            withNews.add(item.owner().id());
            (item.entry().highlight() ? highlights : entries).add(new ReleaseViews.NewsEntry(item.owner().id(),
                    ReleaseMapper.localized(item.owner().name()), item.release().version().toString(),
                    ReleaseMapper.entry(item.owner(), item.entry(), null)));
        }
        final List<ReleaseViews.NewsOwner> owners = here.stream().filter(owner -> withNews.contains(owner.id()))
                .map(owner -> new ReleaseViews.NewsOwner(owner.id(), ReleaseMapper.localized(owner.name()),
                        floors.get(owner.id()).toString(), owner.installed().toString())).toList();
        final boolean showPage = this.store.showPage(user.id()).orElse(Boolean.TRUE);
        final List<ReleaseViews.NewsEntry> cards = highlights.subList(0, Math.min(MAX_CARDS, highlights.size()));
        return new ReleaseViews.News(showPage && !cards.isEmpty(), showPage, List.copyOf(cards),
                highlights.size() - cards.size(), List.copyOf(entries), owners);
    }

    /**
     * Returns the changelog of every owner, optionally marking what concerns the person in a project.
     *
     * @param projectId the project whose view of each entry to add, or {@code null} for none
     * @param user      the person
     * @return Parison first, then every active module by id
     * @throws ApiException with status 404 if a project is given that does not exist or the person cannot reach
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<ReleaseViews.Owner> changelog(@Nullable final UUID projectId, @NotNull final UserEntity user) {
        final List<ReleaseViews.Owner> result = new ArrayList<>();
        for (final ReleaseOwner owner : this.owners.all()) {
            result.add(this.changelog(owner, projectId, user));
        }
        return List.copyOf(result);
    }

    /**
     * Returns the changelog of one owner, optionally marking what concerns the person in a project.
     *
     * @param ownerId   {@code shell} or a module id
     * @param projectId the project whose view of each entry to add, or {@code null} for none
     * @param user      the person
     * @return the changelog
     * @throws ApiException with status 404 if no active module or Parison has the id, or a project is given that does
     *                      not exist or the person cannot reach
     */
    @NotNull
    @Transactional(readOnly = true)
    public ReleaseViews.Owner changelog(@NotNull final String ownerId,
                                        @Nullable final UUID projectId,
                                        @NotNull final UserEntity user) {
        final ReleaseOwner owner = this.owners.find(ownerId).orElseThrow(() -> ApiException.notFound("There is no "
                + "owner of releases " + ownerId + "; it is 'shell' or the id of an active module"));
        return this.changelog(owner, projectId, user);
    }

    /**
     * Records that a person has heard, in a project, the news of owners up to versions: every entry that concerns
     * them there, or only the highlights the page of news showed.
     *
     * <p>Each entry is recorded as heard by itself, so what concerns the person only in another project still waits
     * there. An owner's version rises once nothing up to it that concerns the person in any of their projects is left
     * unheard; it never goes down, so marking an older page seen never brings news back.
     *
     * @param body the project, the owners and versions, and whether only the page's highlights were heard
     * @param user the person
     * @throws ApiException with status 422 if the body names no project, no owners, more than {@value #MAX_SEEN}, an
     *                      owner the server does not run, or a version that is malformed or above the one it runs;
     *                      with status 404 if the project does not exist or the person cannot reach it
     */
    @Transactional
    public void markSeen(@NotNull final ReleaseViews.MarkSeen body, @NotNull final UserEntity user) {
        final UUID projectId = body.project();
        if (projectId == null) {
            throw ApiException.invalid("Name the project the news was heard in as project");
        }
        final List<ReleaseViews.Seen> list = body.owners();
        if (list == null || list.isEmpty() || list.size() > MAX_SEEN) {
            throw ApiException.invalid("Name 1 to " + MAX_SEEN + " owners in owners");
        }
        final Map<String, SemanticVersion> wanted = new LinkedHashMap<>();
        for (final ReleaseViews.Seen seen : list) {
            if (seen == null || seen.owner() == null || seen.version() == null) {
                throw ApiException.invalid("Every owner needs owner and version");
            }
            final ReleaseOwner owner = this.owners.find(seen.owner()).orElseThrow(() -> ApiException.invalid(
                    "The server runs no owner " + seen.owner()));
            final SemanticVersion version;
            try {
                version = SemanticVersion.parse(seen.version());
            } catch (final IllegalArgumentException exception) {
                throw ApiException.invalid("The version " + seen.version() + " of " + seen.owner()
                        + " is not a semantic version");
            }
            if (version.compareTo(owner.installed()) > 0) {
                throw ApiException.invalid("The version " + version + " of " + owner.id() + " is above the version "
                        + owner.installed() + " the server runs");
            }
            wanted.merge(owner.id(), version, (first, second) -> first.compareTo(second) >= 0 ? first : second);
        }
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final List<ReleaseOwner> here = this.ordered(this.ownersIn(projectId));
        final Map<String, SemanticVersion> floors = this.floorsWithBaseline(user, here);
        final Set<ReleaseStore.Heard> heard = new LinkedHashSet<>(this.store.heard(user.id()));
        List<Item> items = this.unheard(projectId, user, here, floors, heard);
        if (Boolean.TRUE.equals(body.highlights())) {
            final List<Item> highlights = items.stream().filter(item -> item.entry().highlight()).toList();
            items = highlights.subList(0, Math.min(MAX_CARDS, highlights.size()));
        }
        final Instant now = this.clock.instant();
        for (final Item item : items) {
            final SemanticVersion upTo = wanted.get(item.owner().id());
            if (upTo != null && item.release().version().compareTo(upTo) <= 0) {
                this.store.insertHeard(user.id(), item.key(), now);
                heard.add(item.key());
            }
        }
        for (final ReleaseOwner owner : here) {
            final SemanticVersion floor = floors.get(owner.id());
            if (wanted.containsKey(owner.id()) && floor != null) {
                this.advance(user, owner, floor, heard, now);
            }
        }
    }

    /**
     * Records that a person was introduced to modules, by onboarding, so their news so far is no news to them.
     *
     * <p>Only an owner the person has no state for is recorded, at the version the server runs; a state that exists
     * is kept, because the news it has not reached yet may concern the person in another project.
     *
     * @param user    the person
     * @param modules the module ids; ids the server does not run are passed over
     */
    @Transactional
    public void introduce(@NotNull final UUID user, @NotNull final Collection<String> modules) {
        final Instant now = this.clock.instant();
        for (final String module : modules) {
            this.owners.find(module).filter(owner -> !owner.shell()).ifPresent(owner -> this.store.insertSeen(user,
                    owner.id(), owner.installed().toString(), now));
        }
    }

    /**
     * Returns a person's switch for the page of news.
     *
     * @param user the person
     * @return the switch; on unless they turned it off
     */
    @NotNull
    @Transactional(readOnly = true)
    public ReleaseViews.Setting setting(@NotNull final UserEntity user) {
        return new ReleaseViews.Setting(this.store.showPage(user.id()).orElse(Boolean.TRUE));
    }

    /**
     * Changes a person's switch for the page of news.
     *
     * @param body the switch
     * @param user the person
     * @return the switch after the change
     * @throws ApiException with status 422 if the switch is missing
     */
    @NotNull
    @Transactional
    public ReleaseViews.Setting changeSetting(@NotNull final ReleaseViews.Setting body,
                                              @NotNull final UserEntity user) {
        final Boolean show = body.showPage();
        if (show == null) {
            throw ApiException.invalid("showPage is required");
        }
        this.store.showPage(user.id(), show, this.clock.instant());
        return new ReleaseViews.Setting(show);
    }

    /**
     * Raises the version up to which a person heard an owner as far as nothing that concerns them in any of their
     * projects is left unheard, never lowering it.
     *
     * @param user  the person
     * @param owner the owner
     * @param floor the version recorded now
     * @param heard the entries above it the person has heard
     * @param now   when
     */
    private void advance(@NotNull final UserEntity user,
                         @NotNull final ReleaseOwner owner,
                         @NotNull final SemanticVersion floor,
                         @NotNull final Set<ReleaseStore.Heard> heard,
                         @NotNull final Instant now) {
        final List<Predicate<ReleaseEntry>> readers = new ArrayList<>();
        for (final ProjectEntity project : this.memberships.findByMember(user.id())) {
            if (owner.shell() || this.projects.uses(project.id(), owner.id())) {
                readers.add(this.concerns(owner, project.id(), this.chosen(project.id(), user),
                        this.viewer(project.id(), user), user));
            }
        }
        final List<ReleaseDefinition> ascending = new ArrayList<>(unseen(owner, floor));
        ascending.sort(Comparator.comparing(ReleaseDefinition::version));
        SemanticVersion reached = floor;
        for (final ReleaseDefinition release : ascending) {
            final boolean clear = release.all().stream().allMatch(entry -> heard.contains(
                    new ReleaseStore.Heard(owner.id(), release.version().toString(), entry.id()))
                    || readers.stream().noneMatch(reader -> reader.test(entry)));
            if (!clear) {
                break;
            }
            reached = release.version();
        }
        if (reached.compareTo(floor) > 0) {
            this.store.updateSeen(user.id(), owner.id(), reached.toString(), now);
        }
    }

    /**
     * Lists the entries that concern a person in a project and that they have not heard, owner by owner in the order
     * given, each owner's newest release first.
     *
     * @param projectId the project
     * @param user      the person
     * @param here      the owners on in the project, in the order of the page
     * @param floors    the version each owner was heard up to
     * @param heard     the entries above those versions the person has heard
     * @return the entries
     */
    @NotNull
    @Unmodifiable
    private List<Item> unheard(@NotNull final UUID projectId,
                               @NotNull final UserEntity user,
                               @NotNull final List<ReleaseOwner> here,
                               @NotNull final Map<String, SemanticVersion> floors,
                               @NotNull final Set<ReleaseStore.Heard> heard) {
        final boolean viewer = this.viewer(projectId, user);
        final List<String> chosen = this.chosen(projectId, user);
        final List<Item> items = new ArrayList<>();
        for (final ReleaseOwner owner : here) {
            final Predicate<ReleaseEntry> concerns = this.concerns(owner, projectId, chosen, viewer, user);
            for (final ReleaseDefinition release : unseen(owner, floors.get(owner.id()))) {
                for (final ReleaseEntry entry : release.all()) {
                    final Item item = new Item(owner, release, entry);
                    if (concerns.test(entry) && !heard.contains(item.key())) {
                        items.add(item);
                    }
                }
            }
        }
        return List.copyOf(items);
    }

    /**
     * Tells whether a person works below the editors of a project: a viewer or commenter, who neither edits nor takes
     * part in the activities the news names.
     *
     * @param projectId the project
     * @param user      the person
     * @return whether their role there is below {@code EDITOR}, or they have none
     */
    private boolean viewer(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        return !this.projects.roleOf(projectId, user).orElse(ProjectRole.VIEWER).includes(ProjectRole.EDITOR);
    }

    /**
     * Returns the changelog of one owner.
     *
     * @param owner     the owner
     * @param projectId the project whose view of each entry to add, or {@code null}
     * @param user      the person
     * @return the changelog
     */
    @NotNull
    private ReleaseViews.Owner changelog(@NotNull final ReleaseOwner owner,
                                         @Nullable final UUID projectId,
                                         @NotNull final UserEntity user) {
        Predicate<ReleaseEntry> concerns = null;
        if (projectId != null) {
            this.projects.require(projectId, user, ProjectRole.VIEWER);
            final boolean on = owner.shell() || this.projects.uses(projectId, owner.id());
            final Predicate<ReleaseEntry> audience = this.concerns(owner, projectId, this.chosen(projectId, user),
                    this.viewer(projectId, user), user);
            concerns = entry -> on && audience.test(entry);
        }
        final ReleaseStore.OwnerRow row = this.versions.rows().get(owner.id());
        final Predicate<ReleaseEntry> filter = concerns;
        return new ReleaseViews.Owner(owner.id(), ReleaseMapper.localized(owner.name()), owner.version().toString(),
                row == null || !row.version().equals(owner.version().toString()) ? null : row.previousVersion(),
                row == null ? null : row.since(), owner.releases().stream()
                        .map(release -> ReleaseMapper.release(owner, release, filter)).toList(),
                ReleaseMapper.areas(owner));
    }

    /**
     * Returns the owners whose news counts in a project: Parison and the modules turned on there.
     *
     * @param projectId the project
     * @return the owners in the catalog's order
     */
    @NotNull
    private List<ReleaseOwner> ownersIn(@NotNull final UUID projectId) {
        return this.owners.all().stream().filter(owner -> owner.shell() || this.projects.uses(projectId,
                owner.id())).toList();
    }

    /**
     * Orders owners for the page: Parison first, then the module updated most recently, then by id.
     *
     * @param owners the owners
     * @return the ordered owners
     */
    @NotNull
    private List<ReleaseOwner> ordered(@NotNull final List<ReleaseOwner> owners) {
        final Map<String, ReleaseStore.OwnerRow> rows = this.versions.rows();
        return owners.stream().sorted(Comparator.comparing((ReleaseOwner owner) -> !owner.shell())
                .thenComparing(owner -> rows.containsKey(owner.id()) ? rows.get(owner.id()).since() : Instant.MIN,
                        Comparator.reverseOrder())
                .thenComparing(ReleaseOwner::id)).toList();
    }

    /**
     * Returns the versions a person heard each owner up to, recording the baseline for each owner without a record.
     *
     * @param user   the person
     * @param owners the owners
     * @return the version heard up to by owner id
     */
    @NotNull
    private Map<String, SemanticVersion> floorsWithBaseline(@NotNull final UserEntity user,
                                                            @NotNull final List<ReleaseOwner> owners) {
        final Map<String, String> recorded = this.store.seen(user.id());
        final Instant now = this.clock.instant();
        final Map<String, SemanticVersion> seen = new LinkedHashMap<>();
        for (final ReleaseOwner owner : owners) {
            String text = recorded.get(owner.id());
            if (text == null) {
                final SemanticVersion baseline = this.baseline(user, owner);
                if (this.store.insertSeen(user.id(), owner.id(), baseline.toString(), now)) {
                    seen.put(owner.id(), baseline);
                    continue;
                }
                text = Objects.requireNonNullElse(this.store.seen(user.id()).get(owner.id()), baseline.toString());
            }
            final SemanticVersion parsed = parsedOrNull(text);
            seen.put(owner.id(), parsed == null ? owner.installed() : parsed);
        }
        return seen;
    }

    /**
     * Returns the silent baseline of a person for an owner: the running version for a person whose account is newer
     * than it, otherwise the version it replaced, or for an owner new on the server the release before the running
     * one.
     *
     * @param user  the person
     * @param owner the owner
     * @return the version the person is taken to have heard up to
     */
    @NotNull
    private SemanticVersion baseline(@NotNull final UserEntity user, @NotNull final ReleaseOwner owner) {
        final ReleaseStore.OwnerRow row = this.versions.rows().get(owner.id());
        if (row == null || !user.createdAt().isBefore(row.since())) {
            return owner.installed();
        }
        final SemanticVersion previous = row.previousVersion() == null ? null : parsedOrNull(row.previousVersion());
        if (previous != null) {
            final SemanticVersion released = ModuleApi.withoutSnapshot(previous);
            if (released.compareTo(owner.installed()) < 0) {
                return released;
            }
        }
        return owner.releases().stream().map(ReleaseDefinition::version)
                .filter(version -> version.compareTo(owner.installed()) < 0)
                .max(Comparator.naturalOrder()).orElse(NOTHING);
    }

    /**
     * Returns the activities a person chose in a project.
     *
     * @param projectId the project
     * @param user      the person
     * @return the activities as {@code <module>:<activity>}, or {@code null} if the person never chose
     */
    @Nullable
    private List<String> chosen(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        final ProjectProfileEntity profile = this.profiles.findByProjectIdAndUserId(projectId, user.id())
                .orElse(null);
        return profile == null ? null : JsonText.readStrings(profile.activities());
    }

    /**
     * Builds the audience rule for one owner and one person in a project.
     *
     * @param owner     the owner
     * @param projectId the project
     * @param chosen    the person's activities, or {@code null} if they never chose
     * @param viewer    whether the person only reads the project
     * @param user      the person; only document types they see documents of count as held by the project
     * @return whether an entry of the owner concerns the person
     */
    @NotNull
    private Predicate<ReleaseEntry> concerns(@NotNull final ReleaseOwner owner,
                                             @NotNull final UUID projectId,
                                             @Nullable final List<String> chosen,
                                             final boolean viewer,
                                             @NotNull final UserEntity user) {
        final Set<String> activities = new LinkedHashSet<>();
        if (chosen == null) {
            activities.addAll(owner.activities().keySet());
        } else {
            final String prefix = owner.id() + ":";
            chosen.stream().filter(activity -> activity.startsWith(prefix))
                    .map(activity -> activity.substring(prefix.length()))
                    .filter(owner.activities()::containsKey).forEach(activities::add);
        }
        final Set<String> types = new LinkedHashSet<>();
        activities.forEach(activity -> types.addAll(owner.activities().get(activity)));
        if (!owner.shell()) {
            final FolderLens lens = this.folders.lens(projectId, user);
            this.documents.findByProjectIdOrderByModuleIdAscTypeNameAscNameAsc(projectId).stream()
                    .filter(document -> document.moduleId().equals(owner.id())
                            && lens.seesDocument(document.folderId(), document.id()))
                    .map(DocumentEntity::typeName).forEach(types::add);
        }
        final ReleaseAudience.Reader reader = new ReleaseAudience.Reader(activities, types, viewer,
                !owner.activities().isEmpty());
        return entry -> entry.audience().concerns(reader);
    }

    /**
     * Returns the releases of an owner above a version, newest first.
     *
     * @param owner the owner
     * @param heard the version heard up to
     * @return the releases above it, at most the running version
     */
    @NotNull
    @Unmodifiable
    private static List<ReleaseDefinition> unseen(@NotNull final ReleaseOwner owner,
                                                  @NotNull final SemanticVersion heard) {
        return owner.releases().stream().filter(release -> release.version().compareTo(heard) > 0
                && release.version().compareTo(owner.installed()) <= 0).toList();
    }

    /**
     * Parses a stored version.
     *
     * @param text the text
     * @return the version, or {@code null} if the text is no semantic version
     */
    @Nullable
    private static SemanticVersion parsedOrNull(@NotNull final String text) {
        try {
            return SemanticVersion.parse(text);
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * An entry of a release of an owner.
     *
     * @param owner   the owner
     * @param release the release
     * @param entry   the entry
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Item(@NotNull ReleaseOwner owner, @NotNull ReleaseDefinition release, @NotNull ReleaseEntry entry) {

        /**
         * Returns the entry as the store records it heard.
         *
         * @return the key
         */
        @NotNull
        ReleaseStore.Heard key() {
            return new ReleaseStore.Heard(this.owner.id(), this.release.version().toString(), this.entry.id());
        }
    }
}
