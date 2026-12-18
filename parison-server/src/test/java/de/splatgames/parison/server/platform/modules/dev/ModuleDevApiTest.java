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

package de.splatgames.parison.server.platform.modules.dev;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.modules.loading.UiJars;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts the server in development mode, with the Translation module's UI served from a local folder, and checks over
 * real HTTP the module list, the served files and the stream of rebuilds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "parison.dev-mode=true")
@ActiveProfiles({"test", "dev"})
final class ModuleDevApiTest {

    /**
     * The project whose UI build output the server serves.
     */
    private static final Path PROJECT = buildProject();

    /**
     * The bound of every wait for the server.
     */
    private static final long WAIT_SECONDS = Patience.seconds(10);

    /**
     * Reads the events.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Makes user names unique across the tests of the class.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * A browser logged in as the administrator.
     */
    private HttpTestClient http;

    /**
     * The development UIs of the server, to send heartbeats when the test needs them.
     */
    @Autowired
    private ModuleDevUi devUi;

    /**
     * Points the server at the development folder.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void folders(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.dev-ui[core.translation]", () -> DevFolders.uiFolder(PROJECT).toString());
    }

    @BeforeEach
    void connect() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
    }

    @Test
    @DisplayName("the module list reports the UI as served in development mode, under a dev stamp")
    void reportsDevelopment() {
        final JsonNode module = this.translation();

        assertThat(module.get("ui").get("development").booleanValue()).isTrue();
        assertThat(module.get("ui").get("entry").stringValue())
                .matches("/modules/core\\.translation/dev-[0-9]+/entry-1a2b3c4d\\.js");
        assertThat(module.get("warnings").get(0).stringValue()).startsWith("Development mode: the UI is served from ");
    }

    @Test
    @DisplayName("serves the folder's files under the stamp with no-store, and nothing under the module version")
    void servesWithoutCaching() {
        final String entry = this.translation().get("ui").get("entry").stringValue();

        final HttpResponse<String> response = this.http.exchange("GET", entry, Map.of());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(this.http.exchange("GET", "/modules/core.translation/0.1.0/" + UiJars.ENTRY, Map.of())
                .statusCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("announces the current stamp, then a new stamp after the folder changed")
    void streamsRebuilds() throws IOException, InterruptedException, ExecutionException, TimeoutException {
        final HttpResponse<Stream<String>> response = this.http.stream("/dev/modules/events")
                .get(WAIT_SECONDS, TimeUnit.SECONDS);
        try (Stream<String> lines = response.body()) {
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(type ->
                    assertThat(type).startsWith("text/event-stream"));
            final BlockingQueue<String> events = new LinkedBlockingQueue<>();
            Thread.ofVirtual().start(() -> lines.filter(line -> line.startsWith("data:"))
                    .forEach(line -> events.add(line.substring("data:".length()))));

            final JsonNode current = event(events);
            assertThat(current.get("id").stringValue()).isEqualTo("core.translation");
            final String before = current.get("stamp").stringValue();
            assertThat(this.translation().get("ui").get("entry").stringValue()).contains("/" + before + "/");

            Files.writeString(DevFolders.uiFolder(PROJECT).resolve(UiJars.CHUNK), "export const Table = () => "
                    + System.nanoTime() + ";\n", StandardCharsets.UTF_8);

            final JsonNode rebuilt = event(events);
            assertThat(rebuilt.get("id").stringValue()).isEqualTo("core.translation");
            final String after = rebuilt.get("stamp").stringValue();
            assertThat(after).startsWith("dev-").isNotEqualTo(before);
            assertThat(Long.parseLong(after.substring(4))).isGreaterThan(Long.parseLong(before.substring(4)));
            assertThat(this.translation().get("ui").get("entry").stringValue()).contains("/" + after + "/");
            assertThat(this.http.exchange("GET", "/modules/core.translation/" + before + "/" + UiJars.ENTRY,
                    Map.of()).statusCode()).as("the old stamp is gone").isEqualTo(404);
        }
    }

    @Test
    @DisplayName("a session's stream gets heartbeats and ends at the next heartbeat after the session logged out")
    void endsStreamsOfLoggedOutSessions() throws InterruptedException, ExecutionException, TimeoutException {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpResponse<Stream<String>> response = browser.stream("/dev/modules/events")
                .get(WAIT_SECONDS, TimeUnit.SECONDS);
        final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        final CountDownLatch ended = new CountDownLatch(1);
        Thread.ofVirtual().start(() -> {
            try (Stream<String> body = response.body()) {
                body.forEach(lines::add);
            } finally {
                ended.countDown();
            }
        });
        assertThat(lines.poll(WAIT_SECONDS, TimeUnit.SECONDS)).startsWith("data:");

        this.devUi.heartbeat();
        assertThat(nextNonEmpty(lines)).isEqualTo(":heartbeat");
        assertThat(ended.getCount()).as("a live session keeps its stream").isEqualTo(1);
        assertThat(browser.send("DELETE", "/api/v1/session", null).status()).isEqualTo(204);
        this.devUi.heartbeat();

        assertThat(ended.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("the stream ended").isTrue();
    }

    @Test
    @DisplayName("users who are no administrators learn that a folder is served, but not where it lies")
    void hidesTheFolderFromOtherUsers() {
        final HttpTestClient member = this.http.createUser(this.port, "member" + RUN.incrementAndGet());

        final JsonNode warnings = translationOf(member.send("GET", "/api/v1/modules", null).tree())
                .get("warnings");

        assertThat(warnings.get(0).stringValue()).isEqualTo("Development mode: the UI is served from a local folder");
        assertThat(warnings.toString()).doesNotContain(PROJECT.toString());
    }

    @Test
    @DisplayName("an unknown path below dev/ is a 404 problem, never the shell's entry page")
    void reservesDevPaths() {
        final HttpTestClient.Answer unknown = this.http.send("GET", "/dev/unknown", null);

        assertThat(unknown.status()).isEqualTo(404);
        assertThat(unknown.body()).doesNotContain("<html");
    }

    @Test
    @DisplayName("the event stream requires authentication")
    void eventsNeedAuthentication() {
        assertThat(new HttpTestClient(this.port).exchange("GET", "/dev/modules/events", Map.of()).statusCode())
                .isEqualTo(401);
    }

    /**
     * Returns the Translation module from the module list.
     *
     * @return its description
     */
    @NotNull
    private JsonNode translation() {
        return translationOf(this.http.send("GET", "/api/v1/modules", null).tree());
    }

    /**
     * Finds the Translation module in a module list, which lists the Map module as well.
     *
     * @param modules the module list
     * @return the Translation module's description
     * @throws AssertionError if the list does not hold it
     */
    @NotNull
    private static JsonNode translationOf(@NotNull final JsonNode modules) {
        for (final JsonNode module : modules) {
            if ("core.translation".equals(module.get("id").stringValue())) {
                return module;
            }
        }
        throw new AssertionError("The module list holds no core.translation: " + modules);
    }

    /**
     * Waits for the next line of a stream that is not empty.
     *
     * @param lines the lines received so far
     * @return the line
     * @throws InterruptedException if the wait is interrupted
     */
    @NotNull
    private static String nextNonEmpty(@NotNull final BlockingQueue<String> lines) throws InterruptedException {
        while (true) {
            @Nullable final String line = lines.poll(WAIT_SECONDS, TimeUnit.SECONDS);
            if (line == null) {
                throw new AssertionError("No line within " + WAIT_SECONDS + " seconds");
            }
            if (!line.isEmpty()) {
                return line;
            }
        }
    }

    /**
     * Waits for the next event.
     *
     * @param events the event data received so far
     * @return the next event's data
     * @throws InterruptedException if the wait is interrupted
     */
    @NotNull
    private static JsonNode event(@NotNull final BlockingQueue<String> events) throws InterruptedException {
        @Nullable final String data = events.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        if (data == null) {
            throw new AssertionError("No event within " + WAIT_SECONDS + " seconds");
        }
        return MAPPER.readTree(data);
    }

    /**
     * Lays out the project with the standard UI files.
     *
     * @return the project directory
     */
    @NotNull
    private static Path buildProject() {
        try {
            final Path project = Path.of("target", "dev-ui-project").toAbsolutePath();
            final Map<String, byte[]> files = UiJars.standardFiles();
            DevFolders.write(project, files, List.copyOf(files.keySet()));
            return project;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
