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
package de.splatgames.parison.server.content.document.following;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule.Score;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule.Song;
import de.splatgames.parison.server.content.document.following.persistence.FollowingStore;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Shows that following never harms the save it runs in: the save is stored when it says so, never waits for anybody
 * else's lock, and never pays for a slow follower; and that what is owed is settled under the person who caused it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FollowingHarmTest extends ChorusServer {

    /**
     * The directory of the module jar.
     */
    @NotNull
    private static final Path MODULES = ChorusJar.build("chorus-harm-modules");

    /**
     * What a save may take at most on a busy machine, far below what a follower or a lock would cost.
     */
    @NotNull
    private static final Duration PROMPT = Patience.of(Duration.ofSeconds(4));

    /**
     * A picture of one pixel.
     */
    @NotNull
    private static final String PIXEL = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4"
            + "2mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

    /**
     * Stores what followed, so a test can take the transaction away from it.
     */
    @MockitoSpyBean
    private FollowingStore store;

    /**
     * Creates the test.
     */
    FollowingHarmTest() {
        // The fields are set by Spring and before each test.
    }

    /**
     * Points the server at the module jar.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Lets hanging followers go.
     */
    @AfterEach
    void release() {
        System.clearProperty(ChorusModule.HANGING);
    }

    @Test
    @DisplayName("a save whose transaction the database took away is refused as busy and leaves the old state")
    void lost() {
        this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.save(song, new Song("", Map.of("a", "before")));
        this.settle();
        final long version = this.version(song);
        Mockito.doAnswer(call -> {
            // What a database does to the victim of a deadlock: the whole transaction is gone, its savepoints too.
            this.jdbc.getJdbcOperations().execute((ConnectionCallback<Boolean>) connection -> {
                try (var statement = connection.createStatement()) {
                    return statement.execute("rollback");
                }
            });
            throw new CannotAcquireLockException("Deadlock");
        }).when(this.store).store(any(), anyInt(), any(), any(), any(), any(), any());
        final HttpTestClient.Answer refused = this.put(song, content(ChorusModule.SONGS, new Song("",
                Map.of("a", "after"))), version);
        assertThat(refused.status()).as(refused.body()).isEqualTo(429);
        assertThat(this.read(song, ChorusModule.SONGS).verses()).containsEntry("a", "before");
        assertThat(this.version(song)).isEqualTo(version);

        Mockito.reset(this.store);
        this.save(song, new Song("", Map.of("a", "after")));
        assertThat(this.read(song, ChorusModule.SONGS).verses()).containsEntry("a", "after");
    }

    @Test
    @DisplayName("a deletion that holds a file and wants the score costs a save neither time nor content")
    void crossing() throws Exception {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.settle();
        final String file = this.file();
        final CountDownLatch held = new CountDownLatch(1);
        final CompletableFuture<Void> deletion = CompletableFuture.runAsync(() ->
                new TransactionTemplate(this.transactions).executeWithoutResult(status -> {
                    this.jdbc.queryForList("select id from asset where id = :id for update", Map.of("id",
                            UUID.fromString(file)), UUID.class);
                    held.countDown();
                    LockSupport.parkNanos(Duration.ofMillis(1500).toNanos());
                    this.jdbc.queryForList("select id from document where id = :id for update", Map.of("id",
                            UUID.fromString(score)), UUID.class);
                }));
        held.await();
        this.prompt(() -> this.save(song, new Song("", Map.of("a", ChorusModule.COVER + file))));
        assertThat(this.read(song, ChorusModule.SONGS).verses()).containsKey("a");
        deletion.join();
        this.settle();
        assertThat(this.score(score).cover()).isPresent();
        assertThat(this.debts()).isZero();
    }

    @Test
    @DisplayName("a save never waits for a file somebody holds; the score follows once it is free")
    void heldFile() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.settle();
        final String file = this.file();
        new TransactionTemplate(this.transactions).executeWithoutResult(status -> {
            this.jdbc.queryForList("select id from asset where id = :id for update", Map.of("id",
                    UUID.fromString(file)), UUID.class);
            this.prompt(() -> this.save(song, new Song("", Map.of("a", ChorusModule.COVER + file))));
            assertThat(this.debts()).isEqualTo(1);
        });
        this.settle();
        assertThat(this.score(score).cover()).isPresent();
    }

    @Test
    @DisplayName("a slow follower costs a save its budget at most and is waited for in the background")
    void slow() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.settle();
        this.prompt(() -> this.save(song, new Song("", Map.of("a", ChorusModule.SLOW + "5000"))));
        assertThat(this.debts()).isEqualTo(1);
        this.until(() -> !this.score(score).of(song).isEmpty() || this.debts() == 0);
        // While the background computes, the score is free for the person who writes it.
        this.settle();
        assertThat(this.score(score).of(song)).containsKey("a");
        assertThat(this.debts()).isZero();
    }

    @Test
    @DisplayName("while the background waits for a slow follower the score can be saved at once")
    void free() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.settle();
        this.save(song, new Song("", Map.of("a", ChorusModule.SLOW + "5000")));
        LockSupport.parkNanos(Duration.ofSeconds(1).toNanos());
        this.prompt(() -> assertThat(this.title(score, "mine")).isTrue());
        this.settle();
        assertThat(this.score(score).title()).isEqualTo("mine");
        assertThat(this.score(score).of(song)).containsKey("a");
    }

    @Test
    @DisplayName("a follower that never returns holds up neither saves nor other projects, and is caught up later")
    void hanging() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.settle();
        System.setProperty(ChorusModule.HANGING, "true");
        final String stuck = this.project;
        this.prompt(() -> this.save(song, new Song("", Map.of("a", ChorusModule.HANG))));
        this.prompt(() -> this.save(song, new Song("", Map.of("a", ChorusModule.HANG, "b", "more"))));
        assertThat(this.debts()).isEqualTo(1);

        this.start();
        final String elsewhere = this.create("score", "Elsewhere");
        final String free = this.create("song", "Free");
        this.until(() -> this.debts() == 0);
        this.holding(elsewhere, () -> this.save(free, new Song("", Map.of("a", "La"))));
        this.until(() -> this.score(elsewhere).of(free).equals(Map.of("a", "La")));

        System.clearProperty(ChorusModule.HANGING);
        this.settle();
        this.use(stuck);
        this.until(() -> {
            this.owed.sweep();
            this.settle();
            return this.debts() == 0;
        });
        assertThat(this.score(score).of(song)).containsKey("b");
    }

    @Test
    @DisplayName("what the background brings in step is recorded under the person whose change caused it")
    void author() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.settle();
        final String name = "ede" + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient ede = this.member(name, "EDITOR");
        this.holding(score, () -> {
            final HttpTestClient.Answer saved = ede.send("PUT", this.project + "/documents/" + song + "/content",
                    HttpTestClient.json(Map.of("content", content(ChorusModule.SONGS, new Song("", Map.of("a",
                            "La"))), "version", this.version(song), "dataVersion", 1)));
            assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        });
        this.settle();
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La"));
        final UUID id = this.users.findByUsername(name).orElseThrow().id();
        for (final String who : List.of("select updated_by from document where id = :id",
                "select user_id from content_change where document_id = :id",
                "select user_id from document_change where document_id = :id and kind = 'UPDATED'")) {
            assertThat(this.jdbc.queryForList(who, Map.of("id", UUID.fromString(score)), UUID.class)).as(who)
                    .contains(id);
        }
    }

    @Test
    @DisplayName("an action of a viewer stores nothing, however much is out of step")
    void viewer() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.save(song, new Song("", Map.of("a", "La")));
        this.settle();
        this.forge(score, new Score("", List.of()));
        final long version = this.version(score);
        final HttpTestClient vera = this.member("vera" + UUID.randomUUID().toString().substring(0, 6), "VIEWER");
        final HttpTestClient.Answer asked = vera.send("POST", this.project + "/modules/" + ChorusModule.ID.value()
                + "/actions/refresh", HttpTestClient.json(Map.of("version", 1, "input", Map.of("song", song, "verse",
                "", "text", ""))));
        assertThat(asked.status()).as(asked.body()).isEqualTo(200);
        this.settle();
        assertThat(this.version(score)).isEqualTo(version);
        assertThat(this.debts()).isZero();
        this.act("refresh", Map.of("song", song, "verse", "", "text", ""));
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La"));
    }

    @Test
    @DisplayName("an owner is owed once however often it is saved, and the regular sweep settles it")
    void swept() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.settle();
        System.setProperty(ChorusModule.BROKEN, "true");
        for (int index = 0; index < 4; index++) {
            this.save(song, new Song("", Map.of("a", "La " + index)));
        }
        this.holding(score, () -> this.save(song, new Song("", Map.of("a", "Li"))));
        this.settle();
        assertThat(this.debts()).isEqualTo(1);
        this.owed.sweep();
        this.settle();
        assertThat(this.debts()).isEqualTo(1);
        System.clearProperty(ChorusModule.BROKEN);
        this.owed.sweep();
        this.settle();
        assertThat(this.debts()).isZero();
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "Li"));
    }

    @Test
    @DisplayName("rows a person removes stay removed until what matters of their song changes")
    void removed() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.save(song, new Song("", Map.of("a", "La")));
        this.settle();
        final HttpTestClient.Answer emptied = this.put(score, content(ChorusModule.SCORES, new Score("mine",
                List.of())), this.version(score));
        assertThat(emptied.status()).as(emptied.body()).isEqualTo(200);
        this.save(song, new Song("another note", Map.of("a", "La")));
        this.owed.sweep();
        this.settle();
        assertThat(this.score(score).rows()).isEmpty();
        this.save(song, new Song("another note", Map.of("a", "Li")));
        this.settle();
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "Li"));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every save answered with 200 is stored, whatever deletions, restores and the background do meanwhile")
    void stored(final long seed) {
        final ChaosRun run = new ChaosRun("saves while others delete and restore", seed);
        final List<String> songs = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            songs.add(this.create("song", "Song " + index));
        }
        final String drafts = this.olga.send("POST", this.project + "/folders", HttpTestClient.json(Map.of("name",
                "Drafts"))).tree().get("id").stringValue();
        final String filed = this.create("score", "Filed", drafts);
        final String score = this.create("score", "Score");
        final List<String> files = List.of(this.file(), this.file());
        this.jdbc.update("update asset set folder_id = :folder where id = :id", Map.of("folder",
                UUID.fromString(drafts), "id", UUID.fromString(files.getFirst())));
        this.settle();
        final Map<String, Map<String, String>> expected = new HashMap<>();
        for (int round = 0; round < 8; round++) {
            final List<Callable<String>> tasks = new ArrayList<>();
            final List<Map<String, String>> written = new ArrayList<>();
            for (final String song : songs) {
                final Map<String, String> verses = Map.of("a", "text " + run.next(), "b", run.chance(0.6)
                        ? ChorusModule.COVER + files.get(run.below(files.size())) : "plain " + run.next());
                written.add(verses);
                run.step("save " + song + " " + verses);
                tasks.add(() -> {
                    final HttpTestClient.Answer saved = this.put(song, content(ChorusModule.SONGS, new Song("",
                            verses)), this.version(song));
                    assertThat(saved.status()).as(saved.body()).isIn(200, 429);
                    return saved.status() == 200 ? "stored" : "";
                });
            }
            if (run.chance(0.7)) {
                run.step("delete the folder and take it back");
                tasks.add(() -> {
                    this.trash(drafts);
                    return "";
                });
            }
            if (run.chance(0.5)) {
                run.step("hold the score");
                tasks.add(() -> {
                    this.holding(score, () -> LockSupport.parkNanos(Duration.ofMillis(50).toNanos()));
                    return "";
                });
            }
            run.step("sweep");
            tasks.add(() -> {
                this.owed.sweep();
                return "";
            });
            final List<String> answers = run.burst(tasks);
            for (int index = 0; index < songs.size(); index++) {
                final String song = songs.get(index);
                if (answers.get(index).equals("stored")) {
                    expected.put(song, written.get(index));
                }
                final Map<String, String> now = this.read(song, ChorusModule.SONGS).verses();
                final Map<String, String> due = expected.getOrDefault(song, Map.of());
                run.require(now.equals(due), () -> song + " holds " + now + " instead of " + due);
            }
        }
        this.until(() -> {
            this.owed.sweep();
            this.settle();
            return this.debts() == 0;
        });
        for (final String id : List.of(score, filed)) {
            for (final String song : songs) {
                final Map<String, String> rows = this.score(id).of(song);
                run.require(rows.equals(expected.getOrDefault(song, Map.of())), () -> id + " holds " + rows
                        + " of " + song + " instead of " + expected.get(song));
            }
        }
    }

    /**
     * Returns the seeds of the storm.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13, 21);
    }

    /**
     * Deletes a folder with everything in it and takes the deletion back; either may be refused while others write.
     *
     * @param folder the folder
     */
    private void trash(@NotNull final String folder) {
        final HttpTestClient.Answer deleted = this.olga.send("DELETE", this.project + "/folders/" + folder
                + "?mode=EVERYTHING&version=" + this.folderVersion(folder), null);
        if (deleted.status() == 200) {
            this.until(() -> this.olga.send("POST", this.project + "/folders/deletions/" + deleted.tree()
                    .get("deletion").stringValue() + "/undo", null).status() == 200);
        }
    }

    /**
     * Returns the version of a folder.
     *
     * @param folder the folder
     * @return its version
     */
    private long folderVersion(@NotNull final String folder) {
        return this.jdbc.queryForList("select version from folder where id = :id", Map.of("id",
                UUID.fromString(folder)), Long.class).getFirst();
    }

    /**
     * Uploads a picture to the project.
     *
     * @return its id
     */
    @NotNull
    private String file() {
        final String name = "file" + UUID.randomUUID();
        final byte[] picture = Base64.getDecoder().decode(PIXEL);
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--edge\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + ".png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(picture);
        body.writeBytes("\r\n--edge--\r\n".getBytes(StandardCharsets.UTF_8));
        final HttpTestClient.Answer uploaded = this.olga.upload(this.project + "/assets",
                "multipart/form-data; boundary=edge", body.toByteArray());
        assertThat(uploaded.status()).as(uploaded.body()).isLessThan(300);
        return this.jdbc.queryForList("select id from asset where project_id = :project and name like :name",
                Map.of("project", this.projectId, "name", name + "%"), UUID.class).getFirst().toString();
    }

    /**
     * Adds a person to the project.
     *
     * @param name the person's name
     * @param role their role
     * @return their browser
     */
    @NotNull
    private HttpTestClient member(@NotNull final String name, @NotNull final String role) {
        final HttpTestClient member = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port,
                name);
        assertThat(this.olga.send("PUT", this.project + "/members/" + name, HttpTestClient.json(Map.of("role",
                role))).status()).isLessThan(300);
        return member;
    }

    /**
     * Runs a save that must not take the time somebody else does.
     *
     * @param save the save
     */
    private void prompt(@NotNull final Runnable save) {
        final long start = System.nanoTime();
        save.run();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(PROMPT);
    }

    /**
     * Waits until something holds.
     *
     * @param condition what
     */
    private void until(@NotNull final BooleanSupplier condition) {
        final long end = System.nanoTime() + BOUND.toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("it holds in the end").isLessThan(end);
            LockSupport.parkNanos(Duration.ofMillis(50).toNanos());
        }
    }
}
