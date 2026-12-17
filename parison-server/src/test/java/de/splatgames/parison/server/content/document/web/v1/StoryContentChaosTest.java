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

package de.splatgames.parison.server.content.document.web.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lets two people write in the head of one story and in one of its points at the same time over real HTTP, and checks
 * after every accepted save that it changed nothing but the place its sender meant, and at the end that every text
 * one of them wrote over or removed for the other is still in the document's history.
 *
 * <p>Both work from what they read last. A save the server refuses because the other one was faster is made again on
 * the current content, for the one place it is about, which is what the browser does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:storychaos;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class StoryContentChaosTest {

    /**
     * How many saves a run makes.
     */
    private static final int STEPS = 50;

    /**
     * Finds the texts people wrote; each is a word of its own nobody else writes.
     */
    private static final Pattern TEXT = Pattern.compile("\\bt\\d+\\b");

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The two people, the owner first.
     */
    private List<HttpTestClient> people;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * One change of one place.
     *
     * @param place what it changes, for the log
     * @param apply makes the change in a content
     */
    private record Edit(@NotNull String place, @NotNull Consumer<ObjectNode> apply) {
    }

    /**
     * What a person read last.
     *
     * @param version the version
     * @param content the content
     */
    private record Seen(long version, @NotNull ObjectNode content) {
    }

    /**
     * Creates a project with the Story module for two people.
     */
    @BeforeEach
    void createProject() {
        final String suffix = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient administrator = new HttpTestClient(this.port).loginAsAdministrator();
        this.people = List.of(administrator.createUser(this.port, "mira" + suffix),
                administrator.createUser(this.port, "ada" + suffix));
        final HttpTestClient owner = this.people.get(0);
        this.project = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Tale"))).location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc", "core.story")) {
            assertThat(owner.send("PUT", this.project + "/modules/" + module, null).status()).as(module)
                    .isLessThan(300);
        }
        assertThat(owner.send("PUT", this.project + "/members/ada" + suffix,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
    }

    /**
     * Returns the seeds of the runs.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("two people in the head of a story change only what they mean; the history keeps the rest")
    void storyKeepsEveryText(final long seed) {
        this.play(new ChaosRun("two people in a story", seed), "story", false);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("two people in one point and its notes change only what they mean, and the history keeps the rest")
    void pointKeepsEveryText(final long seed) {
        this.play(new ChaosRun("two people in a point", seed), "point", false);
    }

    @Test
    @DisplayName("a client that answers a refused save by writing its whole old content is noticed")
    void noticesStaleContent() {
        assertThatThrownBy(() -> this.play(new ChaosRun("a careless client", 1), "point", true))
                .isInstanceOf(AssertionError.class).hasMessageContaining("took away more than it meant");
    }

    /**
     * Plays one run.
     *
     * @param run      the choices and the log
     * @param type     the type of the document
     * @param careless whether a refused save is repeated with the old content instead of the current one
     */
    private void play(@NotNull final ChaosRun run, @NotNull final String type, final boolean careless) {
        final String path = this.project + "/documents/" + this.create(type);
        final List<Seen> seen = new ArrayList<>(List.of(this.read(run, path, 0), this.read(run, path, 1)));
        final Map<String, Integer> authors = new HashMap<>();
        final Set<String> replaced = new LinkedHashSet<>();
        for (int step = 0; step < STEPS; step++) {
            final int person = run.below(2);
            if (run.chance(0.3)) {
                seen.set(person, this.read(run, path, person));
            }
            final String text = "t" + (step + 1);
            authors.put(text, person);
            final Edit edit = "story".equals(type) ? storyEdit(run, seen.get(person).content(), text)
                    : pointEdit(run, seen.get(person).content(), text);
            final ObjectNode mine = seen.get(person).content().deepCopy();
            edit.apply().accept(mine);
            Seen current = this.read(run, path, person);
            ObjectNode sent = mine;
            HttpTestClient.Answer answer = this.save(run, path, person, seen.get(person).version(), sent);
            run.step("p" + person + " " + edit.place() + " = " + text + ": " + answer.status());
            run.require((answer.status() == 200) == (seen.get(person).version() == current.version()),
                    () -> "a save on an old version was accepted, or one on the current version refused");
            if (answer.status() == 409) {
                if (!careless) {
                    sent = current.content().deepCopy();
                    edit.apply().accept(sent);
                }
                answer = this.save(run, path, person, current.version(), sent);
                run.step("p" + person + " again: " + answer.status());
            }
            final int status = answer.status();
            run.require(status == 200, () -> "the save was refused with " + status);
            final Seen saved = this.read(run, path, person);
            final ObjectNode stored = sent;
            run.require(saved.content().equals(stored), () -> "the server holds " + saved.content() + " instead of "
                    + stored);
            final Set<String> gone = texts(current.content());
            gone.removeAll(texts(saved.content()));
            // The text the edit replaces now may be a newer one than its sender saw; then the history has to keep it.
            final ObjectNode meant = current.content().deepCopy();
            edit.apply().accept(meant);
            final Set<String> allowed = texts(current.content());
            allowed.removeAll(texts(meant));
            run.require(allowed.containsAll(gone), () -> "the save took away more than it meant: " + gone
                    + " instead of " + allowed);
            gone.stream().filter(lost -> authors.get(lost) != person).forEach(replaced::add);
            seen.set(person, saved);
        }
        final HttpTestClient.Answer history = run.send(this.people.get(0), "GET", path + "/history?limit=1000", null,
                Map.of());
        run.require(history.status() == 200, () -> "the history answered " + history.status());
        replaced.removeAll(texts(history.tree()));
        run.require(replaced.isEmpty(), () -> "texts of the other person are not in the history: " + replaced);
    }

    /**
     * Picks a change in the head of a story.
     *
     * @param run     the choices
     * @param content what the person sees
     * @param text    the text they write
     * @return the change
     */
    @NotNull
    private static Edit storyEdit(@NotNull final ChaosRun run, @NotNull final ObjectNode content,
                                  @NotNull final String text) {
        final ArrayNode slots = (ArrayNode) content.get("slots");
        return switch (run.below(5)) {
            case 0 -> field("logline", text);
            case 1 -> field("setting", text);
            case 2 -> {
                final String question = run.pick(List.of("lead", "opposition", "change"));
                yield new Edit("answer " + question, now -> ((ObjectNode) now.get("answers")).put(question, text));
            }
            case 3 -> {
                final String shape = run.pick(List.of("three-acts", "spine"));
                // Another shape adds its parts and leaves every other part alone.
                yield new Edit("shape " + shape, now -> ((ArrayNode) now.put("shape", shape).get("slots")).addObject()
                        .put("id", "slot-" + text).put("shapeSlot", shape + "/" + text).put("answer", "")
                        .put("state", "open"));
            }
            default -> slots.isEmpty() ? field("logline", text)
                    : entry(run, content, "slots", "answer", text);
        };
    }

    /**
     * Picks a change in a point.
     *
     * @param run     the choices
     * @param content what the person sees
     * @param text    the text they write
     * @return the change
     */
    @NotNull
    private static Edit pointEdit(@NotNull final ChaosRun run, @NotNull final ObjectNode content,
                                  @NotNull final String text) {
        final ArrayNode notes = (ArrayNode) content.get("notes");
        return switch (run.below(6)) {
            case 0 -> field("title", text);
            case 1 -> field("summary", text);
            case 2 -> field("rank", run.pick(List.of("G", "V", "k")));
            case 3 -> new Edit("new note", now -> ((ArrayNode) now.get("notes")).addObject().put("id", "note-" + text)
                    .put("text", text));
            case 4 -> {
                if (notes.isEmpty()) {
                    yield field("summary", text);
                }
                final String id = notes.get(run.below(notes.size())).get("id").stringValue();
                yield new Edit("remove " + id, now -> {
                    final ArrayNode list = (ArrayNode) now.get("notes");
                    for (int index = list.size() - 1; index >= 0; index--) {
                        if (id.equals(list.get(index).get("id").stringValue())) {
                            list.remove(index);
                        }
                    }
                });
            }
            default -> notes.isEmpty() ? field("title", text) : entry(run, content, "notes", "text", text);
        };
    }

    /**
     * Returns the change of a field at the top of a document.
     *
     * @param name the field
     * @param text the text they write
     * @return the change
     */
    @NotNull
    private static Edit field(@NotNull final String name, @NotNull final String text) {
        return new Edit(name, now -> now.put(name, text));
    }

    /**
     * Returns the change of a text in one entry of a list; an entry the other person removed stays removed.
     *
     * @param run     the choices
     * @param content what the person sees, with at least one entry in the list
     * @param list    the list
     * @param name    the field of the entry
     * @param text    the text they write
     * @return the change
     */
    @NotNull
    private static Edit entry(@NotNull final ChaosRun run, @NotNull final ObjectNode content,
                              @NotNull final String list, @NotNull final String name, @NotNull final String text) {
        final JsonNode entries = content.get(list);
        final String id = entries.get(run.below(entries.size())).get("id").stringValue();
        return new Edit(list + " " + id, now -> {
            for (final JsonNode other : now.get(list)) {
                if (id.equals(other.get("id").stringValue())) {
                    ((ObjectNode) other).put(name, text);
                }
            }
        });
    }

    /**
     * Finds the texts people wrote in a value. The ids of entries are no texts: they join the word with a hyphen.
     *
     * @param value the value
     * @return the texts, in a set that may be changed
     */
    @NotNull
    private static Set<String> texts(@NotNull final JsonNode value) {
        return TEXT.matcher(value.toString().replaceAll("(note|slot)-t\\d+|[a-z-]+/t\\d+", "")).results()
                .map(MatchResult::group).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Reads the document.
     *
     * @param run    the run
     * @param path   the path of the document
     * @param person who reads
     * @return the version and the content
     */
    @NotNull
    private Seen read(@NotNull final ChaosRun run, @NotNull final String path, final int person) {
        final HttpTestClient.Answer answer = run.send(this.people.get(person), "GET", path, null, Map.of());
        run.require(answer.status() == 200, () -> "the document answered " + answer.status());
        return new Seen(answer.tree().get("summary").get("version").longValue(),
                (ObjectNode) answer.tree().get("content"));
    }

    /**
     * Saves the document.
     *
     * @param run     the run
     * @param path    the path of the document
     * @param person  who saves
     * @param version the version the content is based on
     * @param content the content
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer save(@NotNull final ChaosRun run, @NotNull final String path, final int person,
                                       final long version, @NotNull final ObjectNode content) {
        return run.send(this.people.get(person), "PUT", path + "/content",
                HttpTestClient.json(Map.of("dataVersion", 1, "content", content, "version", version)), Map.of());
    }

    /**
     * Creates a document of the Story module, or finds the one the project already has.
     *
     * @param type the type
     * @return the id
     */
    @NotNull
    private String create(@NotNull final String type) {
        final HttpTestClient.Answer created = this.people.get(0).send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.story", "type", type, "name", "My " + type)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }
}
