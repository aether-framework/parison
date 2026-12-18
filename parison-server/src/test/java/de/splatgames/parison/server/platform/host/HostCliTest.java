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

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.host.service.HostCommands;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks that the recovery commands start without a web server, against a real database file, and print what they
 * did.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HostCliTest {

    @Test
    @DisplayName("only arguments starting with admin select the recovery commands")
    void selectsCommands() {
        assertThat(HostCli.handles(new String[] {"admin", "help"})).isTrue();
        assertThat(HostCli.handles(new String[] {"--server.port=9090"})).isFalse();
        assertThat(HostCli.handles(new String[0])).isFalse();
    }

    @Test
    @DisplayName("the printed command names the jar the server runs from")
    void namesTheJar() {
        assertThat(HostCli.jarName("jar:nested:/srv/parison/parison-server-0.1.0-exec.jar/!BOOT-INF/classes/!/"))
                .isEqualTo("parison-server-0.1.0-exec.jar");
        assertThat(HostCli.jarName("file:/srv/parison/parison-server.jar")).isEqualTo("parison-server.jar");
        assertThat(HostCli.jarName("file:/work/parison-server/target/classes/")).isEqualTo("parison-server.jar");
        assertThat(HostCli.recoveryCommand("erik")).startsWith("java -jar ").endsWith(".jar admin reset-link erik");
    }

    @Test
    @DisplayName("the commands run against the server's database without starting a web server")
    void runsWithoutAWebServer(@NotNull @TempDir final Path directory) {
        final String database = "--spring.datasource.url=jdbc:h2:file:" + directory.resolve("parison")
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH";
        final String modules = "--parison.modules.directory=" + directory.resolve("modules");

        final Run unknown = run("admin", "reset-link", "nobody", database, modules);
        assertThat(unknown.code()).as(unknown.err()).isEqualTo(HostCommands.FAILED);
        assertThat(unknown.err()).isEqualTo("There is no user nobody.\n");

        final Run enable = run("admin", "enable-local-login", database, modules);
        assertThat(enable.code()).as(enable.err()).isEqualTo(HostCommands.OK);
        assertThat(enable.out()).isEqualTo("Everyone with a password could already sign in with it; nothing "
                + "changed.\n");

        final Run wrong = run("admin", "grant-admin", database, modules);
        assertThat(wrong.code()).isEqualTo(HostCommands.USAGE);
        assertThat(wrong.err()).startsWith("admin grant-admin needs exactly one username.\n");

        final Run help = run("admin", database, modules);
        assertThat(help.code()).isEqualTo(HostCommands.OK);
        assertThat(help.out()).isEqualTo(HostCommands.HELP);
    }

    @Test
    @DisplayName("a command leaves the temporary files of a server running beside it alone")
    void keepsTheServersTemporaryFiles(@NotNull @TempDir final Path directory) throws IOException {
        final Path data = directory.resolve("data");
        final Path temporary = Files.createDirectories(data.resolve("tmp"));
        final Path export = Files.writeString(temporary.resolve("parison-1.tmp"), "x");

        final Run link = run("admin", "reset-link", "nobody", "--spring.datasource.url=jdbc:h2:file:"
                + directory.resolve("parison") + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
                "--parison.modules.directory=" + directory.resolve("modules"), "--parison.data-directory=" + data);

        assertThat(link.err()).isEqualTo("There is no user nobody.\n");
        assertThat(export).exists();
    }

    /**
     * Runs a command and keeps what it printed.
     *
     * @param args the command-line arguments
     * @return the exit code and the output
     */
    @NotNull
    private static Run run(@NotNull final String... args) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final int code = HostCli.run(ParisonServerApplication.class, args,
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(code, text(out), text(err));
    }

    /**
     * Returns what was printed, with every line ended by a line feed: the commands end their lines as the platform
     * does.
     *
     * @param printed the printed bytes
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final ByteArrayOutputStream printed) {
        return printed.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
    }

    /**
     * What a command did.
     *
     * @param code the exit code
     * @param out  what it printed to standard output
     * @param err  what it printed to standard error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(int code, @NotNull String out, @NotNull String err) {
    }
}
