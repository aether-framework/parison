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

import java.lang.reflect.AnnotatedElement;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;

/**
 * Leaves the SQL-heavy test classes to the PostgreSQL run of the same build, so the H2 run does not run them a second
 * time, and runs them on H2 wherever PostgreSQL cannot.
 *
 * <p>The build runs every server test on H2 and the SQL-heavy ones on PostgreSQL, side by side. In the H2 run the
 * build names those classes in {@value #DEFERRED_PROPERTY}, in the same patterns as the PostgreSQL run's selection
 * {@value #POSTGRES_TESTS_PROPERTY}; this condition disables a class that matches both, so the run reports it as
 * skipped with the reason. It stays enabled, and the class runs on H2, when
 * <ul>
 *   <li>{@value #FULL_PROPERTY} is {@code true}: the long run covers every class on both databases;</li>
 *   <li>the PostgreSQL run cannot start its servers here or is switched off (the same requirements
 *       {@link PostgresRequirements} checks there), so no class goes untested; the first such class prints one line
 *       {@code H2 runs the PostgreSQL selection as well: <reason>} per test JVM;</li>
 *   <li>the class is outside the PostgreSQL run's selection, as when that selection is narrowed on the command line;
 *       </li>
 *   <li>the test holds on H2 only and says so with {@code @DisabledIfSystemProperty} on
 *       {@code parison.test.database} matching {@code postgresql}: the class, or the method (its class then stays
 *       enabled, and only its other methods are left to PostgreSQL);</li>
 *   <li>a pattern uses a form this condition does not read ({@code %regex[...]}, {@code !}, {@code #method}); then no
 *       class is deferred at all.</li>
 * </ul>
 * In the PostgreSQL run, and wherever {@value #DEFERRED_PROPERTY} is absent or blank (the build leaves it empty when
 * {@code -Dtest} selects the tests), the condition enables everything. It is found through JUnit's extension
 * auto-detection, which both runs turn on.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class H2Deferral implements ExecutionCondition {

    /**
     * The system property with the patterns of the classes the H2 run leaves to PostgreSQL.
     */
    static final String DEFERRED_PROPERTY = "parison.test.h2.deferred";

    /**
     * The system property with the PostgreSQL run's selection of test classes.
     */
    static final String POSTGRES_TESTS_PROPERTY = "parison.test.postgres.tests";

    /**
     * The system property that makes the H2 run run every class.
     */
    static final String FULL_PROPERTY = "parison.test.h2.full";

    /**
     * Whether the line about the PostgreSQL selection running on H2 was printed in this JVM.
     */
    private static boolean announced;

    /**
     * Creates the condition; JUnit instantiates it from the service file.
     */
    public H2Deferral() {
        // JUnit creates the instance; there is no state to initialize.
    }

    /**
     * Disables a test class of the H2 run that the PostgreSQL run of the same build covers.
     *
     * @param context the test's context
     * @return enabled, or disabled with the reason
     */
    @NotNull
    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(@NotNull final ExtensionContext context) {
        if (TestPostgres.enabled() || context.getTestClass().isEmpty()) {
            return ConditionEvaluationResult.enabled("not a test class of the H2 run");
        }
        final String deferred = System.getProperty(DEFERRED_PROPERTY);
        final Class<?> testClass = context.getTestClass().get();
        if (!deferredTo(outermost(testClass).getName(), deferred, System.getProperty(POSTGRES_TESTS_PROPERTY))) {
            return ConditionEvaluationResult.enabled("the H2 run covers this class");
        }
        final boolean h2Only = context.getTestMethod().map(H2Deferral::onlyOnH2)
                .orElseGet(() -> onlyOnH2(testClass) || Arrays.stream(testClass.getDeclaredMethods())
                        .anyMatch(H2Deferral::onlyOnH2));
        if (h2Only || (context.getTestMethod().isPresent() && onlyOnH2(testClass))) {
            return ConditionEvaluationResult.enabled("holds on H2 only, so the PostgreSQL run does not cover it");
        }
        if (Boolean.getBoolean(FULL_PROPERTY)) {
            return ConditionEvaluationResult.enabled("-D" + FULL_PROPERTY + "=true runs every class on H2");
        }
        final Optional<String> missing = PostgresRequirements.missingOnThisPlatform();
        if (missing.isPresent()) {
            announce(missing.get());
            return ConditionEvaluationResult.enabled("PostgreSQL cannot run here: " + missing.get());
        }
        return ConditionEvaluationResult.disabled("runs on PostgreSQL in this build; -D" + FULL_PROPERTY
                + "=true runs it on H2 as well");
    }

    /**
     * Tells whether the H2 run leaves a class to the PostgreSQL run: it matches a pattern of both selections.
     *
     * @param className   the binary name of the top-level test class
     * @param deferred    the patterns of {@value #DEFERRED_PROPERTY}, comma-separated; {@code null} or blank for none
     * @param postgresRun the PostgreSQL run's selection, comma-separated; {@code null} or blank when unknown, which
     *                    defers nothing
     * @return {@code true} if both selections name the class and every pattern is of a form this condition reads
     */
    static boolean deferredTo(@NotNull final String className, @Nullable final String deferred,
                              @Nullable final String postgresRun) {
        final Optional<List<Pattern>> deferredPatterns = patterns(deferred);
        final Optional<List<Pattern>> postgresPatterns = patterns(postgresRun);
        if (deferredPatterns.isEmpty() || postgresPatterns.isEmpty()) {
            return false;
        }
        final String path = className.replace('.', '/');
        return deferredPatterns.get().stream().anyMatch(pattern -> pattern.matcher(path).matches())
                && postgresPatterns.get().stream().anyMatch(pattern -> pattern.matcher(path).matches());
    }

    /**
     * Translates Surefire's class patterns ({@code de/acme/**}{@code /*Test}, {@code **}{@code /SomeTest}) into
     * regular expressions over a class's path without extension.
     *
     * @param patterns the patterns, comma-separated
     * @return the expressions, or empty if there are none or one uses a form this condition does not read
     */
    @NotNull
    static Optional<List<Pattern>> patterns(@Nullable final String patterns) {
        if (patterns == null || patterns.isBlank()) {
            return Optional.empty();
        }
        final List<String> parts = Pattern.compile(",").splitAsStream(patterns).map(String::trim)
                .filter(part -> !part.isEmpty()).toList();
        if (parts.isEmpty() || parts.stream().anyMatch(part -> part.startsWith("%") || part.startsWith("!")
                || part.contains("#"))) {
            return Optional.empty();
        }
        return Optional.of(parts.stream().map(H2Deferral::compile).toList());
    }

    /**
     * Translates one pattern: {@code **}{@code /} stands for any number of directories, {@code **} for anything,
     * {@code *} for anything within a directory and {@code ?} for one character; a trailing {@code .class} or
     * {@code .java} is ignored.
     *
     * @param pattern the pattern
     * @return the expression
     */
    @NotNull
    private static Pattern compile(@NotNull final String pattern) {
        String glob = pattern.replace('\\', '/');
        final String lower = glob.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".class") || lower.endsWith(".java")) {
            glob = glob.substring(0, glob.lastIndexOf('.'));
        }
        final StringBuilder regex = new StringBuilder();
        int index = 0;
        while (index < glob.length()) {
            final char character = glob.charAt(index);
            if (glob.startsWith("**/", index)) {
                regex.append("(?:[^/]+/)*");
                index += 3;
            } else if (glob.startsWith("**", index)) {
                regex.append(".*");
                index += 2;
            } else {
                if (character == '*') {
                    regex.append("[^/]*");
                } else if (character == '?') {
                    regex.append("[^/]");
                } else {
                    regex.append(Pattern.quote(String.valueOf(character)));
                }
                index++;
            }
        }
        return Pattern.compile(regex.toString());
    }

    /**
     * Tells whether a test class or method is switched off on PostgreSQL with {@code @DisabledIfSystemProperty} on
     * the database property, so that only the H2 run covers it.
     *
     * @param element the test class or method
     * @return {@code true} if it does not run on PostgreSQL
     */
    static boolean onlyOnH2(@NotNull final AnnotatedElement element) {
        return AnnotationSupport.findRepeatableAnnotations(element, DisabledIfSystemProperty.class).stream()
                .anyMatch(annotation -> TestPostgres.DATABASE_PROPERTY.equals(annotation.named())
                        && "postgresql".matches(annotation.matches()));
    }

    /**
     * Returns the top-level class around a test class, which the build's patterns name.
     *
     * @param type the test class, possibly nested
     * @return its outermost enclosing class, or itself
     */
    @NotNull
    private static Class<?> outermost(@NotNull final Class<?> type) {
        Class<?> current = type;
        while (current.getEnclosingClass() != null) {
            current = current.getEnclosingClass();
        }
        return current;
    }

    /**
     * Prints once per JVM that the PostgreSQL selection runs on H2, and why.
     *
     * @param reason the missing requirement of the PostgreSQL run
     */
    private static synchronized void announce(@NotNull final String reason) {
        if (!announced) {
            announced = true;
            System.out.println("H2 runs the PostgreSQL selection as well: " + reason);
        }
    }
}
