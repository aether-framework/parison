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

package de.splatgames.parison.server.platform.host;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import de.splatgames.parison.module.api.testing.Patience;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks that a server on its default H2 file database keeps what it committed when the operating system stops it
 * with SIGTERM: what was committed before the stop, and what work that was still running commits after the stop
 * began.
 *
 * <p>Only a real process shows this, because the stop runs the JVM's shutdown hooks side by side, Spring's and the
 * database's. The test starts {@link ShutdownProbe} in a JVM of its own, in an empty working directory so the server
 * uses its default database URL, stops it with SIGTERM and then opens the database file itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShutdownDurabilityTest {

    /**
     * How long the probe may take to start and to stop; a server start takes seconds, more on a busy machine.
     */
    private static final Duration BOUND = Patience.of(Duration.ofMinutes(2));

    /**
     * Creates the test; JUnit instantiates it.
     */
    ShutdownDurabilityTest() {
    }

    @Test
    @DisplayName("after SIGTERM the database holds what was committed before and during the shutdown")
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows has no SIGTERM: it ends a process without its "
            + "shutdown hooks")
    void sigtermKeepsCommittedData(@NotNull @TempDir final Path directory)
            throws IOException, InterruptedException, SQLException {
        Files.createDirectories(directory.resolve("modules"));
        final Path log = directory.resolve("probe.log");
        final Process probe = new ProcessBuilder(command())
                .directory(directory.toFile())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        try {
            awaitReady(probe, directory.resolve(ShutdownProbe.READY), log);
            probe.destroy();
            if (!probe.waitFor(BOUND.toMillis(), TimeUnit.MILLISECONDS)) {
                fail("The probe did not stop within %s after SIGTERM:%n%s", BOUND, tail(log));
            }
        } finally {
            probe.destroyForcibly();
        }

        assertThat(settings(directory.resolve("data").resolve("parison")))
                .as(tail(log))
                .contains(ShutdownProbe.BEFORE, ShutdownProbe.DURING);
    }

    /**
     * Builds the command that runs the probe with this JVM's class path.
     *
     * @return the command and its arguments
     */
    @NotNull
    private static List<String> command() {
        final List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-XX:TieredStopAtLevel=1");
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(ShutdownProbe.class.getName());
        command.add("--server.port=0");
        command.add("--parison.modules.shell-manifest=classpath:fixtures/parison-shell.json");
        return command;
    }

    /**
     * Waits until the probe has created its ready file, and fails when it ends or the bound runs out first.
     *
     * @param probe the probe process
     * @param ready the ready file
     * @param log   the probe's output, for the failure message
     * @throws InterruptedException when the wait is interrupted
     * @throws IOException          when the output cannot be read
     */
    private static void awaitReady(@NotNull final Process probe, @NotNull final Path ready, @NotNull final Path log)
            throws InterruptedException, IOException {
        final long deadline = System.nanoTime() + BOUND.toNanos();
        while (!Files.exists(ready)) {
            if (!probe.isAlive()) {
                fail("The probe ended with %d before it was ready:%n%s", probe.exitValue(), tail(log));
            }
            if (System.nanoTime() > deadline) {
                fail("The probe was not ready within %s:%n%s", BOUND, tail(log));
            }
            Thread.sleep(100);
        }
    }

    /**
     * Opens the database file the way the server opens it and reads the names of the server settings.
     *
     * @param database the database file without its extension
     * @return the setting names
     * @throws SQLException when the database cannot be read
     */
    @NotNull
    private static List<String> settings(@NotNull final Path database) throws SQLException {
        final List<String> names = new ArrayList<>();
        try (Connection connection = DriverManager.getConnection("jdbc:h2:file:" + database
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH", "parison", "");
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT name FROM server_setting")) {
            while (rows.next()) {
                names.add(rows.getString(1));
            }
        }
        return names;
    }

    /**
     * Returns the end of the probe's output, which holds the cause when a setting is missing.
     *
     * @param log the probe's output
     * @return the last lines of the output
     * @throws IOException when the output cannot be read
     */
    @NotNull
    private static String tail(@NotNull final Path log) throws IOException {
        final List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
        return String.join("\n", lines.subList(Math.max(0, lines.size() - 60), lines.size()));
    }
}
