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

package de.splatgames.parison.dialog.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that the API of the Dialogs module can grow: nothing in it invites an add-on to list every case. The words of
 * a conversation, which grow in the same way, are checked with the Characters API that owns them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DialogGrowthTest {

    private static final Path SOURCES = Path.of("src/main/java/de/splatgames/parison/dialog/api");

    @Test
    @DisplayName("a type of a sub-package is such a class too, or an interface only Parison implements")
    void everyTypeOfASubPackageCanGrow() throws Exception {
        final List<Class<?>> types = new ArrayList<>();
        for (final Path source : allSources()) {
            final Path name = SOURCES.relativize(source);
            if (name.getNameCount() > 1 && !source.endsWith("package-info.java")) {
                types.add(Class.forName(DialogApi.class.getPackageName() + "."
                        + name.toString().replace(".java", "").replace(File.separatorChar, '.')));
            }
        }
        assertThat(types).hasSizeGreaterThan(1);
        for (final Class<?> type : types) {
            assertThat(type.isRecord() || type.isEnum() || type.isSealed()).as("%s lists no cases", type).isFalse();
            if (type.isInterface()) {
                assertThat(Files.readString(SOURCES.resolve("document").resolve(type.getSimpleName() + ".java")))
                        .contains("@ApiStatus.NonExtendable\npublic interface ");
            } else {
                assertThat(Modifier.isFinal(type.getModifiers())).as("%s is final", type).isTrue();
                assertThat(type.getDeclaredConstructors()).extracting(Constructor::getModifiers)
                        .as("constructors of %s", type).allMatch(Modifier::isPrivate);
            }
        }
    }

    @Test
    @DisplayName("no source knows an engine or a game")
    void knowsNoEngine() throws IOException {
        final List<Path> files = new ArrayList<>(allSources());
        files.add(Path.of("pom.xml"));
        for (final Path file : files) {
            assertThat(Files.readString(file).toLowerCase(Locale.ROOT)).as("%s", file)
                    .doesNotContain("glazz2d", "starely");
        }
    }

    @NotNull
    private static List<Path> allSources() throws IOException {
        try (Stream<Path> files = Files.walk(SOURCES)) {
            return files.filter(file -> file.toString().endsWith(".java")).toList();
        }
    }
}
