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

package de.splatgames.parison.npc.api.speech;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks that the API can grow: an add-on compiled against this version runs unchanged with a later one that knows
 * more, and nothing in the API invites an add-on to list every case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpeechGrowthTest {

    private static final Path SOURCES = Path.of("src/main/java/de/splatgames/parison/npc/api/speech");

    private static final Path CLASSES = Path.of("target/classes");

    /**
     * An add-on that asks a participant for every kind there is today.
     */
    private static final String ADD_ON = """
            import de.splatgames.parison.npc.api.speech.Participant;
            import de.splatgames.parison.module.api.data.JsonNodeOps;
            import de.splatgames.parison.npc.api.reference.CharacterRef;
            import tools.jackson.databind.json.JsonMapper;

            public final class AddOn {
                public static String nameOf(final String json) {
                    final Participant who = Participant.CODEC.parse(JsonNodeOps.INSTANCE,
                            JsonMapper.builder().build().readTree(json)).result().orElseThrow();
                    return who.isPlayer() ? "player" : who.character().map(CharacterRef::toString)
                            .or(who::extra).orElse(who.isKnown() ? "new" : "unknown");
                }
            }
            """;

    private static final String CROWD = "{\"id\":\"all\",\"who\":{\"crowd\":\"Villagers\"}}";

    @Test
    @DisplayName("an add-on compiled against this version runs with a later one that knows another kind")
    void oldAddOnRunsWithALaterVersion(@NotNull @TempDir final Path directory) throws Exception {
        final Path addOn = Files.createDirectories(directory.resolve("add-on"));
        final Path later = Files.createDirectories(directory.resolve("later"));
        final Path code = Files.createDirectories(directory.resolve("code"));
        compile(List.of(Files.writeString(code.resolve("AddOn.java"), ADD_ON)), addOn);
        for (final Path source : sources()) {
            final String text = Files.readString(source);
            Files.writeString(code.resolve(source.getFileName()),
                    source.endsWith("Participant.java") ? withCrowd(text) : text);
        }
        Files.delete(code.resolve("AddOn.java"));
        compile(javaFiles(code), later);

        assertThat(nameOf(addOn, CLASSES, CROWD)).isEqualTo("unknown");
        assertThat(nameOf(addOn, later, CROWD)).isEqualTo("new");
        assertThat(nameOf(addOn, later, "{\"id\":\"p\",\"who\":{\"player\":true}}")).isEqualTo("player");
        assertThat(nameOf(addOn, later, "{\"id\":\"v\",\"who\":{\"extra\":\"A voice\"}}")).isEqualTo("A voice");
    }

    @Test
    @DisplayName("a kind this version does not know is said to be unknown and named")
    void unknownKindIsNamed() {
        final Participant crowd = Participant.CODEC.parse(JsonNodeOps.INSTANCE,
                JsonMapper.builder().build().readTree(CROWD)).result().orElseThrow();

        assertThat(crowd.isKnown()).isFalse();
        assertThat(crowd.unknownFields()).containsExactly("who.crowd");
        assertThat(Participant.character("mira", CharacterRef.of("m")).isKnown()).isTrue();
        assertThat(Participant.player("player").unknownFields()).isEmpty();
    }

    @Test
    @DisplayName("every public type is a final class that only this API creates, so it can gain fields and kinds")
    void everyPublicTypeCanGrow() throws Exception {
        final List<Class<?>> types = publicTypes();
        assertThat(types).hasSizeGreaterThan(5);
        for (final Class<?> type : types) {
            assertThat(Modifier.isFinal(type.getModifiers())).as("%s is final", type).isTrue();
            assertThat(type.isRecord() || type.isEnum() || type.isInterface()).as("%s is a plain class", type)
                    .isFalse();
            assertThat(type.getDeclaredConstructors()).extracting(Constructor::getModifiers)
                    .as("constructors of %s", type).allMatch(Modifier::isPrivate);
        }
    }

    @Test
    @DisplayName("no source knows an engine or a game")
    void knowsNoEngine() throws IOException {
        final List<Path> files = new ArrayList<>(sources());
        files.add(Path.of("pom.xml"));
        for (final Path file : files) {
            assertThat(Files.readString(file).toLowerCase(Locale.ROOT)).as("%s", file)
                    .doesNotContain("glazz2d", "starely");
        }
    }

    @NotNull
    private static String withCrowd(@NotNull final String source) {
        final String today = "    public boolean isKnown() {\n        return ";
        assertThat(source).contains(today);
        return source.replace(today, """
                    public Optional<String> crowd() {
                        return Optional.ofNullable(this.unknownWho.get("crowd")).map(JsonNode::stringValue);
                    }

                    public boolean isKnown() {
                        return this.crowd().isPresent() ||\s""");
    }

    private static void compile(@NotNull final List<Path> files, @NotNull final Path output) {
        final List<String> arguments = new ArrayList<>(List.of("-proc:none", "-encoding", "UTF-8", "-cp",
                System.getProperty("java.class.path"), "-d", output.toString()));
        files.forEach(file -> arguments.add(file.toString()));
        assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)))
                .isZero();
    }

    /**
     * Runs the add-on with one version of the API.
     */
    @NotNull
    private static String nameOf(@NotNull final Path addOn, @NotNull final Path api, @NotNull final String json)
            throws Exception {
        try (URLClassLoader loader = new VersionLoader(addOn, api)) {
            final Class<?> type = loader.loadClass("AddOn");
            return (String) type.getMethod("nameOf", String.class).invoke(null, json);
        }
    }

    @NotNull
    private static List<Path> sources() throws IOException {
        return javaFiles(SOURCES);
    }

    @NotNull
    private static List<Path> javaFiles(@NotNull final Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> file.toString().endsWith(".java")).toList();
        }
    }

    @NotNull
    private static List<Class<?>> publicTypes() throws Exception {
        final List<Class<?>> types = new ArrayList<>();
        for (final Path source : sources()) {
            final String name = source.getFileName().toString().replace(".java", "");
            if (!"package-info".equals(name)) {
                final Class<?> type = Class.forName(Participant.class.getPackageName() + "." + name);
                types.add(type);
                types.addAll(List.of(type.getDeclaredClasses()));
            }
        }
        return types.stream().filter(type -> Modifier.isPublic(type.getModifiers())).toList();
    }

    /**
     * Loads the speech types from one folder and everything else as usual.
     */
    private static final class VersionLoader extends URLClassLoader {

        private VersionLoader(@NotNull final Path addOn, @NotNull final Path api) throws IOException {
            super(new URL[]{addOn.toUri().toURL(), api.toUri().toURL()}, SpeechGrowthTest.class.getClassLoader());
        }

        /**
         * Loads a class.
         *
         * @param name    its name
         * @param resolve whether to link it
         * @return the class
         * @throws ClassNotFoundException if there is none
         */
        @NotNull
        @Override
        protected Class<?> loadClass(@NotNull final String name, final boolean resolve)
                throws ClassNotFoundException {
            if (!name.startsWith(Participant.class.getPackageName() + ".")) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                final Class<?> loaded = findLoadedClass(name);
                return loaded != null ? loaded : findClass(name);
            }
        }
    }
}
