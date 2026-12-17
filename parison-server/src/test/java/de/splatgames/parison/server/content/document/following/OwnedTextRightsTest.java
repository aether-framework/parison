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

import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Shows on a running server who may write the texts a document owns: whoever may change the document writes them all,
 * new ones too, without rights on the translation table, and reaches nothing else in the table that way. Also shows
 * that two people who write the first texts of a module at the same moment share one table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextRightsTest extends StageServer {

    /**
     * The directory with the modules' jars.
     */
    @NotNull
    private static final Path MODULES = StageFixture.build("owned-rights-" + System.getProperty(
            "parison.test.fork", "1"));

    /**
     * Creates the test.
     */
    OwnedTextRightsTest() {
        // Nothing to initialize.
    }

    /**
     * Points the server at the modules.
     *
     * @param registry the registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
        registry.add("parison.following.budget", () -> "20s");
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8);
    }

    @Test
    @DisplayName("a writer without rights on the table writes new lines of a scene they may change, pasted ones too")
    void sceneRightsAreEnough() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"), say("c", "far"));
        this.write(scene, "s.a.text", "Wait.");
        this.miraMayOnly("core.translation", "READ");

        final HttpTestClient.Answer first = this.type(this.mira, scene, "s.b.text", "Who is there?", "");
        assertThat(first.status()).as(first.body()).isEqualTo(200);
        final HttpTestClient.Answer both = this.types(this.mira, scene, List.of(
                Map.of("slot", "s.a.text", "text", "Wait here.", "shown", "Wait."),
                Map.of("slot", "s.c.text", "text", "Nobody.", "shown", "")));
        assertThat(both.status()).as(both.body()).isEqualTo(200);

        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait here."),
                Map.entry("s.b.text", "Who is there?"), Map.entry("s.c.text", "Nobody."));
        assertThat(this.differences(scene)).isEmpty();
    }

    @Test
    @DisplayName("a scene of their own opens no other row: no translation, no key, no foreign row and no row order")
    void nothingElseIsReached() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        this.miraMayOnly("core.translation", "READ");
        final String table = this.table();
        final JsonNode before = this.content(table);

        final ObjectNode translated = (ObjectNode) before.deepCopy();
        ((ObjectNode) translated.get("entries").get(0).get("texts")).putObject("de").put("text", "Warte.");
        final ObjectNode renamed = (ObjectNode) before.deepCopy();
        ((ObjectNode) renamed.get("entries").get(0)).put("key", "stage.mine");
        final ObjectNode free = (ObjectNode) before.deepCopy();
        ((ArrayNode) free.get("entries")).addObject().put("id", UUID.randomUUID()
                .toString()).put("key", "mine").putObject("texts").putObject("en").put("text", "Mine.");
        final ObjectNode forged = (ObjectNode) before.deepCopy();
        final ObjectNode row = (ObjectNode) forged.get("entries").get(0).deepCopy();
        row.put("id", UUID.randomUUID().toString()).put("key", "stage.forged");
        ((ObjectNode) row.get("owner")).put("slot", "s.z.text");
        ((ArrayNode) forged.get("entries")).add(row);
        final ObjectNode without = (ObjectNode) before.deepCopy();
        ((ArrayNode) without.get("entries")).remove(0);
        for (final ObjectNode attempt : List.of(translated, renamed, free, forged, without)) {
            final HttpTestClient.Answer answer = this.put(this.mira, table, attempt, this.version(table));
            assertThat(answer.status()).as(answer.body()).isBetween(400, 499);
            assertThat(this.content(table)).as("the table").isEqualTo(before);
        }
    }

    @Test
    @DisplayName("rights on the table alone add no line to a scene one may only read, and keep the typed text")
    void tableRightsAddNothing() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        this.write(scene, "s.a.text", "Wait.");
        this.miraMayOnly(StageFixture.ID, "READ");

        final HttpTestClient.Answer added = this.type(this.mira, scene, "s.b.text", "Who is there?", "");
        assertThat(added.status()).as(added.body()).isBetween(400, 499);
        assertThat(added.body()).as("the typed text").contains("Who is there?");
        final HttpTestClient.Answer lineless = this.type(this.mira, scene, "s.zz.text", "A line of my own.", "");
        assertThat(lineless.status()).as(lineless.body()).isBetween(400, 499);
        assertThat(lineless.body()).as("the typed text").contains("A line of my own.");
        assertThat(this.rows(scene)).as("nothing was added").containsOnlyKeys("s.a.text");

        final HttpTestClient.Answer corrected = this.type(this.mira, scene, "s.a.text", "Wait!", "Wait.");
        assertThat(corrected.status()).as("a text of the table they may change: " + corrected.body()).isEqualTo(200);
        assertThat(this.active(scene)).containsEntry("s.a.text", "Wait!");
    }

    @Test
    @DisplayName("a text typed before its line is saved waits outside the game until the save that brings the line")
    void textBeforeItsLine() {
        final String scene = this.scene("Harbor", say("a", "calm"));
        this.write(scene, "s.a.text", "Wait.");
        this.miraMayOnly("core.translation", "READ");

        final HttpTestClient.Answer early = this.type(this.mira, scene, "s.zz.text", "Who is there?", "");
        assertThat(early.status()).as(early.body()).isEqualTo(200);
        assertThat(this.rows(scene).get("s.zz.text")).as("no line has it yet").extracting(Row::text, Row::aside)
                .containsExactly("Who is there?", "slot-gone");
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait."));
        assertThat(this.differences(scene)).isEmpty();

        this.save(scene, say("a", "calm"), say("zz", "end"));
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait."),
                Map.entry("s.zz.text", "Who is there?"));
        assertThat(this.differences(scene)).isEmpty();
    }

    @Test
    @DisplayName("without rights on the table or the scene nothing is written")
    void neitherRight() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        this.write(scene, "s.a.text", "Wait.");
        this.miraMayOnly(StageFixture.ID, "READ");
        this.miraMayOnly("core.translation", "READ");
        for (final String slot : List.of("s.a.text", "s.b.text")) {
            final HttpTestClient.Answer refused = this.type(this.mira, scene, slot, "Mine.", "");
            assertThat(refused.status()).as(refused.body()).isBetween(400, 499);
        }
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait."));
    }

    /**
     * Lets two people write the first texts of a module's documents at the same moment.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("two first texts at the same moment end in one table with both")
    void twoFirstTexts(final long seed) {
        final ChaosRun run = new ChaosRun("two first texts", seed);
        for (int round = 0; round < 6; round++) {
            this.use(this.emptyProject());
            final String harbor = this.scene("Harbor", say("a", "calm"));
            final String tower = this.scene("Tower", say("b", "high"));
            final long pause = run.below(12);
            final List<Callable<Boolean>> tasks = new ArrayList<>();
            tasks.add(() -> this.typedAtLast(this.olga, harbor, "s.a.text", "Wait."));
            tasks.add(() -> {
                Thread.sleep(pause);
                return this.typedAtLast(this.olga, tower, "s.b.text", "Up here.");
            });
            run.step("round " + round + ", the second " + pause + " ms later");
            run.require(run.burst(tasks).equals(List.of(true, true)), () -> "Both were to be stored");
            this.settle();
            run.require(this.active(harbor).equals(Map.of("s.a.text", "Wait.")), () -> "Harbor: "
                    + this.rows(harbor));
            run.require(this.active(tower).equals(Map.of("s.b.text", "Up here.")), () -> "Tower: "
                    + this.rows(tower));
        }
    }

    /**
     * Creates a project of Olga with the modules and no document.
     *
     * @return its path
     */
    @NotNull
    private String emptyProject() {
        final String path = this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Stage "
                + UUID.randomUUID().toString().substring(0, 6)))).location();
        for (final String module : List.of("core.translation", StageFixture.ID)) {
            final HttpTestClient.Answer enabled = this.olga.send("PUT", path + "/modules/" + module, null);
            assertThat(enabled.status()).as(enabled.body()).isLessThan(300);
        }
        return path;
    }

    /**
     * Types a text as the field does: once more when the server says that something came first.
     *
     * @param who   the person
     * @param scene the scene
     * @param slot  the slot
     * @param text  the text
     * @return whether it is stored after at most two tries
     */
    private boolean typedAtLast(@NotNull final HttpTestClient who, @NotNull final String scene,
                                @NotNull final String slot, @NotNull final String text) {
        for (int attempt = 0; attempt < 2; attempt++) {
            if (this.type(who, scene, slot, text, "").status() == 200) {
                return true;
            }
        }
        return false;
    }

    /**
     * Gives Mira an access to a module of the project.
     *
     * @param module the module
     * @param access the access
     */
    private void miraMayOnly(@NotNull final String module, @NotNull final String access) {
        final HttpTestClient.Answer set = this.olga.send("PUT", this.project + "/rules/members/" + this.miraName()
                + "/modules/" + module, HttpTestClient.json(Map.of("access", access)));
        assertThat(set.status()).as(set.body()).isEqualTo(204);
    }

    /**
     * Returns Mira's username, which the server's setup makes of Olga's.
     *
     * @return the username
     */
    @NotNull
    private String miraName() {
        return "mira" + this.account.username().substring("olga".length());
    }

    /**
     * Returns the stored content of a document.
     *
     * @param id the document
     * @return its content
     */
    @NotNull
    private JsonNode content(@NotNull final String id) {
        return this.olga.send("GET", this.project + "/documents/" + id, null).tree().get("content");
    }
}
