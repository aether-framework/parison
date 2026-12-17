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

import de.splatgames.parison.server.platform.host.service.HostCommands;
import java.io.PrintStream;
import java.net.URL;
import java.security.CodeSource;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Starts the server's recovery commands instead of the server: {@code java -jar parison-server.jar admin ...}.
 *
 * <p>The commands run in the same jar against the same database and configuration as the server, but start no web
 * server: the application context starts without a servlet container and with lazy beans, so only what the command
 * needs is created, and it is closed when the command ends. Flyway still brings the database up to date first.
 *
 * <p>Logging is reduced to errors, and a failed start is not logged with its stack trace: the command prints one
 * line that says what went wrong instead, and what to do when the built-in database is in use.
 *
 * <p>With the built-in H2 database the server holds the database file open, so the server has to be stopped first;
 * a command that cannot open the database says so. With PostgreSQL the commands run while the server runs, and their
 * changes take effect at once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostCommands
 */
public final class HostCli {

    /**
     * The first argument that selects the recovery commands.
     */
    public static final String COMMAND = "admin";

    /**
     * The name of the jar used in printed commands when the running jar cannot be found.
     */
    private static final String DEFAULT_JAR = "parison-server.jar";

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private HostCli() {
    }

    /**
     * Tells whether the arguments ask for a recovery command rather than the server.
     *
     * @param args the command-line arguments
     * @return {@code true} if the first argument is {@value #COMMAND}
     */
    public static boolean handles(@NotNull final String[] args) {
        return args.length > 0 && COMMAND.equals(args[0]);
    }

    /**
     * Runs a recovery command and returns its exit code.
     *
     * @param application the application class whose configuration the command uses
     * @param args        the command-line arguments, starting with {@value #COMMAND}; arguments of the form
     *                    {@code --name=value} after it configure Spring Boot as for the server
     * @param out         receives what the command did
     * @param err         receives why it failed
     * @return the exit code: {@link HostCommands#OK}, {@link HostCommands#USAGE} or {@link HostCommands#FAILED}
     * @throws NullPointerException if an argument is {@code null}
     */
    public static int run(@NotNull final Class<?> application,
                          @NotNull final String[] args,
                          @NotNull final PrintStream out,
                          @NotNull final PrintStream err) {
        final List<String> words = Arrays.stream(args).skip(1).filter(arg -> !arg.startsWith("--") || arg.equals(
                "--clear-2fa") || arg.equals("--help")).toList();
        final String[] springArgs = Arrays.stream(args).skip(1).filter(arg -> arg.startsWith("--") && arg.contains(
                "=")).toArray(String[]::new);
        final SpringApplication spring = new SpringApplication(Objects.requireNonNull(application, "application"));
        spring.setWebApplicationType(WebApplicationType.NONE);
        spring.setLazyInitialization(true);
        spring.setBannerMode(Banner.Mode.OFF);
        spring.setLogStartupInfo(false);
        spring.setRegisterShutdownHook(false);
        spring.setDefaultProperties(Map.of("logging.level.root", "ERROR",
                "logging.level.org.springframework.boot.SpringApplication", "OFF",
                "logging.level.org.springframework.context", "OFF",
                "parison.host-command", "true"));
        try (ConfigurableApplicationContext context = spring.run(springArgs)) {
            return context.getBean(HostCommands.class).run(words, out, err);
        } catch (final RuntimeException exception) {
            err.println("The command could not run: " + rootMessage(exception));
            if (rootMessage(exception).toLowerCase(Locale.ROOT).contains("locked")
                    || rootMessage(exception).toLowerCase(Locale.ROOT).contains("in use")) {
                err.println("The built-in database is in use by the running server. Stop the server, run the "
                        + "command, and start the server again.");
            }
            return HostCommands.FAILED;
        }
    }

    /**
     * Returns the command that prints a recovery link for an account, as the setup shows it.
     *
     * @param username the account's username
     * @return the command, such as {@code java -jar parison-server-0.1.0.jar admin reset-link erik}
     * @throws NullPointerException if {@code username} is {@code null}
     */
    @NotNull
    public static String recoveryCommand(@NotNull final String username) {
        return "java -jar " + jarName() + " " + COMMAND + " reset-link " + Objects.requireNonNull(username,
                "username");
    }

    /**
     * Returns the file name of the jar the server runs from.
     *
     * @return the name, or {@value #DEFAULT_JAR} if the server does not run from a jar
     */
    @NotNull
    static String jarName() {
        final CodeSource source = HostCli.class.getProtectionDomain().getCodeSource();
        final URL location = source == null ? null : source.getLocation();
        return location == null ? DEFAULT_JAR : jarName(location.toString());
    }

    /**
     * Returns the file name of the outermost jar in a class location.
     *
     * @param location the location, such as {@code jar:nested:/srv/parison-server.jar/!BOOT-INF/classes/!/}
     * @return the name, or {@value #DEFAULT_JAR} if the location names no jar
     */
    @NotNull
    static String jarName(@NotNull final String location) {
        final int end = location.indexOf(".jar");
        if (end < 0) {
            return DEFAULT_JAR;
        }
        final int start = location.lastIndexOf('/', end) + 1;
        final String name = location.substring(start, end + ".jar".length());
        return name.isBlank() || name.contains(" ") ? DEFAULT_JAR : name;
    }

    /**
     * Returns the message of the innermost cause.
     *
     * @param exception the failure
     * @return the message, or the class name without one
     */
    @NotNull
    private static String rootMessage(@NotNull final Throwable exception) {
        final Throwable cause = exception.getCause();
        if (cause != null) {
            return rootMessage(cause);
        }
        final String message = exception.getMessage();
        return message == null ? exception.getClass().getSimpleName() : firstLine(message);
    }

    /**
     * Returns the first line of a text.
     *
     * @param text the text
     * @return the text up to its first line break
     */
    @NotNull
    private static String firstLine(@Nullable final String text) {
        if (text == null) {
            return "";
        }
        final int end = text.indexOf('\n');
        return end < 0 ? text : text.substring(0, end);
    }
}
