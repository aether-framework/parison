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

package de.splatgames.parison.server.identity.profile.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP a person's profile in a project, their preferences per project and in every project, resume
 * points, what an inviter suggests, the 16 KiB limit, namespace ownership and access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:profiles;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class ProfileApiTest {

    /**
     * Makes the user and project names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The shell's header for preference writes.
     */
    private static final Map<String, String> AS_SHELL = Map.of("Parison-Module", "shell");

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The administrator's browser.
     */
    private HttpTestClient admin;

    /**
     * The browser of a member with the role EDITOR.
     */
    private HttpTestClient member;

    /**
     * The member's login name.
     */
    private String memberName;

    /**
     * The path of the project under test.
     */
    private String project;

    @BeforeEach
    void createProject() {
        final int run = RUN.incrementAndGet();
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.project = this.admin.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Profiles " + run))).location();
        this.memberName = "lina" + run;
        this.member = this.admin.createUser(this.port, this.memberName);
        assertThat(this.admin.send("PUT", this.project + "/members/" + this.memberName,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a person who never changed anything has an empty profile with no choice of activities")
    void startsEmpty() {
        final JsonNode profile = this.profile(this.member);

        assertThat(profile.get("activities").isNull()).isTrue();
        assertThat(profile.get("preferences").toString()).isEqualTo("{}");
        assertThat(profile.get("resume").isNull()).isTrue();
        assertThat(profile.get("onboarding").toString())
                .isEqualTo("{\"completedAt\":null,\"asked\":[],\"askedModules\":[]}");
        assertThat(profile.get("suggestion").isNull()).isTrue();
        assertThat(profile.get("updatedAt").isNull()).isTrue();
    }

    @Test
    @DisplayName("onboarding keeps as asked every activity a large project ever offered, beyond what one chooses")
    void keepsWhatALargeProjectAsked() {
        final IntFunction<String> ids = count -> IntStream.range(0, count)
                .mapToObj(i -> "\"acme.m" + (i / 16) + ":work-" + (char) ('a' + i % 16) + "\"")
                .collect(Collectors.joining(",", "[", "]"));
        final String modules = IntStream.range(0, 100).mapToObj(i -> "\"acme.m" + i + "\"")
                .collect(Collectors.joining(",", "[", "]"));

        final HttpTestClient.Answer large = this.member.send("PUT", this.project + "/me/profile",
                "{\"activities\":" + ids.apply(256) + ",\"onboarding\":{\"completed\":true,\"asked\":"
                        + ids.apply(1024) + ",\"askedModules\":" + modules + "}}");

        assertThat(large.status()).as(large.body()).isEqualTo(200);
        assertThat(large.tree().get("activities").size()).isEqualTo(256);
        assertThat(large.tree().get("onboarding").get("asked").size()).isEqualTo(1024);
        assertThat(large.tree().get("onboarding").get("askedModules").size()).isEqualTo(100);
        assertThat(this.member.send("PUT", this.project + "/me/profile",
                "{\"activities\":" + ids.apply(257) + "}").status()).isEqualTo(422);
        assertThat(this.member.send("PUT", this.project + "/me/profile",
                "{\"onboarding\":{\"asked\":" + ids.apply(1025) + "}}").status()).isEqualTo(422);
    }

    @Test
    @DisplayName("activities and onboarding are stored per person, and absent fields stay as they are")
    void storesActivitiesAndOnboarding() {
        final HttpTestClient.Answer changed = this.member.send("PUT", this.project + "/me/profile",
                "{\"activities\":[\"acme.voice:record-voice\",\"acme.voice:record-voice\",\"acme.maps:paint\"],"
                        + "\"onboarding\":{\"completed\":true,\"asked\":[\"acme.voice:record-voice\"]}}");

        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(changed.tree().get("activities").toString())
                .isEqualTo("[\"acme.voice:record-voice\",\"acme.maps:paint\"]");
        final JsonNode onboarding = changed.tree().get("onboarding");
        assertThat(onboarding.get("completedAt").isNull()).isFalse();
        assertThat(onboarding.get("asked").toString()).isEqualTo("[\"acme.voice:record-voice\"]");

        this.member.send("PUT", this.project + "/me/profile", "{\"onboarding\":{\"completed\":true}}");
        final JsonNode again = this.profile(this.member);
        assertThat(again.get("onboarding").get("completedAt")).isEqualTo(onboarding.get("completedAt"));
        assertThat(again.get("activities").toString()).isEqualTo("[\"acme.voice:record-voice\",\"acme.maps:paint\"]");
        assertThat(this.profile(this.admin).get("activities").isNull()).as("another person's profile").isTrue();

        assertThat(this.member.send("PUT", this.project + "/me/profile", "{\"activities\":[\"voice\"]}").status())
                .isEqualTo(422);
        assertThat(this.member.send("PUT", this.project + "/me/profile", "{\"activities\":[]}").tree()
                .get("activities").toString()).isEqualTo("[]");
    }

    @Test
    @DisplayName("a preference change merges keys, null removes one, and the profile carries the result")
    void mergesPreferences() {
        assertThat(this.patch(this.member, "shell", "{\"language\":\"ja\",\"compact\":true}", AS_SHELL).body())
                .isEqualTo("{\"language\":\"ja\",\"compact\":true}");
        assertThat(this.patch(this.member, "shell", "{\"compact\":null,\"zoom\":2}", AS_SHELL).body())
                .isEqualTo("{\"language\":\"ja\",\"zoom\":2}");
        final HttpTestClient.Answer module = this.patch(this.member, "acme.voice", "{\"takes\":[\"a\"]}",
                Map.of("Parison-Module", "acme.voice"));
        assertThat(module.status()).isEqualTo(200);

        assertThat(this.profile(this.member).get("preferences").toString())
                .isEqualTo("{\"acme.voice\":{\"takes\":[\"a\"]},\"shell\":{\"language\":\"ja\",\"zoom\":2}}");
        assertThat(this.profile(this.admin).get("preferences").toString()).isEqualTo("{}");
    }

    @Test
    @DisplayName("a module writes only its own namespace, and a request must name the module")
    void namespacesBelongToTheirModule() {
        assertThat(this.patch(this.member, "acme.voice", "{\"a\":1}", Map.of("Parison-Module", "acme.maps"))
                .status()).isEqualTo(403);
        assertThat(this.patch(this.member, "shell", "{\"a\":1}", Map.of("Parison-Module", "acme.maps")).status())
                .isEqualTo(403);
        assertThat(this.patch(this.member, "acme.voice", "{\"a\":1}", Map.of()).status()).isEqualTo(403);
        assertThat(this.patch(this.member, "Not-A-Module", "{\"a\":1}", Map.of("Parison-Module", "Not-A-Module"))
                .status()).isEqualTo(422);
        assertThat(this.patch(this.member, "shell", "[1]", AS_SHELL).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("a namespace holds at most 16 KiB, and a change beyond it is refused with 413 and stores nothing")
    void limitsTheSize() {
        final String half = "x".repeat(8 * 1024);
        assertThat(this.patch(this.member, "shell", "{\"a\":\"" + half + "\"}", AS_SHELL).status()).isEqualTo(200);

        final HttpTestClient.Answer refused = this.patch(this.member, "shell", "{\"b\":\"" + half + "\"}", AS_SHELL);

        assertThat(refused.status()).isEqualTo(413);
        assertThat(refused.detail()).contains("shell", "16384");
        assertThat(this.profile(this.member).get("preferences").get("shell").has("b")).isFalse();
    }

    @Test
    @DisplayName("preferences for every project are kept apart from those of one project")
    void personPreferences() {
        this.patch(this.member, "shell", "{\"language\":\"ja\"}", AS_SHELL);

        final HttpTestClient.Answer patched = this.member.send("PATCH", "/api/v1/me/preferences/acme.voice",
                "{\"style\":\"pixel\"}", Map.of("Parison-Module", "acme.voice"));

        assertThat(patched.status()).as(patched.body()).isEqualTo(200);
        assertThat(this.member.send("GET", "/api/v1/me/preferences", null).body())
                .isEqualTo("{\"namespaces\":{\"acme.voice\":{\"style\":\"pixel\"}}}");
        assertThat(this.profile(this.member).get("preferences").has("acme.voice")).isFalse();
    }

    @Test
    @DisplayName("the resume point is stored with its time, replaced by the next one, and can be removed")
    void resumePoints() {
        final UUID document = UUID.randomUUID();
        final String point = "{\"module\":\"acme.voice\",\"document\":\"" + document + "\",\"label\":{\"key\":"
                + "\"resume.line\",\"values\":{\"line\":37,\"total\":155}},\"intent\":{\"queue\":\"to-record\"}}";

        final HttpTestClient.Answer stored = this.member.send("PUT", this.project + "/me/profile/resume", point);

        assertThat(stored.status()).as(stored.body()).isEqualTo(200);
        final JsonNode resume = this.profile(this.member).get("resume");
        assertThat(resume.get("module").stringValue()).isEqualTo("acme.voice");
        assertThat(resume.get("document").stringValue()).isEqualTo(document.toString());
        assertThat(resume.get("label").toString())
                .isEqualTo("{\"key\":\"resume.line\",\"values\":{\"line\":37,\"total\":155}}");
        assertThat(resume.get("intent").toString()).isEqualTo("{\"queue\":\"to-record\"}");
        assertThat(resume.get("at").isNull()).isFalse();

        assertThat(this.member.send("PUT", this.project + "/me/profile/resume", "{\"module\":\"acme.voice\","
                + "\"document\":\"" + document + "\"}").status()).as("no label").isEqualTo(422);
        assertThat(this.member.send("PUT", this.project + "/me/profile/resume", "{\"module\":\"x\",\"document\":\""
                + document + "\",\"label\":{\"key\":\"k\"}}").status()).as("no module id").isEqualTo(422);
        assertThat(this.member.send("DELETE", this.project + "/me/profile/resume", null).status()).isEqualTo(200);
        assertThat(this.profile(this.member).get("resume").isNull()).isTrue();
    }

    @Test
    @DisplayName("a label value may be a language the host names in the interface language, and nothing else shaped")
    void hostFormattedLabelValues() {
        final UUID document = UUID.randomUUID();
        final String start = "{\"module\":\"acme.voice\",\"document\":\"" + document + "\",\"label\":{\"key\":"
                + "\"resume.lineIn\",\"values\":{\"line\":3,\"language\":";
        final String end = "}},\"intent\":{}}";

        final HttpTestClient.Answer stored = this.member.send("PUT", this.project + "/me/profile/resume",
                start + "{\"kind\":\"language\",\"tag\":\"pt-BR\"}" + end);

        assertThat(stored.status()).as(stored.body()).isEqualTo(200);
        assertThat(this.profile(this.member).get("resume").get("label").toString()).isEqualTo("{\"key\":"
                + "\"resume.lineIn\",\"values\":{\"line\":3,\"language\":{\"kind\":\"language\",\"tag\":\"pt-BR\"}}}");
        for (final String refused : List.of("{\"kind\":\"date\",\"tag\":\"de\"}",
                "{\"kind\":\"language\",\"tag\":\"de\",\"extra\":1}", "{\"kind\":\"language\",\"tag\":\"d\"}",
                "{\"kind\":\"language\",\"tag\":\"de-" + "x".repeat(40) + "\"}", "{\"kind\":\"language\",\"tag\":1}",
                "{\"kind\":\"language\"}", "[\"de\"]")) {
            final HttpTestClient.Answer answer = this.member.send("PUT", this.project + "/me/profile/resume",
                    start + refused + end);
            assertThat(answer.status()).as(refused).isEqualTo(422);
        }
    }

    @Test
    @DisplayName("an inviter's suggestion reaches the member's profile as a suggestion and stays until replaced")
    void suggestions() {
        final HttpTestClient.Answer invited = this.admin.send("PUT", this.project + "/members/" + this.memberName,
                HttpTestClient.json(Map.of("role", "EDITOR", "suggestion", Map.of("activities",
                        List.of("acme.voice:record-voice"), "language", "ja"))));

        assertThat(invited.status()).as(invited.body()).isEqualTo(200);
        final String expected = "{\"activities\":[\"acme.voice:record-voice\"],\"language\":\"ja\"}";
        assertThat(invited.tree().get("suggestion").toString()).isEqualTo(expected);
        final JsonNode profile = this.profile(this.member);
        assertThat(profile.get("suggestion").toString()).isEqualTo(expected);
        assertThat(profile.get("activities").isNull()).as("a suggestion is no choice").isTrue();

        this.admin.send("PUT", this.project + "/members/" + this.memberName,
                HttpTestClient.json(Map.of("role", "VIEWER")));
        assertThat(this.profile(this.member).get("suggestion").toString()).as("kept").isEqualTo(expected);

        assertThat(this.admin.send("PUT", this.project + "/members/" + this.memberName, HttpTestClient.json(Map.of(
                "role", "VIEWER", "suggestion", Map.of("activities", List.of("record voice"))))).status())
                .isEqualTo(422);
        this.admin.send("PUT", this.project + "/members/" + this.memberName, HttpTestClient.json(Map.of("role",
                "VIEWER", "suggestion", Map.of("activities", List.of()))));
        assertThat(this.profile(this.member).get("suggestion").isNull()).as("removed").isTrue();
    }

    @Test
    @DisplayName("people who are no member get 404 for the profile and the preferences")
    void strangersGet404() {
        final HttpTestClient stranger = this.admin.createUser(this.port, "stranger" + RUN.get());

        assertThat(stranger.send("GET", this.project + "/me/profile", null).status()).isEqualTo(404);
        assertThat(stranger.send("PUT", this.project + "/me/profile", "{\"activities\":[]}").status())
                .isEqualTo(404);
        assertThat(this.patch(stranger, "shell", "{\"a\":1}", AS_SHELL).status()).isEqualTo(404);
        assertThat(stranger.send("PUT", this.project + "/me/profile/resume", "{\"module\":\"acme.voice\","
                + "\"document\":\"" + UUID.randomUUID() + "\",\"label\":{\"key\":\"k\"}}").status()).isEqualTo(404);
    }

    /**
     * Reads a person's profile in the project.
     *
     * @param browser the person's browser
     * @return the profile
     */
    @NotNull
    private JsonNode profile(@NotNull final HttpTestClient browser) {
        final HttpTestClient.Answer answer = browser.send("GET", this.project + "/me/profile", null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Changes a namespace of a person's preferences in the project.
     *
     * @param browser   the person's browser
     * @param namespace the namespace
     * @param body      the change
     * @param headers   the headers, such as the writing module
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer patch(@NotNull final HttpTestClient browser,
                                        @NotNull final String namespace,
                                        @NotNull final String body,
                                        @NotNull final Map<String, String> headers) {
        return browser.send("PATCH", this.project + "/me/preferences/" + namespace, body, headers);
    }
}
