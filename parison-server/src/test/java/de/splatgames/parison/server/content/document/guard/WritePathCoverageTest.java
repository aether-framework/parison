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

package de.splatgames.parison.server.content.document.guard;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.asset.service.AssetService;
import de.splatgames.parison.server.content.blob.service.media.MediaInfo;
import de.splatgames.parison.server.content.comment.dto.CommentViews;
import de.splatgames.parison.server.content.comment.persistence.CommentStore;
import de.splatgames.parison.server.content.comment.service.CommentService;
import de.splatgames.parison.server.content.document.guard.lingo.LingoModule;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.entry.service.EntryMoves;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.HistoryService;
import de.splatgames.parison.server.content.reference.dto.ReferenceViews;
import de.splatgames.parison.server.content.reference.service.ReferenceService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Finds every service method that reads or writes a module document and shows that each one refuses an actor whose
 * access leaves the document's module out.
 *
 * <p>The methods are found by reflection: every public method of the services below that acts for a person (it takes
 * a {@link UserEntity}). Each must have a probe here, or be listed among the methods that touch no module document,
 * with the reason. A new method without either fails {@link #everyMethodIsProbed()}, so no path is forgotten.
 *
 * <p>A probe runs as a translator who is an editor of the project. Reading probes run with a module rule
 * {@code NONE}: the document must read as absent, and the same call must not read as absent without the rule. Writing
 * probes run with a module rule {@code READ} (comments, which {@code READ} allows, with {@code NONE}): the call must
 * be refused, and afterwards nothing of the project has changed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WritePathCoverageTest extends LingoServer {

    /**
     * The services whose methods act for a person on documents and the folder tree.
     */
    private static final List<Class<?>> SERVICES = List.of(DocumentService.class, CommentService.class,
            HistoryService.class, ReferenceService.class, FolderService.class, EntryMoves.class);

    /**
     * The methods that act for a person but touch no module document, with the reason.
     */
    private static final Map<String, String> UNTOUCHED = Map.ofEntries(
            Map.entry("FolderService.tree(UUID,UserEntity)", "lists folders, no documents"),
            Map.entry("DocumentService.plannedOnes(UUID,List,UUID,UserEntity)", "names only documents of types held "
                    + "once, which this fixture has none of; the module rule refuses each one before it is named: "
                    + "ModuleEnablingApiTest.moduleRuleRefuses"),
            Map.entry("DocumentService.createOnesOf(UUID,List,UUID,UserEntity)", "creates only documents of types "
                    + "held once, which this fixture has none of; the module rule refuses each one before any is "
                    + "created: ModuleEnablingApiTest.moduleRuleRefuses"),
            Map.entry("DocumentService.measuredFor(List,UserEntity)",
                    "measures documents the caller has already read; finds no document of its own"),
            Map.entry("DocumentService.undoRefusal(DocumentEntity,JsonNode,Map,Set,UserEntity)",
                    "checks a document the caller has already read, stores nothing, and names only documents the "
                            + "person sees"),
            Map.entry("HistoryService.seen(UUID,List,Instant,UserEntity)",
                    "recounts changes of documents the caller has already listed; finds no document of its own"),
            Map.entry("FolderService.contents(UUID,UUID,UserEntity)", "counts a folder's entries, names none"),
            Map.entry("FolderService.lens(UUID,UserEntity)", "returns the folder lens itself"),
            Map.entry("FolderService.create(UUID,UUID,String,UserEntity)", "creates a folder"),
            Map.entry("FolderService.change(UUID,UUID,String,boolean,UUID,Long,UserEntity)",
                    "renames or moves a folder; its documents keep their module and stay where they are in it"),
            Map.entry("FolderService.undo(UUID,UUID,UserEntity)", "brings back what the same person deleted"),
            Map.entry("FolderService.undo(UUID,UUID,UserEntity,FolderLens)", "brings back what the same person "
                    + "deleted, and names only what the narrower lens sees"),
            Map.entry("FolderService.undoEntries(UUID,UUID,UserEntity)", "brings back what the same person deleted"),
            Map.entry("FolderService.deleteFile(UUID,UUID,long,boolean,UserEntity)", "deletes a file"),
            Map.entry("FolderService.accessOf(UUID,UUID,UserEntity)", "reads a folder's rules"),
            Map.entry("FolderService.setAccess(UUID,UUID,RestrictionRequest,RestrictionRequest,Long,UserEntity)",
                    "changes a folder's rules"),
            Map.entry("FolderService.limits(UUID,UserEntity)", "reads the project's path limits"),
            Map.entry("FolderService.setLimits(UUID,boolean,boolean,UserEntity)", "changes the path limits"),
            Map.entry("ReferenceService.usesOfFile(UUID,UUID,UserEntity)", "lists the documents that use a file, "
                    + "each through the same read check as ofDocument"),
            Map.entry("ReferenceService.uses(UUID,String,String,UserEntity)", "lists the documents that use a "
                    + "target, each through the same read check as ofDocument"),
            Map.entry("ReferenceService.unavailable(UUID,UserEntity)", "lists references to missing files, each "
                    + "through the same read check as ofDocument"));

    /**
     * The document service.
     */
    @Autowired
    private DocumentService documents;

    /**
     * The comment service.
     */
    @Autowired
    private CommentService comments;

    /**
     * The history service.
     */
    @Autowired
    private HistoryService history;

    /**
     * The reference service.
     */
    @Autowired
    private ReferenceService references;

    /**
     * The folder service.
     */
    @Autowired
    private FolderService folders;

    /**
     * Moves entries.
     */
    @Autowired
    private EntryMoves moves;

    /**
     * A table with an English and a Japanese text.
     */
    private DocumentEntity table;

    /**
     * A sheet with a Japanese line part.
     */
    private DocumentEntity sheet;

    /**
     * A folder that holds a table.
     */
    private UUID box;

    /**
     * A comment thread on the table.
     */
    private UUID thread;

    /**
     * A table whose exported path is beyond the limits, which the project lifted.
     */
    private UUID beyond;

    /**
     * An image the table shows.
     */
    private UUID image;

    /**
     * Stores files.
     */
    @Autowired
    private AssetService assets;

    /**
     * Creates the test class.
     */
    WritePathCoverageTest() {
        // JUnit instantiates it.
    }

    /**
     * Creates the project and its documents as the owner.
     */
    @BeforeEach
    void documents() {
        this.start();
        final UserEntity olga = this.olga();
        this.image = this.assets.upload(this.projectId, null, new AssetService.Incoming("image.png",
                () -> new ByteArrayInputStream(png())), olga).id();
        final DocumentEntity created = this.documents.create(this.projectId, LingoModule.ID.value(), "table", "Table",
                olga);
        this.table = this.documents.replace(this.projectId, created.id(), content(new LingoModule.Table("Greetings",
                table("Greetings", Map.of("en", "Hello", "ja", "こんにちは")).entries(),
                Optional.of(AssetRef.of(this.image)))), 1, created.version(), olga).document();
        final DocumentEntity sheet = this.documents.create(this.projectId, LingoModule.ID.value(), "sheet", "Sheet",
                olga);
        this.sheet = this.documents.saveParts(this.projectId, sheet.id(), save("lines/ja/1", 0, "一"),
                ContentChangeKind.EDIT, olga).document();
        this.box = this.folders.create(this.projectId, null, "Box", olga).id();
        // A table in the box, so deleting the box takes a document of the module.
        this.documents.create(this.projectId, LingoModule.ID.value(), "table", "Boxed", this.box, olga);
        this.folders.setLimits(this.projectId, true, true, olga);
        final UUID deep = this.folders.create(this.projectId, null, "F".repeat(100), olga).id();
        this.beyond = this.documents.create(this.projectId, LingoModule.ID.value(), "table", "B".repeat(100), deep,
                olga).id();
        this.thread = this.comments.create(this.projectId, this.table.id(), new CommentViews.NewThread("Check this",
                null, null), olga).id();
    }

    @Test
    @DisplayName("every method that acts for a person is probed, or listed with the reason it touches no document")
    void everyMethodIsProbed() {
        final Set<String> found = new TreeSet<>();
        for (final Class<?> service : SERVICES) {
            for (final Method method : service.getDeclaredMethods()) {
                if (Modifier.isPublic(method.getModifiers()) && !Modifier.isStatic(method.getModifiers())
                        && Arrays.asList(method.getParameterTypes()).contains(UserEntity.class)) {
                    found.add(signature(service, method));
                }
            }
        }
        final Set<String> known = new TreeSet<>(this.probes().keySet());
        known.addAll(UNTOUCHED.keySet());
        assertThat(found).as("methods without a probe; add one, or list the method with why it touches no module "
                + "document").isSubsetOf(known);
        assertThat(known).as("probes or listings of methods that no longer exist").isSubsetOf(found);
    }

    @Test
    @DisplayName("every read of a module document reads as absent to a person whose access leaves the module out")
    void readsHideTheModule() {
        final List<String> failures = new ArrayList<>();
        for (final Map.Entry<String, Probe> entry : this.probes().entrySet()) {
            if (entry.getValue().kind() != Kind.READ) {
                continue;
            }
            final Outcome open = run(entry.getValue(), this.aiko());
            if (open.hidden()) {
                failures.add(entry.getKey() + ": hidden even without a rule: " + open.text());
            }
        }
        this.module("NONE");
        for (final Map.Entry<String, Probe> entry : this.probes().entrySet()) {
            if (entry.getValue().kind() != Kind.READ) {
                continue;
            }
            final Outcome narrowed = run(entry.getValue(), this.aiko());
            if (!narrowed.hidden()) {
                failures.add(entry.getKey() + ": not hidden: " + narrowed.text());
            }
        }
        assertThat(failures).isEmpty();
    }

    @Test
    @DisplayName("every write of a module document is refused to a person whose access does not change the module, "
            + "and nothing changes")
    void writesAreRefused() {
        final String before = this.state();
        final List<String> failures = new ArrayList<>();
        for (final Kind kind : List.of(Kind.WRITE, Kind.COMMENT)) {
            this.module(kind == Kind.WRITE ? "READ" : "NONE");
            for (final Map.Entry<String, Probe> entry : this.probes().entrySet()) {
                if (entry.getValue().kind() != kind) {
                    continue;
                }
                final Outcome outcome = run(entry.getValue(), this.aiko());
                if (!(kind == Kind.WRITE ? outcome.refused() : outcome.hidden())) {
                    failures.add(entry.getKey() + ": not refused: " + outcome.text());
                }
            }
        }
        assertThat(failures).isEmpty();
        assertThat(this.state()).as("nothing of the project changed").isEqualTo(before);
    }

    @Test
    @DisplayName("deleting a folder but keeping its contents moves its documents, so it needs change rights for "
            + "each one; refused, nothing moves")
    void keepingDeleteChecksEveryDocument() {
        final String before = this.state();
        this.module("READ");
        final Outcome outcome = run(Probe.write(user -> this.folders.delete(this.projectId, this.box, "KEEP",
                this.boxVersion(), user)), this.aiko());
        assertThat(outcome.refused()).as(outcome.text()).isTrue();
        assertThat(this.state()).as("nothing moved").isEqualTo(before);
        assertThat(this.boxVersion()).as("the folder is still there").isNotNegative();
    }

    /**
     * Describes what the project holds: every document with its version, the sheet's parts and the table's comments.
     *
     * @return the description
     */
    @NotNull
    private String state() {
        final UserEntity olga = this.olga();
        return this.documents.list(this.projectId, olga).stream().map(document -> document.id() + "@"
                + document.version() + "/" + document.folderId() + "/" + document.name())
                .collect(Collectors.joining(","))
                + "|" + this.documents.partIndex(this.projectId, this.sheet.id(), null, null, olga).parts().stream()
                .map(part -> part.key() + "@" + part.revision()).collect(Collectors.joining(","))
                + "|" + this.comments.list(this.projectId, this.table.id(), "all", olga);
    }

    /**
     * Returns the probes, by the signature of the method each one calls.
     *
     * @return the probes
     */
    @NotNull
    private Map<String, Probe> probes() {
        final UUID p = this.projectId;
        final UUID t = this.table.id();
        final UUID s = this.sheet.id();
        final long tv = this.table.version();
        final long sv = this.sheet.version();
        final JsonNode english = content(table("Greetings", Map.of("en", "Hi", "ja", "こんにちは")));
        final Map<String, Probe> probes = new LinkedHashMap<>();
        // Reading documents.
        probes.put("DocumentService.list(UUID,UserEntity)", Probe.listing(user -> this.documents.list(p, user)
                .stream().map(DocumentEntity::id).toList(), t));
        probes.put("DocumentService.read(UUID,UUID,UserEntity)", Probe.read(user -> this.documents.read(p, t, user)));
        probes.put("DocumentService.read(UUID,UUID,UserEntity,boolean)", Probe.read(user -> this.documents.read(p, s,
                user, true)));
        probes.put("DocumentService.readAllRows(UUID,UUID,UserEntity,boolean)", Probe.read(user ->
                this.documents.readAllRows(p, t, user, true)));
        probes.put("DocumentService.hiddenPlaces(UUID,UUID,UserEntity)", Probe.read(user ->
                this.documents.hiddenPlaces(p, t, user)));
        probes.put("DocumentService.rowSight(UUID,UUID,UserEntity)", Probe.read(user ->
                this.documents.rowSight(p, t, user)));
        probes.put("DocumentService.migrate(UUID,UUID,JsonNode,Integer,UserEntity)", Probe.read(user ->
                this.documents.migrate(p, t, english, 1, user)));
        probes.put("DocumentService.partIndex(UUID,UUID,String,Integer,UserEntity)", Probe.read(user ->
                this.documents.partIndex(p, s, null, null, user)));
        probes.put("DocumentService.readParts(UUID,UUID,List,boolean,UserEntity)", Probe.read(user ->
                this.documents.readParts(p, s, List.of("lines/ja/1"), false, user)));
        probes.put("DocumentService.searchObjects(UUID,UUID,String,String,List,Integer,UserEntity)", Probe.read(
                user -> this.documents.searchObjects(p, s, "lines", "一", null, null, user)));
        probes.put("DocumentService.layerUses(UUID,UUID,String,List,UserEntity)", Probe.read(user ->
                this.documents.layerUses(p, s, "lines", List.of("ja"), user)));
        probes.put("HistoryService.revisions(UUID,UUID,String,UUID,Integer,String,Instant,Instant,UserEntity)",
                Probe.read(user -> this.history.revisions(p, t, null, null, null, null, null, null, user)));
        probes.put("HistoryService.revisions(UUID,UUID,String,UUID,Integer,String,UUID,Instant,Instant,UserEntity)",
                Probe.read(user -> this.history.revisions(p, t, null, null, null, null, null, null, null, user)));
        probes.put("HistoryService.strokes(UUID,UUID,UUID,Integer,UserEntity)", Probe.read(user ->
                this.history.strokes(p, s, null, null, user)));
        probes.put("HistoryService.strokes(UUID,UUID,UUID,UUID,Integer,UserEntity)", Probe.read(user ->
                this.history.strokes(p, s, null, null, null, user)));
        probes.put("HistoryService.strokeCells(UUID,UUID,UUID,UserEntity)", Probe.read(user ->
                this.history.strokeCells(p, s, UUID.randomUUID(), user)));
        probes.put("HistoryService.latest(UUID,UUID,String,UserEntity)", Probe.read(user ->
                this.history.latest(p, t, null, user)));
        probes.put("ReferenceService.ofDocument(UUID,UUID,UserEntity)", Probe.read(user ->
                this.references.ofDocument(p, t, user)));
        probes.put("ReferenceService.usedBy(FolderLens,UserEntity,Collection)", Probe.listing(user ->
                this.references.usedBy(this.folders.lens(p, user), user, List.of(this.image)).getOrDefault(this.image,
                        List.of()), t));
        probes.put("ReferenceService.sizeChange(FolderLens,UserEntity,UUID,MediaInfo,MediaInfo)", Probe.listing(user ->
                Objects.requireNonNull(this.references.sizeChange(this.folders.lens(p, user), user, this.image,
                        MediaInfo.image("image/png", 1, 1, 1), MediaInfo.image("image/png", 2, 2, 1))).documents()
                        .stream().map(ReferenceViews.User::id).toList(), t));
        probes.put("ReferenceService.requireDeletable(FolderLens,UserEntity,Collection,Collection,boolean)",
                Probe.listing(user -> this.inUse(p, user), t));
        probes.put("CommentService.list(UUID,UUID,String,UserEntity)", Probe.read(user ->
                this.comments.list(p, t, "all", user)));
        probes.put("CommentService.thread(UUID,UUID,UUID,UserEntity)", Probe.read(user ->
                this.comments.thread(p, t, this.thread, user)));
        probes.put("CommentService.counts(UUID,UserEntity)", Probe.listing(user ->
                this.comments.counts(p, user).stream().map(CommentStore.Count::documentId).toList(), t));
        probes.put("FolderService.violations(UUID,UserEntity)", Probe.listing(user -> this.folders.violations(p,
                user).stream().map(FolderViews.Violation::id).toList(), this.beyond));
        // Writing documents.
        probes.put("DocumentService.create(UUID,String,String,String,UserEntity)", Probe.write(user ->
                this.documents.create(p, LingoModule.ID.value(), "table", "New", user)));
        probes.put("DocumentService.create(UUID,String,String,String,UUID,UserEntity)", Probe.write(user ->
                this.documents.create(p, LingoModule.ID.value(), "table", "New", this.box, user)));
        probes.put("DocumentService.createWithContent(UUID,String,String,String,int,JsonNode,UserEntity)",
                Probe.write(user -> this.documents.createWithContent(p, LingoModule.ID.value(), "table", "New", 1,
                        english, user)));
        probes.put("DocumentService.createWithContent(UUID,UUID,UUID,String,String,String,int,JsonNode,UserEntity)",
                Probe.write(user -> this.documents.createWithContent(p, null, null, LingoModule.ID.value(), "table",
                        "New", 1, english, user)));
        probes.put("DocumentService.createWithContent(UUID,UUID,UUID,String,String,String,int,JsonNode,Map,Consumer,"
                + "UserEntity)", Probe.write(user -> this.documents.createWithContent(p, null, null,
                LingoModule.ID.value(), "table", "New", 1, english, Map.of(), lost -> { }, user)));
        probes.put("DocumentService.createWithContent(UUID,UUID,UUID,String,String,String,int,JsonNode,Map,Map,Map,"
                + "Consumer,UserEntity)", Probe.write(user -> this.documents.createWithContent(p, null, null,
                LingoModule.ID.value(), "table", "New", 1, english, Map.of(), Map.of(), Map.of(), lost -> { }, user)));
        probes.put("DocumentService.createOnce(UUID,UUID,UUID,String,String,String,JsonNode,UserEntity)",
                Probe.write(user -> {
                    this.documents.createOnce(p, UUID.randomUUID(), null, LingoModule.ID.value(), "table", "New",
                            english, user);
                    return null;
                }));
        probes.put("DocumentService.replace(UUID,UUID,JsonNode,Integer,Long,UserEntity)", Probe.write(user ->
                this.documents.replace(p, t, english, 1, tv, user)));
        probes.put("DocumentService.replace(UUID,UUID,JsonNode,Integer,Long,ContentChangeKind,boolean,Collection,"
                + "String,UserEntity)", Probe.write(user -> this.documents.replace(p, t, english, 1, tv,
                ContentChangeKind.RESTORE, false, null, null, user)));
        probes.put("DocumentService.rename(UUID,UUID,String,Long,UserEntity)", Probe.write(user ->
                this.documents.rename(p, t, "Renamed", tv, user)));
        probes.put("DocumentService.change(UUID,UUID,String,boolean,UUID,Long,UserEntity)", Probe.write(user ->
                this.documents.change(p, t, null, true, this.box, tv, user)));
        probes.put("DocumentService.delete(UUID,UUID,Long,UserEntity)", Probe.write(user ->
                this.documents.delete(p, t, tv, user)));
        probes.put("DocumentService.saveParts(UUID,UUID,Save,ContentChangeKind,UserEntity)", Probe.write(user ->
                this.documents.saveParts(p, s, save("lines/ja/2", 0, "二"), ContentChangeKind.EDIT, user)));
        probes.put("DocumentService.saveParts(UUID,UUID,Save,ContentChangeKind,boolean,UserEntity)",
                Probe.write(user -> this.documents.saveParts(p, s, save("lines/ja/2", 0, "二"),
                        ContentChangeKind.EDIT, true, user)));
        probes.put("DocumentService.applyLive(UUID,UUID,UserEntity,LivePartsEdit)", Probe.write(user ->
                this.documents.applyLive(p, s, user, context -> Map.of())));
        probes.put("DocumentService.restoreParts(UUID,UUID,Instant,String,UserEntity)", Probe.write(user ->
                this.documents.restoreParts(p, s, Instant.now().minusSeconds(3600), null, user)));
        probes.put("FolderService.delete(UUID,UUID,String,Long,UserEntity)", Probe.write(user ->
                this.folders.delete(p, this.box, "EVERYTHING", this.boxVersion(), user)));
        probes.put("FolderService.delete(UUID,UUID,String,Long,boolean,UserEntity)", Probe.write(user ->
                this.folders.delete(p, this.box, "EVERYTHING", this.boxVersion(), false, user)));
        probes.put("FolderService.deleteEntries(UUID,List,UserEntity)", Probe.write(user ->
                this.folders.deleteEntries(p, List.of(new FolderViews.EntryReference("document", t, tv)), user)));
        probes.put("FolderService.deleteEntries(UUID,List,boolean,List,UserEntity)", Probe.write(user ->
                this.folders.deleteEntries(p, List.of(new FolderViews.EntryReference("folder", this.box,
                        this.boxVersion())), false, null, user)));
        probes.put("FolderService.deleteDocument(UUID,UUID,long,UserEntity)", Probe.write(user ->
                this.folders.deleteDocument(p, s, sv, user)));
        probes.put("EntryMoves.move(UUID,List,UserEntity)", Probe.write(user -> this.moves.move(p, List.of(
                new FolderViews.EntryMove("document", t, this.box, tv)), user)));
        // Writing comments: a module rule of READ still allows them, NONE does not.
        probes.put("CommentService.create(UUID,UUID,NewThread,UserEntity)", Probe.comment(user ->
                this.comments.create(p, t, new CommentViews.NewThread("Mine", null, null), user)));
        probes.put("CommentService.reply(UUID,UUID,UUID,Text,UserEntity)", Probe.comment(user ->
                this.comments.reply(p, t, this.thread, new CommentViews.Text("Reply", null), user)));
        probes.put("CommentService.edit(UUID,UUID,UUID,UUID,Text,UserEntity)", Probe.comment(user ->
                this.comments.edit(p, t, this.thread, this.thread, new CommentViews.Text("Edit", null), user)));
        probes.put("CommentService.delete(UUID,UUID,UUID,UUID,UserEntity)", Probe.comment(user ->
                this.comments.delete(p, t, this.thread, this.thread, user)));
        probes.put("CommentService.resolve(UUID,UUID,UUID,boolean,UserEntity)", Probe.comment(user ->
                this.comments.resolve(p, t, this.thread, true, user)));
        probes.put("CommentService.createWritten(UUID,UUID,NewThread,UserEntity)", Probe.comment(user ->
                this.comments.createWritten(p, t, new CommentViews.NewThread("Mine", null, null), user)));
        probes.put("CommentService.replyWritten(UUID,UUID,UUID,Text,UserEntity)", Probe.comment(user ->
                this.comments.replyWritten(p, t, this.thread, new CommentViews.Text("Reply", null), user)));
        probes.put("CommentService.delete(UUID,UUID,UUID,UUID,UserEntity,UUID)", Probe.comment(user ->
                this.comments.delete(p, t, this.thread, this.thread, user, UUID.randomUUID())));
        probes.put("CommentService.resolve(UUID,UUID,UUID,boolean,UserEntity,UUID)", Probe.comment(user ->
                this.comments.resolve(p, t, this.thread, true, user, UUID.randomUUID())));
        probes.put("CommentService.attach(UUID,UUID,String,Incoming,UserEntity)", Probe.comment(user ->
                this.comments.attach(p, t, "image.png", new AssetService.Incoming("image.png",
                        () -> new ByteArrayInputStream(new byte[] {1, 2, 3})), user)));
        probes.put("CommentService.importThreads(UUID,UUID,Import,UserEntity)", Probe.comment(user ->
                this.comments.importThreads(p, t, new CommentViews.Import(List.of()), user)));
        return probes;
    }

    /**
     * Lists the documents a refusal to delete the table's image names.
     *
     * @param projectId the project
     * @param user      who would delete it
     * @return the ids of the documents named
     */
    @NotNull
    private List<UUID> inUse(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        final FolderLens lens = this.folders.lens(projectId, user);
        try {
            this.references.requireDeletable(lens, user, this.assets.visible(lens).stream()
                    .filter(file -> file.id().equals(this.image)).toList(), List.of(), false);
        } catch (final ApiException refusal) {
            final List<UUID> named = new ArrayList<>();
            if (refusal.properties().get("files") instanceof final List<?> files) {
                for (final Object file : files) {
                    ((ReferenceViews.InUse) file).documents().forEach(document -> named.add(document.id()));
                }
            }
            return named;
        }
        throw new AssertionError("deleting the table's image was not refused");
    }

    /**
     * Returns a one-pixel PNG.
     *
     * @return its bytes
     */
    @NotNull
    private static byte[] png() {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), "png", out);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return out.toByteArray();
    }

    /**
     * Returns the box folder's current version.
     *
     * @return the version
     */
    private long boxVersion() {
        return this.folders.tree(this.projectId, this.olga()).folders().stream()
                .filter(folder -> folder.id().equals(this.box)).findFirst().orElseThrow().version();
    }

    /**
     * Runs a probe and describes what happened.
     *
     * @param probe the probe
     * @param user  who runs it
     * @return the outcome
     */
    @NotNull
    private static Outcome run(@NotNull final Probe probe, @NotNull final UserEntity user) {
        try {
            final Object result = probe.call().apply(user);
            if (probe.listed() != null) {
                @SuppressWarnings("unchecked")
                final List<UUID> ids = (List<UUID>) Objects.requireNonNull(result);
                final boolean hidden = !ids.contains(probe.listed());
                return new Outcome(hidden, hidden, "listed " + ids);
            }
            return new Outcome(false, false, "ran: " + result);
        } catch (final WriteRefused refused) {
            return new Outcome(false, true, "write refused: " + refused.refused());
        } catch (final ApiException exception) {
            final int status = exception.status().value();
            final boolean hidden = status == 404 && exception.getMessage().contains("has no document");
            return new Outcome(hidden, hidden || status == 403, status + " " + exception.getMessage());
        }
    }

    /**
     * Returns the signature of a method as the probes name it.
     *
     * @param service the service
     * @param method  the method
     * @return for example {@code DocumentService.read(UUID,UUID,UserEntity)}
     */
    @NotNull
    private static String signature(@NotNull final Class<?> service, @NotNull final Method method) {
        return service.getSimpleName() + "." + method.getName() + "(" + Arrays.stream(method.getParameterTypes())
                .map(Class::getSimpleName).collect(Collectors.joining(",")) + ")";
    }

    /**
     * Describes a save of one line part.
     *
     * @param key  the part's key
     * @param base the revision it is based on
     * @param line the one line it holds
     * @return the save
     */
    @NotNull
    private static PartedDocument.Save save(@NotNull final String key, final long base, @NotNull final String line) {
        final ObjectNode part = JsonNodeFactory.instance.objectNode();
        part.putArray("texts").add(line);
        return new PartedDocument.Save(1, null, List.of(new PartedDocument.PartChange(key, part, base)), null);
    }

    /**
     * What a probe checks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Kind {

        /**
         * A read: hidden by a module rule {@code NONE}.
         */
        READ,

        /**
         * A write of a document: refused by a module rule {@code READ}.
         */
        WRITE,

        /**
         * A write of a comment: hidden by a module rule {@code NONE}.
         */
        COMMENT
    }

    /**
     * One call of one method.
     *
     * @param kind   what it checks
     * @param call   the call, as a person
     * @param listed for a listing, the document that must be absent from it when hidden; {@code null} otherwise
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Probe(@NotNull Kind kind, @NotNull Function<UserEntity, Object> call, @Nullable UUID listed) {

        /**
         * Creates a reading probe.
         *
         * @param call the call
         * @return the probe
         */
        @NotNull
        static Probe read(@NotNull final Function<UserEntity, Object> call) {
            return new Probe(Kind.READ, call, null);
        }

        /**
         * Creates a reading probe of a listing.
         *
         * @param call     the call, answering the ids it lists
         * @param document the document a hidden module leaves out
         * @return the probe
         */
        @NotNull
        static Probe listing(@NotNull final Function<UserEntity, Object> call, @NotNull final UUID document) {
            return new Probe(Kind.READ, call, document);
        }

        /**
         * Creates a writing probe.
         *
         * @param call the call
         * @return the probe
         */
        @NotNull
        static Probe write(@NotNull final Function<UserEntity, Object> call) {
            return new Probe(Kind.WRITE, call, null);
        }

        /**
         * Creates a probe of a comment's write.
         *
         * @param call the call
         * @return the probe
         */
        @NotNull
        static Probe comment(@NotNull final Function<UserEntity, Object> call) {
            return new Probe(Kind.COMMENT, call, null);
        }
    }

    /**
     * What a probe's run did.
     *
     * @param hidden  whether the document read as absent
     * @param refused whether the call was refused (hidden, 403, or a refused write)
     * @param text    what happened, for the failure message
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome(boolean hidden, boolean refused, @NotNull String text) {
    }
}
