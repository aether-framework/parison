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

package de.splatgames.parison.server.content.archive.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.service.RuleService;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The files of a story on a running server: who gets what into the file the browser downloads and into the archive of
 * the project, and what a file says about documents nobody could read.
 *
 * <p>The project has an open point and a point, a character and an arc in a folder only its owner sees. Every text
 * of those contains {@code zzsecret}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:storyexport;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class StoryExportApiTest {

    /**
     * The Story module.
     */
    @NotNull
    private static final String STORY = "core.story";

    /**
     * What every hidden text contains.
     */
    @NotNull
    private static final String SECRET = "zzsecret";

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    /**
     * Finds people.
     */
    @Autowired
    private UserRepository users;

    /**
     * Sets module rules.
     */
    @Autowired
    private RuleService rules;

    /**
     * Breaks stored content.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * The owner's account.
     */
    private UserEntity ownerAccount;

    /**
     * A member who does not see the folder.
     */
    private HttpTestClient member;

    /**
     * The member's login name.
     */
    private String memberName;

    /**
     * The path of the project.
     */
    private String project;

    /**
     * The point everybody sees.
     */
    private String open;

    /**
     * The point in the hidden folder.
     */
    private String hidden;

    /**
     * Creates the test class.
     */
    StoryExportApiTest() {
        // JUnit instantiates it.
    }

    /**
     * Creates the project, its member, its folder and its story.
     */
    @BeforeEach
    void createStory() {
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "olga" + run);
        this.memberName = "mira" + run;
        this.member = admin.createUser(this.port, this.memberName);
        this.ownerAccount = this.users.findByUsername("olga" + run).orElseThrow();
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Tale")))
                .location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc", STORY)) {
            assertThat(this.owner.send("PUT", this.project + "/modules/" + module, null).status()).as(module)
                    .isLessThan(300);
        }
        assertThat(this.owner.send("PUT", this.project + "/members/" + this.memberName,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        final JsonNode folder = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Ending"))).tree();
        final String folderId = folder.get("id").asString();
        assertThat(this.owner.send("PUT", this.project + "/folders/" + folderId + "/access",
                HttpTestClient.json(Map.of("view", Map.of("restricted", true, "teams", List.of(), "people",
                        List.of()), "version", folder.path("version").asLong(0)))).status()).isEqualTo(200);

        final String character = this.create("core.npc", "character", SECRET + " queen", folderId);
        this.create(STORY, "story", "Story", null);
        this.open = this.create(STORY, "point", "Open point", null);
        this.write(this.open, "Open | point", "She arrives.", character);
        this.hidden = this.create(STORY, "point", SECRET + " point", folderId);
        this.write(this.hidden, SECRET + " title", SECRET + " summary", character);
        this.create(STORY, "arc", SECRET + " arc", folderId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pitch", "bible", "status"})
    @DisplayName("a file holds what the person sees, and not a word of the hidden folder")
    void fileHoldsWhatThePersonSees(@NotNull final String file) {
        final JsonNode members = this.file(this.member, file, "en");

        assertThat(members.toString()).doesNotContain(SECRET, this.hidden, this.open);
        assertThat(members.get("text").stringValue())
                .contains("_This file holds what the person who exported it may see._");
        assertThat(this.file(this.member, file, "en")).as("written again").isEqualTo(members);
    }

    @Test
    @DisplayName("the bible shows its owner the hidden folder too, and everybody the open point")
    void bibleShowsTheOwnerEverything() {
        assertThat(this.file(this.owner, "bible", "en").get("text").stringValue())
                .contains("Open \\| point", "She arrives.", SECRET + " title", SECRET + " summary");

        assertThat(this.file(this.member, "bible", "de").get("text").stringValue())
                .contains("# Story-Bibel", "Open \\| point", "She arrives.");
    }

    @Test
    @DisplayName("the archive holds the same three files, for a member without the hidden folder")
    void archiveHoldsWhatThePersonSees() {
        final String formats = "{\"profile\":{\"core.story:story\":[\"all\"]}}";

        final HttpTestClient.Download archive = this.member.download("POST", this.project + "/export", formats);
        assertThat(archive.status()).as(archive.status() == 200 ? "" : new String(archive.body(),
                StandardCharsets.UTF_8)).isEqualTo(200);
        final Map<String, byte[]> files = LayoutImportApiTest.unzip(archive.body());

        for (final String name : List.of("pitch", "story-bible", "status")) {
            final List<String> found = files.entrySet().stream().filter(entry -> entry.getKey().endsWith(name + ".md"))
                    .map(entry -> new String(entry.getValue(), StandardCharsets.UTF_8)).toList();
            assertThat(found).as(name + " in " + files.keySet()).hasSize(1);
            assertThat(found.getFirst()).startsWith("# ").doesNotContain(SECRET, this.hidden);
        }
        final String bible = this.file(this.member, "bible", "en").get("text").stringValue();
        assertThat(files.values().stream().filter(bytes -> bytes != null)
                .map(bytes -> new String(bytes, StandardCharsets.UTF_8))).as("the same bytes as the download")
                .contains(bible);
    }

    @Test
    @DisplayName("a point nobody can read is counted as missing and never left out in silence")
    void unreadablePointIsCounted() {
        assertThat(this.file(this.member, "bible", "en").get("text").stringValue())
                .doesNotContain("Moments that could not be read");
        this.jdbc.update("update document set content = '{\"title\":7}' where id = ?", UUID.fromString(this.open));

        // A pitch has no moments in it, so it lacks none.
        assertThat(this.file(this.member, "pitch", "en").get("complete").booleanValue()).isTrue();
        for (final String name : List.of("bible", "status")) {
            final JsonNode file = this.file(this.member, name, "en");
            assertThat(file.get("complete").booleanValue()).as(name).isFalse();
            assertThat(file.get("text").stringValue()).as(name).contains("**This file is not complete:**",
                    "- Moments that could not be read: 1").doesNotContain("Open", this.open, SECRET);
        }
        assertThat(this.file(this.member, "status", "en").get("text").stringValue())
                .contains("Not checked, because not everything could be read.");
    }

    @Test
    @DisplayName("who may not read the module gets no file, and who may not read the characters none of their names")
    void moduleRulesHold() {
        this.rules.setModuleAccess(Actor.of(this.ownerAccount), this.rules.memberWay(this.projectId(),
                this.memberName), "core.npc", ModuleAccess.NONE);
        assertThat(this.file(this.member, "bible", "en").toString()).contains("She arrives.").doesNotContain(SECRET);

        this.rules.setModuleAccess(Actor.of(this.ownerAccount), this.rules.memberWay(this.projectId(),
                this.memberName), STORY, ModuleAccess.NONE);
        final HttpTestClient.Answer refused = this.export(this.member, "bible", "en");
        assertThat(refused.status()).isGreaterThanOrEqualTo(400);
        assertThat(refused.body()).doesNotContain("She arrives.", SECRET);
    }

    @Test
    @DisplayName("an unknown file is refused in words")
    void unknownFileIsRefused() {
        final HttpTestClient.Answer refused = this.export(this.owner, "novel", "en");

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.body()).contains("The story can be exported as");
    }

    /**
     * Returns the id of the project.
     *
     * @return the id
     */
    @NotNull
    private UUID projectId() {
        return UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
    }

    /**
     * Writes a file as the browser asks for it.
     *
     * @param who      the person
     * @param file     the name of the file
     * @param language the language
     * @return the file
     */
    @NotNull
    private JsonNode file(@NotNull final HttpTestClient who, @NotNull final String file,
                          @NotNull final String language) {
        final HttpTestClient.Answer answer = this.export(who, file, language);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree().get("output");
    }

    /**
     * Asks for a file.
     *
     * @param who      the person
     * @param file     the name of the file
     * @param language the language
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer export(@NotNull final HttpTestClient who, @NotNull final String file,
                                         @NotNull final String language) {
        return who.send("POST", this.project + "/modules/core.story/actions/story_export", HttpTestClient.json(
                Map.of("version", 1, "input", Map.of("file", file, "language", language, "changed", List.of()))));
    }

    /**
     * Creates a document as the owner.
     *
     * @param module the module
     * @param type   the type
     * @param name   the name
     * @param folder the folder, or {@code null} for the top
     * @return the id
     */
    @NotNull
    private String create(@NotNull final String module, @NotNull final String type, @NotNull final String name,
                          @Nullable final String folder) {
        final Map<String, Object> body = new LinkedHashMap<>(Map.of("module", module, "type", type, "name", name));
        if (folder != null) {
            body.put("folder", folder);
        }
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }

    /**
     * Writes a point with one character.
     *
     * @param point     the point's id
     * @param title     the title
     * @param summary   what happens
     * @param character the character's id
     */
    private void write(@NotNull final String point, @NotNull final String title, @NotNull final String summary,
                       @NotNull final String character) {
        final String path = this.project + "/documents/" + point;
        final JsonNode document = this.owner.send("GET", path, null).tree();
        final ObjectNode content = (ObjectNode) document.get("content").deepCopy();
        content.put("title", title).put("summary", summary);
        final ArrayNode people = content.putArray("people");
        people.addObject().put("id", "c1").putObject("character").putObject("character").put("document", character);
        final HttpTestClient.Answer saved = this.owner.send("PUT", path + "/content", HttpTestClient.json(Map.of(
                "dataVersion", document.get("summary").get("dataVersion").intValue(), "content", content, "version",
                document.get("summary").get("version").longValue())));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }
}
