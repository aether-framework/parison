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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleProperties;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.loading.ModuleScanner;
import de.splatgames.parison.server.platform.modules.loading.UiJars;
import de.splatgames.parison.server.platform.modules.ui.ShellManifests;
import de.splatgames.parison.server.platform.modules.ui.UiBundle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;

/**
 * Tests how {@link ModuleDevUi} is switched on, which folders it accepts, and how it builds and rebuilds the index of
 * a development folder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleDevUiTest {

    /**
     * The module served from the folders.
     */
    private static final ModuleId TRANSLATION_ID = ModuleId.of("core.translation");

    /**
     * A clock that never moves, so stamps only grow because the development UIs make them grow.
     */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-26T10:00:00Z"), ZoneOffset.UTC);

    /**
     * The directory of the test.
     */
    @TempDir
    Path directory;

    /**
     * The modules directory with the Translation module.
     */
    private Path modules;

    /**
     * The installed modules.
     */
    private ModuleRegistry registry;

    /**
     * The development UIs created by a test, closed after it.
     */
    private final List<ModuleDevUi> created = new ArrayList<>();

    @BeforeEach
    void install() throws IOException {
        this.modules = Files.createDirectory(this.directory.resolve("modules"));
        Files.copy(UiJars.TRANSLATION, this.modules.resolve("translation.jar"));
        this.registry = ModuleScanner.scan(this.modules, ShellManifests.load(
                new ClassPathResource("fixtures/parison-shell.json")), Set.of());
    }

    @AfterEach
    void close() {
        this.created.forEach(ModuleDevUi::close);
        this.registry.close();
    }

    @Test
    @DisplayName("development mode needs both the profile dev and parison.dev-mode=true")
    void needsBothSwitches() {
        assertThat(ModuleDevUi.enabled(new MockEnvironment())).isFalse();
        final MockEnvironment profileOnly = new MockEnvironment();
        profileOnly.setActiveProfiles("dev");
        assertThat(ModuleDevUi.enabled(profileOnly)).isFalse();
        assertThat(ModuleDevUi.enabled(new MockEnvironment().withProperty("parison.dev-mode", "true"))).isFalse();
        final MockEnvironment switchedOff = new MockEnvironment().withProperty("parison.dev-mode", "false");
        switchedOff.setActiveProfiles("dev");
        assertThat(ModuleDevUi.enabled(switchedOff)).isFalse();
        final MockEnvironment both = new MockEnvironment().withProperty("parison.dev-mode", "true");
        both.setActiveProfiles("test", "dev");
        assertThat(ModuleDevUi.enabled(both)).isTrue();
    }

    @Test
    @DisplayName("outside development mode a configured folder is ignored and the jar's UI stays")
    void ignoresFoldersWhenOff() throws IOException {
        final Path folder = DevFolders.write(this.directory.resolve("project"), UiJars.standardFiles(),
                List.copyOf(UiJars.standardFiles().keySet()));

        final ModuleDevUi devUi = this.create(false, folder);

        assertThat(devUi.active()).isFalse();
        assertThat(this.translation().ui()).isNotNull();
        assertThat(devUi.uiOf(this.translation())).isSameAs(this.translation().ui());
        assertThat(devUi.warningsOf(this.translation(), true)).isEmpty();
        assertThatThrownBy(() -> devUi.subscribe("session a", () -> true)).isInstanceOf(ApiException.class)
                .hasMessage("No module UI is served in development mode");
    }

    @Test
    @DisplayName("builds the index from the descriptor only, so a stale file in the folder is never served")
    void indexesListedFilesOnly() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Map<String, byte[]> onDisk = new LinkedHashMap<>(files);
        onDisk.put("chunks/Stale-00000000.js", UiJars.bytes("export const stale = true;"));
        final Path folder = DevFolders.write(this.directory.resolve("project"), onDisk, List.copyOf(files.keySet()));

        final ModuleDevUi devUi = this.create(true, folder);

        final UiBundle bundle = devUi.uiOf(this.translation());
        assertThat(devUi.active()).isTrue();
        assertThat(bundle).isNotNull();
        assertThat(bundle.development()).isTrue();
        assertThat(bundle.stamp()).isEqualTo("dev-" + CLOCK.millis());
        assertThat(bundle.files()).containsOnlyKeys(UiJars.CHUNK, UiJars.ENTRY, UiJars.ICON, UiJars.STYLE);
        assertThat(bundle.find("chunks/Stale-00000000.js")).isNull();
        assertThat(bundle.info().entry()).isEqualTo("/modules/core.translation/dev-" + CLOCK.millis() + "/"
                + UiJars.ENTRY);
        assertThat(bundle.info().development()).isTrue();
        assertThat(devUi.warningsOf(this.translation(), true))
                .containsExactly("Development mode: the UI is served from " + folder.toRealPath());
    }

    @Test
    @DisplayName("a rebuild after a change gets a later stamp; one without a change keeps the stamp")
    void rebuildsOnChange() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path folder = DevFolders.write(this.directory.resolve("project"), files, List.copyOf(files.keySet()));
        final ModuleDevUi devUi = this.create(true, folder);
        final String first = Objects.requireNonNull(devUi.uiOf(this.translation())).stamp();

        assertThat(devUi.rebuild(TRANSLATION_ID)).isFalse();
        assertThat(Objects.requireNonNull(devUi.uiOf(this.translation())).stamp()).isEqualTo(first);

        Files.writeString(folder.resolve(UiJars.CHUNK), "export const Table = () => 2;\n");
        assertThat(devUi.rebuild(TRANSLATION_ID)).isTrue();

        final UiBundle rebuilt = Objects.requireNonNull(devUi.uiOf(this.translation()));
        assertThat(rebuilt.stamp()).isEqualTo("dev-" + (CLOCK.millis() + 1));
        assertThat(new String(rebuilt.find(UiJars.CHUNK).resource().getContentAsByteArray(),
                StandardCharsets.UTF_8)).isEqualTo("export const Table = () => 2;\n");
    }

    @Test
    @DisplayName("a failed rebuild keeps the previous index and reports the problem")
    void keepsIndexOnFailedRebuild() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path project = this.directory.resolve("project");
        final Path folder = DevFolders.write(project, files, List.copyOf(files.keySet()));
        final ModuleDevUi devUi = this.create(true, folder);
        final UiBundle before = devUi.uiOf(this.translation());
        final List<String> listed = new ArrayList<>(files.keySet());
        listed.add("chunks/Missing-00000000.js");
        DevFolders.writeDescriptor(project, listed);

        assertThat(devUi.rebuild(TRANSLATION_ID)).isFalse();

        assertThat(devUi.uiOf(this.translation())).isSameAs(before);
        assertThat(devUi.warningsOf(this.translation(), true)).last().isEqualTo("The latest rebuild of the "
                + "development UI "
                + "failed: The bundle descriptor lists chunks/Missing-00000000.js, which is missing from "
                + folder.toRealPath());
    }

    @Test
    @DisplayName("refuses a listed file reached through a symbolic link")
    void refusesSymlinkedFiles() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Map<String, byte[]> withoutChunk = new LinkedHashMap<>(files);
        withoutChunk.remove(UiJars.CHUNK);
        final Path folder = DevFolders.write(this.directory.resolve("project"), withoutChunk,
                List.copyOf(files.keySet()));
        final Path secret = Files.writeString(this.directory.resolve("secret.js"), "export const secret = 1;");
        Files.createDirectories(folder.resolve("chunks"));
        Files.createSymbolicLink(folder.resolve(UiJars.CHUNK), secret);

        final ModuleDevUi devUi = this.create(true, folder);

        assertThat(devUi.uiOf(this.translation())).isNull();
        assertThat(devUi.warningsOf(this.translation(), true)).last().asString().startsWith("The latest rebuild of the "
                + "development UI failed: The development UI file chunks/Table-9c0d1e2f.js is reached through the "
                + "symbolic link ");
    }

    @Test
    @DisplayName("refuses a symbolic link as the folder, a missing folder and an invalid module id")
    void refusesInvalidSettings() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path folder = DevFolders.write(this.directory.resolve("project"), files, List.copyOf(files.keySet()));
        final Path link = Files.createSymbolicLink(this.directory.resolve("link"), folder);

        assertThatThrownBy(() -> this.create(true, link)).isInstanceOf(IllegalStateException.class)
                .hasMessage("The development UI folder " + link + " of core.translation is a symbolic link; name "
                        + "the folder itself");
        assertThatThrownBy(() -> this.create(true, this.directory.resolve("absent")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The development UI folder " + this.directory.resolve("absent") + " of core.translation "
                        + "does not exist; build the module's UI first");
        assertThatThrownBy(() -> ModuleDevUi.create(true, new ModuleProperties(this.modules, List.of(),
                Map.of("Translation", folder), "classpath:none"), this.registry, CLOCK, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("parison.modules.dev-ui names \"Translation\", which is not a valid module id");
    }

    @Test
    @DisplayName("stops the start when a development folder lies inside the modules directory")
    void refusesFoldersInsideModules() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path folder = DevFolders.write(this.modules.resolve("project"), files, List.copyOf(files.keySet()));

        assertThatThrownBy(() -> this.create(true, folder)).isInstanceOf(IllegalStateException.class)
                .hasMessage("The development UI folder " + folder + " of core.translation lies inside the modules "
                        + "directory " + this.modules.toRealPath() + "; serve UIs only from a module's build output");
    }

    @Test
    @DisplayName("runs the same scans as for a jar, so a bundled React is refused")
    void scansDevelopmentFolders() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        files.put(UiJars.CHUNK, UiJars.bytes("const i = { __CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_"
                + "UPGRADE: {} }; Symbol.for(\"react.transitional.element\");"));
        final Path folder = DevFolders.write(this.directory.resolve("project"), files, List.copyOf(files.keySet()));

        final ModuleDevUi devUi = this.create(true, folder);

        assertThat(devUi.uiOf(this.translation())).isNull();
        assertThat(devUi.warningsOf(this.translation(), true)).last().asString()
                .contains("contains its own copy of React");
    }

    @Test
    @DisplayName("ignores a folder of a module that is not installed")
    void ignoresUninstalledModules() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path folder = DevFolders.write(this.directory.resolve("project"), files, List.copyOf(files.keySet()));

        final ModuleDevUi devUi = this.track(ModuleDevUi.create(true, new ModuleProperties(this.modules, List.of(),
                Map.of("acme.absent", folder), "classpath:none"), this.registry, CLOCK, false));

        assertThat(devUi.active()).isFalse();
    }

    @Test
    @DisplayName("finds the descriptor beside the classes directory, and closing twice is harmless")
    void findsDescriptorAndClosesIdempotently() throws IOException {
        assertThat(ModuleDevUi.descriptorOf(Path.of("/work/p/target/classes/META-INF/parison/ui")))
                .isEqualTo(Path.of("/work/p/target/parison-ui/bundle.json"));
        final Map<String, byte[]> files = UiJars.standardFiles();
        final ModuleDevUi devUi = this.create(true, DevFolders.write(this.directory.resolve("project"), files,
                List.copyOf(files.keySet())));

        devUi.close();
        devUi.close();

        assertThatThrownBy(() -> devUi.subscribe("session a", () -> true)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("stamps keep growing when the clock goes back between rebuilds")
    void stampsGrowWhenTheClockGoesBack() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path folder = DevFolders.write(this.directory.resolve("project"), files, List.copyOf(files.keySet()));
        final SettableClock clock = new SettableClock(5_000);
        final ModuleDevUi devUi = this.create(true, folder, clock);
        assertThat(Objects.requireNonNull(devUi.uiOf(this.translation())).stamp()).isEqualTo("dev-5000");

        clock.set(1_000);
        Files.writeString(folder.resolve(UiJars.CHUNK), "export const Table = () => 3;\n");
        assertThat(devUi.rebuild(TRANSLATION_ID)).isTrue();
        final String second = Objects.requireNonNull(devUi.uiOf(this.translation())).stamp();
        clock.set(5_001);
        Files.writeString(folder.resolve(UiJars.CHUNK), "export const Table = () => 4;\n");
        assertThat(devUi.rebuild(TRANSLATION_ID)).isTrue();

        assertThat(second).isEqualTo("dev-5001");
        assertThat(Objects.requireNonNull(devUi.uiOf(this.translation())).stamp()).isEqualTo("dev-5002");
    }

    @Test
    @DisplayName("only administrators see the folder's path and why a rebuild failed")
    void hidesPathsFromOtherUsers() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path project = this.directory.resolve("project");
        final Path folder = DevFolders.write(project, files, List.copyOf(files.keySet()));
        final ModuleDevUi devUi = this.create(true, folder);
        final List<String> listed = new ArrayList<>(files.keySet());
        listed.add("chunks/Missing-00000000.js");
        DevFolders.writeDescriptor(project, listed);
        devUi.rebuild(TRANSLATION_ID);

        assertThat(devUi.warningsOf(this.translation(), false)).containsExactly("Development mode: the UI is served "
                + "from a local folder", "The latest rebuild of the development UI failed; an administrator sees why");
        assertThat(String.join(" ", devUi.warningsOf(this.translation(), true))).contains(folder.toRealPath()
                .toString());
    }

    @Test
    @DisplayName("refuses a folder that is no UI build output, so the descriptor is never looked for above it")
    void refusesShallowFolders() throws IOException {
        final Path shallow = Files.createDirectories(this.directory.resolve("ui"));
        final Path other = Files.createDirectories(this.directory.resolve("project/target/classes/ui"));

        assertThatThrownBy(() -> this.create(true, shallow)).isInstanceOf(IllegalStateException.class)
                .hasMessage("The development UI folder " + shallow + " of core.translation is no UI build output; "
                        + "name the folder <project>/target/classes/META-INF/parison/ui, beside which the build "
                        + "writes target/parison-ui/bundle.json");
        assertThatThrownBy(() -> this.create(true, other)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ModuleDevUi.descriptorOf(Path.of("/ui")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ModuleDevUi.descriptorOf(Path.of("/classes/META-INF/parison/ui")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("refuses a descriptor in a linked directory and a descriptor above its size limit")
    void refusesLinkedAndOversizedDescriptors() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path project = this.directory.resolve("project");
        final Path folder = DevFolders.write(project, files, List.copyOf(files.keySet()));
        final Path elsewhere = Files.createDirectories(this.directory.resolve("elsewhere"));
        Files.move(project.resolve("target/parison-ui"), elsewhere.resolve("parison-ui"));
        Files.createSymbolicLink(project.resolve("target/parison-ui"), elsewhere.resolve("parison-ui"));
        final Path large = this.directory.resolve("large");
        final Path largeFolder = DevFolders.write(large, files, List.copyOf(files.keySet()));
        final Path descriptor = large.resolve("target/parison-ui/bundle.json");
        Files.writeString(descriptor, Files.readString(descriptor) + " ".repeat(ModuleDevUi.MAX_DESCRIPTOR_BYTES));

        final ModuleDevUi linked = this.create(true, folder);
        final ModuleDevUi oversized = this.create(true, largeFolder);

        assertThat(linked.uiOf(this.translation())).isNull();
        assertThat(linked.warningsOf(this.translation(), true)).last().asString().endsWith("parison-ui of the bundle "
                + "descriptor is a symbolic link");
        assertThat(oversized.uiOf(this.translation())).isNull();
        assertThat(oversized.warningsOf(this.translation(), true)).last().asString().endsWith("is larger than "
                + ModuleDevUi.MAX_DESCRIPTOR_BYTES + " bytes");
    }

    @Test
    @DisplayName("allows 16 subscriptions per owner and 256 in all, and answers more with 429")
    void limitsSubscriptions() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final ModuleDevUi devUi = this.create(true, DevFolders.write(this.directory.resolve("project"), files,
                List.copyOf(files.keySet())));
        for (int index = 0; index < ModuleDevUi.MAX_SUBSCRIPTIONS_PER_OWNER; index++) {
            devUi.subscribe("session a", () -> true);
        }

        assertThatThrownBy(() -> devUi.subscribe("session a", () -> true)).isInstanceOf(ApiException.class)
                .extracting(exception -> ((ApiException) exception).status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        for (int index = devUi.subscriptions(); index < ModuleDevUi.MAX_SUBSCRIPTIONS; index++) {
            devUi.subscribe("session " + index, () -> true);
        }
        assertThat(devUi.subscriptions()).isEqualTo(ModuleDevUi.MAX_SUBSCRIPTIONS);
        assertThatThrownBy(() -> devUi.subscribe("session b", () -> true)).isInstanceOf(ApiException.class)
                .hasMessageContaining("256");
    }

    @Test
    @DisplayName("a heartbeat keeps live subscriptions and ends those whose owner is gone")
    void heartbeatEndsGoneOwners() throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final ModuleDevUi devUi = this.create(true, DevFolders.write(this.directory.resolve("project"), files,
                List.copyOf(files.keySet())));
        final AtomicBoolean loggedIn = new AtomicBoolean(true);
        devUi.subscribe("session a", loggedIn::get);
        devUi.subscribe("session b", () -> {
            throw new IllegalStateException("The session store is down");
        });
        devUi.subscribe("session c", () -> true);

        devUi.heartbeat();
        assertThat(devUi.subscriptions()).as("a failing check ends that subscription only").isEqualTo(2);
        loggedIn.set(false);
        devUi.heartbeat();

        assertThat(devUi.subscriptions()).isEqualTo(1);
        devUi.subscribe("session a", () -> true);
        assertThat(devUi.subscriptions()).as("the ended subscriptions no longer count").isEqualTo(2);
    }

    /**
     * Creates development UIs that serve the Translation module from a folder, without a watcher.
     *
     * @param enabled whether development mode is on
     * @param folder  the folder
     * @return the development UIs, closed after the test
     * @throws IOException if the folder cannot be resolved
     */
    @NotNull
    private ModuleDevUi create(final boolean enabled, @NotNull final Path folder) throws IOException {
        return this.create(enabled, folder, CLOCK);
    }

    /**
     * Creates development UIs that serve the Translation module from a folder with a clock, without a watcher.
     *
     * @param enabled whether development mode is on
     * @param folder  the folder
     * @param clock   the source of stamps
     * @return the development UIs, closed after the test
     * @throws IOException if the folder cannot be resolved
     */
    @NotNull
    private ModuleDevUi create(final boolean enabled, @NotNull final Path folder, @NotNull final Clock clock)
            throws IOException {
        return this.track(ModuleDevUi.create(enabled, new ModuleProperties(this.modules, List.of(),
                Map.of("core.translation", folder), "classpath:none"), this.registry, clock, false));
    }

    /**
     * Remembers development UIs to close after the test.
     *
     * @param devUi the development UIs
     * @return {@code devUi}
     */
    @NotNull
    private ModuleDevUi track(@NotNull final ModuleDevUi devUi) {
        this.created.add(devUi);
        return devUi;
    }

    /**
     * Returns the installed Translation module.
     *
     * @return the module
     */
    @NotNull
    private InstalledModule translation() {
        return this.registry.find(TRANSLATION_ID).orElseThrow();
    }

    /**
     * A clock the test sets, forwards or backwards.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SettableClock extends Clock {

        /**
         * The current time in milliseconds.
         */
        @NotNull
        private final AtomicLong millis;

        /**
         * Creates the clock.
         *
         * @param millis the initial time in milliseconds
         */
        SettableClock(final long millis) {
            this.millis = new AtomicLong(millis);
        }

        /**
         * Sets the time.
         *
         * @param value the new time in milliseconds
         */
        void set(final long value) {
            this.millis.set(value);
        }

        /**
         * Returns UTC.
         *
         * @return UTC
         */
        @NotNull
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        /**
         * Returns this clock, whose zone does not matter for stamps.
         *
         * @param zone the zone, ignored
         * @return this clock
         */
        @NotNull
        @Override
        public Clock withZone(@NotNull final ZoneId zone) {
            return this;
        }

        /**
         * Returns the current time.
         *
         * @return the instant of the set milliseconds
         */
        @NotNull
        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(this.millis.get());
        }

        /**
         * Returns the current time in milliseconds.
         *
         * @return the set milliseconds
         */
        @Override
        public long millis() {
            return this.millis.get();
        }
    }
}
