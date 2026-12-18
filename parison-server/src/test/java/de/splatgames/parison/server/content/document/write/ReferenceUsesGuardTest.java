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

package de.splatgames.parison.server.content.document.write;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentRewriter;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.write.shelf.ShelfModule;
import de.splatgames.parison.server.content.reference.service.ReferenceRebuild;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.agent.ActiveDefinitions;
import de.splatgames.parison.server.platform.modules.agent.HeldLookup;
import de.splatgames.parison.server.platform.modules.loading.ProjectServices;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;

/**
 * Tests that a type's guard learns how many documents use a target of its module's reference kinds, also documents the
 * writer cannot see and documents in the trash, and nothing about another module's kinds.
 *
 * <p>Kira owns the project, Lena edits it. A book in the folder "Secret" is seen only by Kira, a book in the trash by
 * nobody; the shelf's guard writes the counts it learns into its refusal. A count is refused while the start-up job
 * still indexes the project, counts what the trash can still restore, and follows documents the job indexed again in
 * the trash. The lookup a service asks where something is held reads the documents stored now, each once per call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ReferenceUsesGuardTest {

    /**
     * The directory with the shelf module's jar.
     */
    @NotNull
    private static final Path MODULES = build("shelf-modules");

    /**
     * The shelf module, for its codecs.
     */
    @NotNull
    private static final ModuleDefinition SHELF = ModuleDefinition.of(new ShelfModule());

    /**
     * The server's port.
     */
    @LocalServerPort
    int port;

    /**
     * The accounts.
     */
    @Autowired
    UserRepository users;

    /**
     * The documents.
     */
    @Autowired
    DocumentService documents;

    /**
     * The stored documents.
     */
    @Autowired
    DocumentRepository rows;

    /**
     * The start-up job of the reference index, whose pending projects a test sets.
     */
    @MockitoSpyBean
    ReferenceRebuild rebuild;

    /**
     * Decodes stored content, counted by the lookup's test.
     */
    @MockitoSpyBean
    DocumentRewriter rewriter;

    /**
     * Tells where something is held, for services.
     */
    @Autowired
    HeldLookup held;

    /**
     * The definitions of the installed modules.
     */
    @Autowired
    ActiveDefinitions definitions;

    /**
     * Computes a person's access.
     */
    @Autowired
    DocumentGuard guard;

    /**
     * Reads and changes rows the API does not reach.
     */
    @Autowired
    NamedParameterJdbcTemplate jdbc;

    /**
     * Kira's browser.
     */
    private HttpTestClient kiraBrowser;

    /**
     * The suffix of this test's names.
     */
    private String run;

    /**
     * The project's path.
     */
    private String project;

    /**
     * The project's id.
     */
    private UUID projectId;

    /**
     * The shelf.
     */
    private UUID shelf;

    /**
     * The book in the trash.
     */
    private UUID gone;

    /**
     * The folder only Kira sees.
     */
    private UUID secret;

    /**
     * Creates the test.
     */
    ReferenceUsesGuardTest() {
        // The fields are set by Spring and by start().
    }

    /**
     * Points the server at the shelf module.
     *
     * @param registry the properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Creates the project: a shelf with the tags open, secret, gone and free, a book naming open, a secret book naming
     * secret and a trashed book naming gone.
     */
    @BeforeEach
    void start() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.kiraBrowser = admin.createUser(this.port, "kira" + this.run);
        this.project = this.kiraBrowser.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Shelf " + this.run))).location();
        this.projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        assertThat(this.kiraBrowser.send("PUT", this.project + "/modules/" + ShelfModule.ID.value(), null).status())
                .isEqualTo(200);
        admin.createUser(this.port, "lena" + this.run);
        assertThat(this.kiraBrowser.send("PUT", this.project + "/members/lena" + this.run,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        final UUID secret = this.folder("Secret");
        this.secret = secret;
        this.restrict(secret, List.of("kira" + this.run));
        this.shelf = this.create(null, ShelfModule.SHELVES.name(), "Shelf",
                shelf("open", "secret", "gone", "free"));
        this.create(null, ShelfModule.BOOKS.name(), "Open book", book("open"));
        this.create(secret, ShelfModule.BOOKS.name(), "Secret book", book("secret", "secret"));
        final UUID gone = this.create(null, ShelfModule.BOOKS.name(), "Gone book", book("gone"));
        this.gone = gone;
        this.documents.delete(this.projectId, gone, this.rows.findById(gone).orElseThrow().version(), this.kira());
    }

    /**
     * A tag a book the writer sees names is counted among the seen ones and in all.
     */
    @Test
    void aSeenUseIsCountedTwice() {
        assertThat(this.removing(this.lena(), "open")).isEqualTo("Tag open: 1 seen of 1, foreign false. Nothing was"
                + " changed.");
    }

    /**
     * A book in a folder closed to the writer counts in all but not among the seen ones, and once however often it
     * names the tag; for someone who sees it, it counts as seen.
     */
    @Test
    void aHiddenUseIsCountedOnlyInAll() {
        assertThat(this.removing(this.lena(), "secret")).isEqualTo("Tag secret: 0 seen of 1, foreign false. Nothing"
                + " was changed.");
        assertThat(this.removing(this.kira(), "secret")).isEqualTo("Tag secret: 1 seen of 1, foreign false. Nothing"
                + " was changed.");
    }

    /**
     * A book in the trash counts in all, so a restore finds its tag again.
     */
    @Test
    void aTrashedUseIsCountedInAll() {
        assertThat(this.removing(this.kira(), "gone")).isEqualTo("Tag gone: 0 seen of 1, foreign false. Nothing was"
                + " changed.");
    }

    /**
     * An unused tag counts nothing, and the shelf stays as it was after every refusal.
     */
    @Test
    void anUnusedTagCountsNothing() {
        final String before = this.rows.findById(this.shelf).orElseThrow().content();
        assertThat(this.removing(this.lena(), "free")).isEqualTo("Tag free: 0 seen of 0, foreign false. Nothing was"
                + " changed.");
        assertThat(this.rows.findById(this.shelf).orElseThrow().content()).isEqualTo(before);
    }

    /**
     * While the start-up job has not indexed the project, a count may miss documents, so the write that asks for one
     * is refused with a request to try again, and nothing is changed.
     */
    @Test
    void aCountIsRefusedWhileTheProjectIsIndexed() {
        final String before = this.rows.findById(this.shelf).orElseThrow().content();
        Mockito.doReturn(true).when(this.rebuild).pending(this.projectId);
        try {
            final List<String> kept = List.of("open", "gone", "free");
            this.documents.replace(this.projectId, this.shelf, shelf(kept.toArray(String[]::new)), 1,
                    this.rows.findById(this.shelf).orElseThrow().version(), this.lena());
            throw new AssertionError("the write was not refused");
        } catch (final ApiException refused) {
            assertThat(refused.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        } finally {
            Mockito.reset(this.rebuild);
        }
        assertThat(this.rows.findById(this.shelf).orElseThrow().content()).isEqualTo(before);
        assertThat(this.removing(this.lena(), "secret")).isEqualTo("Tag secret: 0 seen of 1, foreign false. Nothing"
                + " was changed.");
    }

    /**
     * A document that went to the trash before its module found the references it finds now is indexed again in the
     * trash by the start-up job, so its uses count.
     */
    @Test
    void theJobIndexesTheTrashAgain() throws InterruptedException {
        final MapSqlParameterSource book = new MapSqlParameterSource("document", this.gone);
        assertThat(this.jdbc.update("delete from trashed_reference where document_id = :document", book)).isOne();
        assertThat(this.jdbc.update("update trashed_reference_indexed set mark = 'old' where document_id = "
                + ":document", book)).isOne();
        assertThat(this.removing(this.kira(), "gone")).isEqualTo("Tag gone: 0 seen of 0, foreign false. Nothing was"
                + " changed.");

        assertThat(this.rebuild.awaitIdle(Patience.of(Duration.ofSeconds(60)))).isTrue();
        assertThat(this.rebuild.rebuild()).isPositive();
        assertThat(this.rebuild.rebuild()).isZero();

        assertThat(this.removing(this.kira(), "gone")).isEqualTo("Tag gone: 0 seen of 1, foreign false. Nothing was"
                + " changed.");
    }

    /**
     * A document in the trash that can no longer be restored does not keep its targets.
     */
    @Test
    void aTrashedUseCountsOnlyWhileItCanBeRestored() {
        assertThat(this.jdbc.update("update folder_deletion set deleted_at = :then where id in (select deletion_id "
                + "from trashed_document where id = :document)", new MapSqlParameterSource("document", this.gone)
                .addValue("then", OffsetDateTime.ofInstant(Instant.now().minus(Duration.ofDays(1)).minus(1,
                        ChronoUnit.MINUTES), ZoneOffset.UTC)))).isOne();

        assertThat(this.removing(this.kira(), "gone")).isEqualTo("Tag gone: 0 seen of 0, foreign false. Nothing was"
                + " changed.");
    }

    /**
     * A service learns that a document it cannot read holds something only for documents stored now: what lies in the
     * trash is part of no answer a service gives.
     */
    @Test
    void aServiceLooksOnlyAtStoredDocuments() {
        final UUID hushed = this.create(this.secret, ShelfModule.BOOKS.name(), "Hushed book", book("hush"));
        final ProjectServices.Elsewhere lena = this.held.bind(this.guard.access(this.projectId, this.lena()),
                this.projectId);
        assertThat(this.ask(lena, "hush"))
                .isEqualTo(HeldElsewhere.HIDDEN);

        this.documents.delete(this.projectId, hushed, this.rows.findById(hushed).orElseThrow().version(),
                this.kira());

        final ProjectServices.Elsewhere later = this.held.bind(this.guard.access(this.projectId, this.lena()),
                this.projectId);
        assertThat(this.ask(later, "hush"))
                .isEqualTo(HeldElsewhere.NOWHERE);
        assertThat(this.ask(later, "gone"))
                .isEqualTo(HeldElsewhere.NOWHERE);
        assertThat(this.ask(later, "open"))
                .isEqualTo(HeldElsewhere.SEEN);
        assertThat(this.ask(later, "secret"))
                .isEqualTo(HeldElsewhere.HIDDEN);
    }

    /**
     * However many questions one call asks, each stored document is decoded once.
     */
    @Test
    void aCallDecodesEachDocumentOnce() {
        final ProjectServices.Elsewhere lena = this.held.bind(this.guard.access(this.projectId, this.lena()),
                this.projectId);
        Mockito.clearInvocations(this.rewriter);
        for (int question = 0; question < 20; question++) {
            final String tag = "q" + question;
            assertThat(this.ask(lena, tag))
                    .isEqualTo(HeldElsewhere.NOWHERE);
        }
        Mockito.verify(this.rewriter, Mockito.times(2)).decode(ArgumentMatchers.any(), ArgumentMatchers.any());
    }

    /**
     * Asks a lookup whether a book of the installed shelf holds a tag. The installed module's classes are not the
     * test's, so the type comes from its definition and the question reads the book's text.
     *
     * @param lookup the lookup
     * @param tag    the tag
     * @return where it is held
     */
    @NotNull
    private HeldElsewhere ask(@NotNull final ProjectServices.Elsewhere lookup, @NotNull final String tag) {
        final DocumentType<?> books = this.definitions.find(ShelfModule.ID).orElseThrow().documents().stream()
                .map(DocumentDefinition::type).filter(type -> type.name().equals(ShelfModule.BOOKS.name()))
                .findFirst().orElseThrow();
        return askFor(lookup, books, tag);
    }

    /**
     * Asks a lookup whether a document of a type holds a tag, read as a whole word of its text.
     *
     * @param <T>    the content type
     * @param lookup the lookup
     * @param type   the type
     * @param tag    the tag
     * @return where it is held
     */
    @NotNull
    private static <T> HeldElsewhere askFor(@NotNull final ProjectServices.Elsewhere lookup,
                                            @NotNull final DocumentType<T> type,
                                            @NotNull final String tag) {
        final Pattern word = Pattern.compile("\\b" + Pattern.quote(tag) + "\\b");
        return lookup.find(ShelfModule.ID, type, book -> word.matcher(String.valueOf(book)).find());
    }

    /**
     * Removes one tag from the shelf and returns the guard's refusal.
     *
     * @param user who removes it
     * @param tag  the tag
     * @return the refusal's sentence
     */
    @NotNull
    private String removing(@NotNull final UserEntity user, @NotNull final String tag) {
        final List<String> kept = new ArrayList<>(List.of("open", "secret", "gone", "free"));
        kept.remove(tag);
        try {
            this.documents.replace(this.projectId, this.shelf, shelf(kept.toArray(String[]::new)), 1,
                    this.rows.findById(this.shelf).orElseThrow().version(), user);
        } catch (final ApiException refused) {
            assertThat(refused.status()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(refused.type()).isEqualTo(ProblemType.EDIT_REFUSED);
            return refused.getMessage();
        }
        throw new AssertionError("removing " + tag + " was not refused");
    }

    /**
     * Returns Kira.
     *
     * @return the project's owner
     */
    @NotNull
    private UserEntity kira() {
        return this.users.findByUsername("kira" + this.run).orElseThrow();
    }

    /**
     * Returns Lena.
     *
     * @return the project's editor
     */
    @NotNull
    private UserEntity lena() {
        return this.users.findByUsername("lena" + this.run).orElseThrow();
    }

    /**
     * Creates a folder in the project's root.
     *
     * @param name its name
     * @return its id
     */
    @NotNull
    private UUID folder(@NotNull final String name) {
        final HttpTestClient.Answer created = this.kiraBrowser.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.tree().get("id").asString());
    }

    /**
     * Lets only some people see a folder.
     *
     * @param folder the folder
     * @param view   who may see it
     */
    private void restrict(@NotNull final UUID folder, @NotNull final List<String> view) {
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.kiraBrowser.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> body = new HashMap<>();
        body.put("view", Map.of("restricted", true, "people", view));
        body.put("change", null);
        body.put("version", version);
        final HttpTestClient.Answer set = this.kiraBrowser.send("PUT", path, HttpTestClient.json(body));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Creates a document of the shelf module as Kira.
     *
     * @param folder  its folder, or {@code null} for the root
     * @param type    its type's name
     * @param name    its name
     * @param content its content
     * @return its id
     */
    @NotNull
    private UUID create(@Nullable final UUID folder,
                        @NotNull final String type,
                        @NotNull final String name,
                        @NotNull final JsonNode content) {
        return this.documents.createWithContent(this.projectId, null, folder, ShelfModule.ID.value(), type, name, 1,
                content, this.kira()).id();
    }

    /**
     * Encodes a shelf.
     *
     * @param tags its tags
     * @return the stored content
     */
    @NotNull
    private static JsonNode shelf(@NotNull final String... tags) {
        return SHELF.document(ShelfModule.SHELVES).orElseThrow().codec().encodeStart(JsonNodeOps.INSTANCE,
                new ShelfModule.Shelf(List.of(tags))).getOrThrow(IllegalStateException::new);
    }

    /**
     * Encodes a book.
     *
     * @param tags the tags it names
     * @return the stored content
     */
    @NotNull
    private static JsonNode book(@NotNull final String... tags) {
        return SHELF.document(ShelfModule.BOOKS).orElseThrow().codec().encodeStart(JsonNodeOps.INSTANCE,
                new ShelfModule.Book(List.of(tags))).getOrThrow(IllegalStateException::new);
    }

    /**
     * Packs the shelf module's classes and manifest into a jar of its own directory.
     *
     * @param name the directory's name under {@code target}
     * @return the directory
     */
    @NotNull
    private static Path build(@NotNull final String name) {
        try {
            final Path directory = Files.createDirectories(Path.of("target", name));
            final Path classes = Path.of(Objects.requireNonNull(ShelfModule.class.getProtectionDomain()
                    .getCodeSource()).getLocation().toURI());
            final String packagePath = ShelfModule.class.getPackageName().replace('.', '/');
            final ModuleManifest manifest = ModuleManifest.of(ModuleDefinition.of(new ShelfModule()),
                    ShelfModule.class);
            try (OutputStream file = Files.newOutputStream(directory.resolve("shelf.jar"));
                 JarOutputStream jar = new JarOutputStream(file);
                 Stream<Path> files = Files.list(classes.resolve(packagePath))) {
                for (final Path classFile : files.filter(path -> path.toString().endsWith(".class")).sorted()
                        .toList()) {
                    jar.putNextEntry(new JarEntry(packagePath + "/" + classFile.getFileName()));
                    try (InputStream input = Files.newInputStream(classFile)) {
                        input.transferTo(jar);
                    }
                    jar.closeEntry();
                }
                jar.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
                jar.write(manifest.toJson().getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
            }
            return directory;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
