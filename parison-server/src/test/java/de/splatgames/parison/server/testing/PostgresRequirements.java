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

package de.splatgames.parison.server.testing;

import de.splatgames.parison.module.api.testing.Patience;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Skips every test of the PostgreSQL run on a machine that cannot start the test server, and says why.
 *
 * <p>The build runs the server tests on H2 and then a selection of them on PostgreSQL. The PostgreSQL run needs the
 * binaries for this platform, which the build provides only on Linux and macOS on amd64 or arm64; {@code tar} with
 * {@code xz}, or a {@code tar} that reads xz itself, to unpack them; {@code /bin/sh} for the shell that owns the
 * server; and a build that does not run as root, since PostgreSQL refuses to. Where one of these is missing, this
 * condition disables every test class of the run with the reason, so the run reports them as skipped, never as passed,
 * and the build output carries one line {@code PostgreSQL tests skipped: <reason>} per test JVM.
 * {@code -Dparison.test.postgres.skip=true} switches the run off the same way, with that as its reason. In the H2 run
 * the condition does nothing; there {@link H2Deferral} asks {@link #missingOnThisPlatform()} the same questions to
 * learn whether the classes it leaves to PostgreSQL will run there, and runs them on H2 when they will not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PostgresRequirements implements ExecutionCondition {

    /**
     * The system property that switches the PostgreSQL run off on request.
     */
    static final String SKIP_PROPERTY = "parison.test.postgres.skip";

    /**
     * Whether the requirements were checked in this JVM.
     */
    private static boolean checked;

    /**
     * The first missing requirement, or {@code null} if all are met; valid once {@link #checked} is set.
     */
    @Nullable
    private static String missing;

    /**
     * Creates the condition; JUnit instantiates it from the service file.
     */
    public PostgresRequirements() {
        // JUnit creates the instance; there is no state to initialize.
    }

    /**
     * Disables the test class or method if the tests run on PostgreSQL and a requirement is missing.
     *
     * @param context the test's context
     * @return enabled, or disabled with the missing requirement
     */
    @NotNull
    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(@NotNull final ExtensionContext context) {
        if (!TestPostgres.enabled()) {
            return ConditionEvaluationResult.enabled("the tests do not run on PostgreSQL");
        }
        return missingRequirement().map(reason -> ConditionEvaluationResult.disabled("PostgreSQL tests skipped: "
                + reason)).orElseGet(() -> ConditionEvaluationResult.enabled("PostgreSQL can run here"));
    }

    /**
     * Returns the first requirement of the PostgreSQL run that this machine misses, checked once per JVM; the first
     * check prints the outcome when one is missing.
     *
     * @return the missing requirement, or empty if all are met
     */
    @NotNull
    static synchronized Optional<String> missingRequirement() {
        if (!checked) {
            missing = check(System.getProperty("os.name", "?"), System.getProperty("os.arch", "?"), true);
            checked = true;
            if (missing != null) {
                System.out.println("PostgreSQL tests skipped: " + missing);
            }
        }
        return Optional.ofNullable(missing);
    }

    /**
     * Returns the first requirement of the PostgreSQL run that this machine misses, judged from outside that run: the
     * binaries are expected for the platforms the build has them for rather than looked up, since the run that unpacks
     * them may not have done so yet. Nothing is printed.
     *
     * @return the missing requirement, or empty if the PostgreSQL run can start its servers here
     */
    @NotNull
    static Optional<String> missingOnThisPlatform() {
        return Optional.ofNullable(check(System.getProperty("os.name", "?"), System.getProperty("os.arch", "?"),
                false));
    }

    /**
     * Tells whether the build provides PostgreSQL binaries for a platform: Linux or macOS on amd64 or arm64.
     *
     * @param os   the operating system's name, as in {@code os.name}
     * @param arch the processor architecture, as in {@code os.arch}
     * @return {@code true} if the build unpacks binaries for it
     */
    static boolean binariesFor(@NotNull final String os, @NotNull final String arch) {
        final String system = os.toLowerCase(Locale.ROOT);
        final boolean known = system.startsWith("linux") || system.startsWith("mac");
        return known && List.of("amd64", "x86_64", "aarch64", "arm64").contains(arch.toLowerCase(Locale.ROOT));
    }

    /**
     * Checks the requirements in order.
     *
     * @param os       the operating system's name
     * @param arch     the processor architecture
     * @param unpacked {@code true} to require the binaries the build unpacked, {@code false} to require only that the
     *                 build has binaries for the platform
     * @return the first missing requirement, or {@code null} if all are met
     */
    @Nullable
    private static String check(@NotNull final String os, @NotNull final String arch, final boolean unpacked) {
        if (Boolean.getBoolean(SKIP_PROPERTY)) {
            return "switched off with -D" + SKIP_PROPERTY + "=true";
        }
        if (os.toLowerCase(Locale.ROOT).startsWith("windows")) {
            return "native Windows has no /bin/sh; run the build in WSL or the dev container to include PostgreSQL";
        }
        if (unpacked ? archives().isEmpty() : !binariesFor(os, arch)) {
            return "there are no PostgreSQL binaries for " + os + " " + arch;
        }
        if (!Files.isExecutable(Path.of("/bin/sh"))) {
            return "this machine has no /bin/sh";
        }
        if (!onPath("tar")) {
            return "this machine has no tar on the PATH to unpack the binaries";
        }
        if (!onPath("xz") && !tarReadsXz()) {
            return "this machine has neither xz on the PATH nor a tar that reads xz itself";
        }
        if (root()) {
            return "the build runs as root, and PostgreSQL refuses to run as root";
        }
        return null;
    }

    /**
     * Lists the {@code .txz} archives the build unpacked for this platform.
     *
     * @return the archives; empty if the build had none for this platform
     */
    @NotNull
    private static List<Path> archives() {
        final String directory = System.getProperty(TestPostgres.ARCHIVE_PROPERTY);
        if (directory == null || !Files.isDirectory(Path.of(directory))) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(Path.of(directory))) {
            return files.filter(file -> file.getFileName().toString().endsWith(".txz")).toList();
        } catch (final IOException exception) {
            return List.of();
        }
    }

    /**
     * Tells whether {@code tar} decompresses xz by itself, as the libarchive {@code tar} of macOS and the BSDs does;
     * GNU {@code tar} calls an {@code xz} program instead.
     *
     * @return {@code true} if {@code tar --version} names libarchive or bsdtar
     */
    private static boolean tarReadsXz() {
        try {
            final Process process = new ProcessBuilder("tar", "--version").redirectErrorStream(true).start();
            final String version = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(Patience.seconds(10), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            final String lower = version.toLowerCase(Locale.ROOT);
            return lower.contains("libarchive") || lower.contains("bsdtar");
        } catch (final IOException exception) {
            return false;
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Tells whether an executable of the name is on the {@code PATH}.
     *
     * @param tool the executable's name
     * @return {@code true} if a directory of the {@code PATH} holds it
     */
    private static boolean onPath(@NotNull final String tool) {
        final String path = System.getenv("PATH");
        if (path == null) {
            return false;
        }
        for (final String directory : Pattern.compile(Pattern.quote(File.pathSeparator)).splitAsStream(path)
                .toList()) {
            if (!directory.isEmpty() && Files.isExecutable(Path.of(directory, tool))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells whether this JVM runs as root: a file it creates below the build directory belongs to user id 0.
     *
     * @return {@code true} if it runs as root; {@code false} if not, or if the system has no Unix user ids
     */
    private static boolean root() {
        try {
            final Path directory = Path.of(System.getProperty(TestPostgres.ROOT_PROPERTY, "target"));
            Files.createDirectories(directory);
            final Path probe = Files.createTempFile(directory, "uid-", ".probe");
            try {
                return Integer.valueOf(0).equals(Files.getAttribute(probe, "unix:uid"));
            } finally {
                Files.delete(probe);
            }
        } catch (final IOException | UnsupportedOperationException | IllegalArgumentException exception) {
            return false;
        }
    }
}
