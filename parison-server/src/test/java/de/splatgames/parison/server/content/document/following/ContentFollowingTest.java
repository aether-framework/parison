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

import de.splatgames.parison.server.content.document.following.chorus.ChorusModule;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule.Medley;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule.Row;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule.Score;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule.Song;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Shows that scores hold the verses of every song after any way of writing one, that what cannot be followed is owed
 * and settled later, and that nothing a follower does keeps a song from being stored.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContentFollowingTest extends ChorusServer {

    /**
     * The directory of the module jar.
     */
    @NotNull
    private static final Path MODULES = ChorusJar.build("chorus-modules");

    /**
     * Creates the test.
     */
    ContentFollowingTest() {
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
        // These tests are about what follows, not about how long it may take on a busy machine.
        registry.add("parison.following.budget", () -> "20s");
    }

    @Test
    @DisplayName("a save of a song is in every score when it is answered, under the person who saved")
    void save() {
        final String score = this.create("score", "Score");
        final String other = this.create("score", "Other score");
        final String song = this.create("song", "Song");
        this.settle();
        this.save(song, new Song("", Map.of("a", "La", "b", "Li")));

        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La", "b", "Li"));
        assertThat(this.score(other).of(song)).isEqualTo(Map.of("a", "La", "b", "Li"));
        assertThat(this.jdbc.queryForObject("select updated_by from document where id = :id", Map.of("id",
                UUID.fromString(score)), UUID.class)).isEqualTo(this.account.id());
        assertThat(this.jdbc.queryForObject("select count(*) from content_change where document_id = :id", Map.of("id",
                UUID.fromString(score)), Integer.class)).isPositive();
        this.save(song, new Song("", Map.of("b", "Lo")));
        assertThat(this.score(score).rows()).containsExactly(new Row(song, "a", "La", true),
                new Row(song, "b", "Lo", false));
        assertThat(this.debts()).isZero();
    }

    @Test
    @DisplayName("a save that changes nothing a score needs leaves the scores alone, even one somebody holds")
    void unrelated() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.save(song, new Song("", Map.of("a", "La")));
        this.settle();
        final long version = this.version(score);
        this.holding(score, () -> this.save(song, new Song("softer", Map.of("a", "La"))));
        assertThat(this.debts()).isZero();
        assertThat(this.version(score)).isEqualTo(version);
    }

    @Test
    @DisplayName("a module's action, a restored state and a deletion taken back are followed as they are stored")
    void otherPaths() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.save(song, new Song("", Map.of("a", "La")));
        this.settle();

        this.act("sing", Map.of("song", song, "verse", "b", "text", "Lu"));
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La", "b", "Lu"));

        this.documents.replace(this.projectId, UUID.fromString(song), content(ChorusModule.SONGS,
                new Song("", Map.of("a", "La"))), 1, this.version(song), ContentChangeKind.RESTORE, false, null, null,
                this.account);
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La"));

        final String folder = this.olga.send("POST", this.project + "/folders", HttpTestClient.json(Map.of("name",
                "Drafts"))).tree().get("id").stringValue();
        final String filed = this.create("song", "Filed", folder);
        this.save(filed, new Song("", Map.of("f", "Fa")));
        this.back("/folders/" + folder + "?mode=EVERYTHING&version=0", "/folders/deletions/", score);
        assertThat(this.score(score).of(filed)).isEqualTo(Map.of("f", "Fa"));
        this.back("/documents/" + song + "?version=" + this.version(song), "/entries/deletions/", score);
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La"));
    }

    @Test
    @DisplayName("an action that only asks for a song's rows brings them up to date; what is no song is passed over")
    void asked() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.save(song, new Song("", Map.of("a", "La")));
        this.settle();
        this.forge(score, new Score("", List.of()));
        this.act("refresh", Map.of("song", "nobody", "verse", "", "text", ""));
        this.act("refresh", Map.of("song", UUID.randomUUID().toString(), "verse", "", "text", ""));
        assertThat(this.score(score).rows()).isEmpty();
        this.act("refresh", Map.of("song", song, "verse", "", "text", ""));
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La"));
        assertThat(this.debts()).isZero();
    }

    @Test
    @DisplayName("an import follows once for all its songs")
    void imported() {
        final String score = this.create("score", "Score");
        for (int index = 0; index < 12; index++) {
            this.save(this.create("song", "Song " + index), new Song("", Map.of("a", "La " + index)));
        }
        this.settle();
        this.forge(score, new Score("", List.of()));
        final byte[] archive = this.olga.download("POST", this.project + "/export", null).body();
        final HttpTestClient.Answer imported = this.olga.upload("/api/v1/projects/import?name=Copy"
                + UUID.randomUUID(), "application/zip", archive);
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);

        this.use(imported.location());
        final String copy = this.ids("score").getFirst();
        assertThat(this.score(copy).rows()).extracting(Row::text).hasSize(12).contains("La 0", "La 11");
        this.settle();
        assertThat(this.version(copy)).isEqualTo(1);
    }

    @Test
    @DisplayName("a new score holds every song of the project, and a medley stored in parts is followed shortly after")
    void arrivals() {
        final String song = this.create("song", "Song");
        this.save(song, new Song("", Map.of("a", "La")));
        final String medley = this.create("medley", "Medley");
        final String score = this.create("score", "Score");
        this.settle();
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La"));

        this.save(medley, new Medley(Map.of("x", "Pom")));
        this.settle();
        assertThat(this.score(score).of(medley)).isEqualTo(Map.of("x", "Pom"));
    }

    @Test
    @DisplayName("a follower that fails in any way leaves the song stored and owed until it can be followed")
    void failures() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        final String healthy = this.create("song", "Healthy");
        this.settle();
        for (final String bad : List.of(ChorusModule.PART, ChorusModule.FOLLOW, ChorusModule.UNFIT)) {
            this.save(song, new Song("", Map.of("a", bad)));
            assertThat(this.read(song, ChorusModule.SONGS).verses()).containsEntry("a", bad);
            this.settle();
            assertThat(this.debts()).as("owed after " + bad).isEqualTo(1);
            this.save(healthy, new Song("", Map.of("a", "after " + bad)));
            assertThat(this.score(score).of(healthy)).containsEntry("a", "after " + bad);
            this.save(song, new Song("", Map.of("a", "well")));
            assertThat(this.score(score).of(song)).containsEntry("a", "well");
            assertThat(this.debts()).isZero();
        }
    }

    @Test
    @DisplayName("a database that cannot keep the notes does not keep a song from being stored")
    void brokenTables() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.settle();
        this.jdbc.getJdbcOperations().execute("alter table owed_following rename to owed_following_away");
        try {
            this.save(song, new Song("", Map.of("a", "La")));
        } finally {
            this.jdbc.getJdbcOperations().execute("alter table owed_following_away rename to owed_following");
        }
        assertThat(this.read(song, ChorusModule.SONGS).verses()).containsEntry("a", "La");
        this.settle();
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La"));
        this.save(song, new Song("", Map.of("a", "Li")));
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "Li"));
    }

    @Test
    @DisplayName("what is owed survives a restart, and changed modules follow the whole project")
    void restart() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.settle();
        System.setProperty(ChorusModule.BROKEN, "true");
        this.save(song, new Song("", Map.of("a", "La")));
        this.settle();
        assertThat(this.score(score).rows()).isEmpty();
        assertThat(this.debts()).isPositive();
        System.clearProperty(ChorusModule.BROKEN);
        this.owed.start();
        this.settle();
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La"));
        assertThat(this.debts()).isZero();

        for (final Runnable trigger : List.<Runnable>of(this.owed::start,
                () -> this.save(this.create("song", "Another"), new Song("", Map.of())))) {
            this.forge(score, new Score("", List.of()));
            this.jdbc.update("update followed_project set modules = 'older' where project_id = :project",
                    Map.of("project", this.projectId));
            trigger.run();
            this.settle();
            assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La"));
        }
    }

    @Test
    @DisplayName("a score somebody is storing never holds up a song; it follows right after")
    void busy() {
        final String score = this.create("score", "Score");
        final String song = this.create("song", "Song");
        this.settle();
        this.holding(score, () -> {
            this.save(song, new Song("", Map.of("a", "La")));
            assertThat(this.debts()).isEqualTo(1);
        });
        this.settle();
        assertThat(this.score(score).of(song)).isEqualTo(Map.of("a", "La"));
        assertThat(this.debts()).isZero();
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("after any storm of writers every score holds every song, and no title somebody wrote is lost")
    void storm(final long seed) {
        final ChaosRun run = new ChaosRun("following content", seed);
        final List<String> songs = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            songs.add(this.create("song", "Song " + index));
        }
        final String score = this.create("score", "Score");
        String title = "";
        for (int round = 0; round < 6; round++) {
            final List<Callable<String>> tasks = new ArrayList<>();
            for (final String song : songs) {
                final Map<String, String> verses = new TreeMap<>();
                for (int verse = 0; verse < run.below(4); verse++) {
                    verses.put("v" + run.below(5), run.chance(0.15) ? ChorusModule.FOLLOW : "text " + run.next());
                }
                run.step("save " + song + " " + verses);
                tasks.add(() -> {
                    this.save(song, new Song("", verses));
                    return "";
                });
            }
            final String wanted = "title " + run.next();
            run.step("title " + wanted);
            tasks.add(() -> this.title(score, wanted) ? wanted : "");
            if (run.chance(0.5)) {
                final String name = "Score " + round;
                run.step("create " + name);
                tasks.add(() -> {
                    this.create("score", name);
                    return "";
                });
            }
            final String written = run.burst(tasks).get(songs.size());
            title = written.isEmpty() ? title : written;
            this.settle();
            for (final String id : this.ids("score")) {
                for (final String song : songs) {
                    final Map<String, String> verses = this.read(song, ChorusModule.SONGS).verses();
                    if (verses.containsValue(ChorusModule.FOLLOW)) {
                        run.require(this.debts() > 0, () -> "nothing is owed for " + song);
                    } else {
                        final Map<String, String> rows = this.score(id).of(song);
                        run.require(rows.equals(verses), () -> "score " + id + " holds " + rows + " of " + song
                                + " instead of " + verses);
                    }
                }
            }
            final String expected = title;
            run.require(this.score(score).title().equals(expected), () -> "the title is not " + expected);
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
}
