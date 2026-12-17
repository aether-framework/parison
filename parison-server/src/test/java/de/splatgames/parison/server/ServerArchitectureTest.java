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

package de.splatgames.parison.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Set;
import java.util.stream.Stream;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Keeps the server cut by feature and then by layer, by reading the production sources.
 *
 * <p>The rules: controllers live only in a {@code web.v<N>} package; entities and Spring Data repositories only in
 * a {@code persistence} package; a controller package names no persistence type; a {@code dto} package names nothing
 * from a web or persistence package; and every production package has a {@code package-info.java}. The sources are
 * parsed line by line for their package, imports and top-level annotations, so the test needs nothing beyond the
 * JDK. Each rule is also run against small invented sources, so a rule that stops matching fails as well.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ServerArchitectureTest {

    /**
     * The root package of the server.
     */
    private static final String ROOT = "de.splatgames.parison.server";

    /**
     * The production sources of the server, relative to the module directory the tests run in.
     */
    private static final Path SOURCES = Path.of("src", "main", "java", "de", "splatgames", "parison", "server");

    /**
     * A package of controllers: {@code web.v1}, {@code web.v2} and so on.
     */
    private static final Pattern WEB_VERSION = Pattern.compile("\\.web\\.v[1-9][0-9]*$");

    /**
     * The package declaration of a source.
     */
    private static final Pattern PACKAGE = Pattern.compile("^package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);

    /**
     * An import, static or not; the group is the imported name.
     */
    private static final Pattern IMPORT = Pattern.compile("^import\\s+(?:static\\s+)?([\\w.]+)\\s*;",
            Pattern.MULTILINE);

    /**
     * A fully qualified name of a server type written in code instead of an import.
     */
    private static final Pattern QUALIFIED = Pattern.compile("\\b(" + Pattern.quote(ROOT) + "(?:\\.\\w+)+)");

    /**
     * A Spring MVC controller annotation on a type.
     */
    private static final Pattern CONTROLLER = Pattern.compile(
            "^@(?:org\\.springframework\\.(?:web\\.bind\\.annotation|stereotype)\\.)?(?:RestController|Controller)"
                    + "\\b", Pattern.MULTILINE);

    /**
     * A JPA entity annotation on a type.
     */
    private static final Pattern ENTITY = Pattern.compile("^@(?:jakarta\\.persistence\\.)?Entity\\b",
            Pattern.MULTILINE);

    /**
     * An interface that extends one of the Spring Data repository interfaces, or a type marked as a repository.
     */
    private static final Pattern REPOSITORY = Pattern.compile(
            "\\binterface\\s+\\w+(?:<[^{]*?>)?\\s+extends\\s+[^{]*\\b(?:Repository|CrudRepository|ListCrudRepository"
                    + "|PagingAndSortingRepository|ListPagingAndSortingRepository|JpaRepository)\\b"
                    + "|^@(?:org\\.springframework\\.stereotype\\.)?Repository\\b", Pattern.MULTILINE);

    /**
     * Every production source, parsed once.
     */
    private static List<Source> sources;

    @BeforeAll
    static void readSources() throws IOException {
        assertThat(SOURCES).as("the production sources, read from the module directory").isDirectory();
        final List<Source> read = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (final Path file : files.filter(path -> path.toString().endsWith(".java")).sorted().toList()) {
                read.add(Source.parse(SOURCES.relativize(file).toString().replace('\\', '/'),
                        Files.readString(file, StandardCharsets.UTF_8)));
            }
        }
        sources = List.copyOf(read);
    }

    @Test
    @DisplayName("controllers live only in web.v<N> packages")
    void controllersLiveInWebPackages() {
        assertThat(sources.stream().filter(Source::controller).toList()).as("controllers found").hasSizeGreaterThan(5);
        assertThat(controllersOutsideWeb(sources)).isEmpty();
    }

    @Test
    @DisplayName("entities and repositories live only in persistence packages")
    void persistenceLivesInPersistencePackages() {
        assertThat(sources.stream().filter(Source::entity).toList()).as("entities found").hasSizeGreaterThan(5);
        assertThat(sources.stream().filter(Source::repository).toList()).as("repositories found")
                .hasSizeGreaterThan(5);
        assertThat(persistenceOutsidePersistence(sources)).isEmpty();
    }

    @Test
    @DisplayName("controllers name no persistence type")
    void controllersNameNoPersistenceType() {
        assertThat(webUsingPersistence(sources)).isEmpty();
    }

    @Test
    @DisplayName("request and response records name nothing from web or persistence packages")
    void dtosNameNoWebOrPersistenceType() {
        assertThat(sources.stream().filter(source -> isDto(source.packageName())).toList()).as("dto sources found")
                .hasSizeGreaterThan(3);
        assertThat(dtosUsingWebOrPersistence(sources)).isEmpty();
    }

    @Test
    @DisplayName("every production package has a package-info.java")
    void everyPackageIsDocumented() {
        assertThat(undocumentedPackages(sources)).isEmpty();
    }

    @Test
    @DisplayName("each rule reports a source that breaks it")
    void rulesReportViolations() {
        final Source controller = Source.parse("a/service/A.java", """
                package de.splatgames.parison.server.a.service;

                import org.springframework.web.bind.annotation.RestController;

                @RestController
                public class A {
                }
                """);
        final Source entity = Source.parse("a/service/B.java", """
                package de.splatgames.parison.server.a.service;

                @jakarta.persistence.Entity
                public class B {
                }
                """);
        final Source repository = Source.parse("a/web/v2/C.java", """
                package de.splatgames.parison.server.a.web.v2;

                import org.springframework.data.jpa.repository.JpaRepository;

                public interface C extends JpaRepository<String, Long> {
                }
                """);
        final Source web = Source.parse("a/web/v3/D.java", """
                package de.splatgames.parison.server.a.web.v3;

                import de.splatgames.parison.server.b.persistence.BEntity;

                public class D {
                    private final de.splatgames.parison.server.c.persistence.CEntity c = null;
                }
                """);
        final Source dto = Source.parse("a/dto/E.java", """
                package de.splatgames.parison.server.a.dto;

                import de.splatgames.parison.server.a.web.v1.AController;
                import de.splatgames.parison.server.common.web.Names;
                import de.splatgames.parison.server.b.dto.BViews;
                import de.splatgames.parison.server.b.web.v2.dto.BBody;

                public record E() {
                }
                """);
        final List<Source> invented = List.of(controller, entity, repository, web, dto);

        assertThat(controllersOutsideWeb(invented)).containsExactly("a/service/A.java");
        assertThat(persistenceOutsidePersistence(invented)).containsExactly("a/service/B.java", "a/web/v2/C.java");
        assertThat(webUsingPersistence(invented)).containsExactly(
                "a/web/v3/D.java -> de.splatgames.parison.server.b.persistence.BEntity",
                "a/web/v3/D.java -> de.splatgames.parison.server.c.persistence.CEntity");
        assertThat(dtosUsingWebOrPersistence(invented)).containsExactly(
                "a/dto/E.java -> de.splatgames.parison.server.a.web.v1.AController",
                "a/dto/E.java -> de.splatgames.parison.server.common.web.Names");
        assertThat(undocumentedPackages(invented)).contains("de.splatgames.parison.server.a.dto");
    }

    /**
     * Lists the controllers outside a {@code web.v<N>} package.
     *
     * @param sources the sources to check
     * @return the paths of the offending sources
     */
    @NotNull
    private static List<String> controllersOutsideWeb(@NotNull final List<Source> sources) {
        return sources.stream().filter(Source::controller)
                .filter(source -> !WEB_VERSION.matcher(source.packageName()).find()).map(Source::path).toList();
    }

    /**
     * Lists the entities and repositories outside a {@code persistence} package.
     *
     * @param sources the sources to check
     * @return the paths of the offending sources
     */
    @NotNull
    private static List<String> persistenceOutsidePersistence(@NotNull final List<Source> sources) {
        return sources.stream().filter(source -> source.entity() || source.repository())
                .filter(source -> !source.packageName().endsWith(".persistence")).map(Source::path).toList();
    }

    /**
     * Lists the persistence types named in a {@code web.v<N>} package.
     *
     * @param sources the sources to check
     * @return {@code <path> -> <name>} for every offending name
     */
    @NotNull
    private static List<String> webUsingPersistence(@NotNull final List<Source> sources) {
        final List<String> found = new ArrayList<>();
        for (final Source source : sources) {
            if (WEB_VERSION.matcher(source.packageName()).find()) {
                for (final String name : source.serverNames()) {
                    if (isPersistence(name)) {
                        found.add(source.path() + " -> " + name);
                    }
                }
            }
        }
        return found;
    }

    /**
     * Lists the web and persistence types named in a {@code dto} package.
     *
     * <p>A dto may name records of other dto packages, including those of an API version such as
     * {@code web.v2.dto}; it may not name a controller, the shared web code or a persistence type.
     *
     * @param sources the sources to check
     * @return {@code <path> -> <name>} for every offending name
     */
    @NotNull
    private static List<String> dtosUsingWebOrPersistence(@NotNull final List<Source> sources) {
        final List<String> found = new ArrayList<>();
        for (final Source source : sources) {
            if (isDto(source.packageName())) {
                for (final String name : source.serverNames()) {
                    final String owner = packageOf(name);
                    if (isPersistence(name) || (("." + owner + ".").contains(".web.") && !isDto(owner))) {
                        found.add(source.path() + " -> " + name);
                    }
                }
            }
        }
        return found;
    }

    /**
     * Lists the packages that have sources but no {@code package-info.java}.
     *
     * @param sources the sources to check
     * @return the package names
     */
    @NotNull
    private static Set<String> undocumentedPackages(@NotNull final List<Source> sources) {
        final Set<String> packages = new TreeSet<>();
        final Set<String> documented = new TreeSet<>();
        for (final Source source : sources) {
            packages.add(source.packageName());
            if (source.path().endsWith("package-info.java")) {
                documented.add(source.packageName());
            }
        }
        packages.removeAll(documented);
        return packages;
    }

    /**
     * Tells whether a package holds request and response records.
     *
     * @param packageName the package
     * @return {@code true} for a {@code dto} package
     */
    private static boolean isDto(@NotNull final String packageName) {
        return packageName.endsWith(".dto");
    }

    /**
     * Tells whether a name lies in a persistence package.
     *
     * @param name a fully qualified name, possibly of a nested type or a static member
     * @return {@code true} if a package segment is {@code persistence}
     */
    private static boolean isPersistence(@NotNull final String name) {
        return name.contains(".persistence.");
    }

    /**
     * Returns the package of a fully qualified name, the segments before the first one that starts in upper case.
     *
     * @param name a fully qualified name
     * @return its package
     */
    @NotNull
    private static String packageOf(@NotNull final String name) {
        final String[] segments = name.split("\\.", -1);
        final StringBuilder owner = new StringBuilder();
        for (final String segment : segments) {
            if (!segment.isEmpty() && Character.isUpperCase(segment.charAt(0))) {
                break;
            }
            if (!owner.isEmpty()) {
                owner.append('.');
            }
            owner.append(segment);
        }
        return owner.toString();
    }

    /**
     * One production source, reduced to what the rules read.
     *
     * @param path        the path below the server's root package directory
     * @param packageName the declared package
     * @param imports     the imported names, static ones included
     * @param code        the text without comments and string literals
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Source(@NotNull String path,
                          @NotNull String packageName,
                          @NotNull List<String> imports,
                          @NotNull String code) {

        /**
         * Parses a source.
         *
         * @param path the path below the server's root package directory
         * @param text the source text
         * @return the parsed source
         * @throws IllegalArgumentException if the source declares no package
         */
        @NotNull
        static Source parse(@NotNull final String path, @NotNull final String text) {
            final String code = withoutComments(text);
            final Matcher declared = PACKAGE.matcher(code);
            if (!declared.find()) {
                throw new IllegalArgumentException(path + " declares no package");
            }
            final List<String> imports = new ArrayList<>();
            final Matcher imported = IMPORT.matcher(code);
            while (imported.find()) {
                imports.add(imported.group(1));
            }
            return new Source(path, declared.group(1), List.copyOf(imports), code);
        }

        /**
         * Tells whether the source declares a controller.
         *
         * @return {@code true} if a type carries {@code @RestController} or {@code @Controller}
         */
        boolean controller() {
            return CONTROLLER.matcher(this.code).find();
        }

        /**
         * Tells whether the source declares an entity.
         *
         * @return {@code true} if a type carries {@code @Entity}
         */
        boolean entity() {
            return ENTITY.matcher(this.code).find();
        }

        /**
         * Tells whether the source declares a Spring Data repository.
         *
         * @return {@code true} for a repository interface or a type marked {@code @Repository}
         */
        boolean repository() {
            return REPOSITORY.matcher(this.code).find();
        }

        /**
         * Returns every server type the source names: its imports and the fully qualified names in its code.
         *
         * @return the names in order of appearance, imports first
         */
        @NotNull
        List<String> serverNames() {
            final List<String> names = new ArrayList<>();
            for (final String name : this.imports) {
                if (name.startsWith(ROOT + ".")) {
                    names.add(name);
                }
            }
            final String body = IMPORT.matcher(PACKAGE.matcher(this.code).replaceAll("")).replaceAll("");
            final Matcher qualified = QUALIFIED.matcher(body);
            while (qualified.find()) {
                if (!names.contains(qualified.group(1))) {
                    names.add(qualified.group(1));
                }
            }
            return names;
        }

        /**
         * Removes comments and the contents of string and character literals, so neither can look like code.
         *
         * @param text the source text
         * @return the text with comments replaced by a space and literals emptied
         */
        @NotNull
        private static String withoutComments(@NotNull final String text) {
            final StringBuilder out = new StringBuilder(text.length());
            int index = 0;
            while (index < text.length()) {
                final char current = text.charAt(index);
                final char next = index + 1 < text.length() ? text.charAt(index + 1) : '\0';
                if (current == '/' && next == '*') {
                    final int end = text.indexOf("*/", index + 2);
                    index = end < 0 ? text.length() : end + 2;
                    out.append(' ');
                } else if (current == '/' && next == '/') {
                    final int end = text.indexOf('\n', index);
                    index = end < 0 ? text.length() : end;
                } else if (text.startsWith("\"\"\"", index)) {
                    final int end = text.indexOf("\"\"\"", index + 3);
                    index = end < 0 ? text.length() : end + 3;
                    out.append("\"\"");
                } else if (current == '"' || current == '\'') {
                    int end = index + 1;
                    while (end < text.length() && text.charAt(end) != current) {
                        end += text.charAt(end) == '\\' ? 2 : 1;
                    }
                    index = end + 1;
                    out.append(current).append(current);
                } else {
                    out.append(current);
                    index++;
                }
            }
            return out.toString();
        }
    }
}
