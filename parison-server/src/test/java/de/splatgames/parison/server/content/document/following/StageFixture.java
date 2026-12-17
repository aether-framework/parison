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

package de.splatgames.parison.server.content.document.following;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.NotNull;
import tools.jackson.core.TreeNode;
import tools.jackson.databind.JsonNode;

/**
 * Builds a directory with Translation's jar and the jar of {@value #ID}, a module that exists for these tests only and
 * whose scenes own texts in a translation table.
 *
 * <p>A scene, a document of type {@code scene}, is a title and a list of steps, each with an id, a kind, a note and an
 * optional speaker. A step of the kind {@code say} has the text {@code s.<id>.text}. A {@code block} has lines, each
 * with an id and a note, and for every line the text {@code s.<id>.l.<line>}. A step of the kind {@value #ADD_ON}
 * has the text {@code s.<id>.text} as long as the system property {@value #INSTALLED} is set, which stands for an
 * add-on that knows the kind; without it nobody can name the step's texts. Naming the texts of a {@code broken} step
 * fails. Every text may have 200 characters, carries the note as its context, and is said by the step's speaker.
 *
 * <p>The action {@code write} stores texts of a scene, as the fields of an editor do.
 *
 * <p>The module is compiled from the source below against the module API and Translation's jar into a directory that is
 * not on the test class path, so the server loads it as any third-party jar.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StageFixture {

    /**
     * The id of the fixture module.
     */
    @NotNull
    static final String ID = "acme.stage";

    /**
     * The kind of step that only an add-on knows.
     */
    @NotNull
    static final String ADD_ON = "acme.phone/call";

    /**
     * The system property that says the add-on is installed.
     */
    @NotNull
    static final String INSTALLED = "parison.test.stage.phone";

    /**
     * The file name of Translation's jar in the directory of the test modules.
     */
    @NotNull
    private static final String TRANSLATION_JAR = "parison-module-translation.jar";

    /**
     * The source of the fixture module.
     */
    @NotNull
    private static final String SOURCE = """
            package fixture.stage;

            import de.splatgames.aether.datafixers.api.DataVersion;
            import de.splatgames.parison.module.api.ModuleId;
            import de.splatgames.parison.module.api.ModuleSpec;
            import de.splatgames.parison.module.api.ParisonModule;
            import de.splatgames.parison.module.api.action.ActionCall;
            import de.splatgames.parison.module.api.action.ActionFailure;
            import de.splatgames.parison.module.api.action.ActionRef;
            import de.splatgames.parison.module.api.data.DataFixers;
            import de.splatgames.parison.module.api.document.DocumentType;
            import de.splatgames.parison.module.api.reference.DocumentRef;
            import de.splatgames.parison.module.api.tool.ToolField;
            import de.splatgames.parison.module.api.tool.ToolIntent;
            import de.splatgames.parison.translation.api.TranslationApi;
            import de.splatgames.parison.translation.api.owned.DocumentTexts;
            import de.splatgames.parison.translation.api.owned.OwnedSlot;
            import de.splatgames.parison.translation.api.owned.OwnedText;
            import de.splatgames.parison.translation.api.owned.OwnedTextResult;
            import de.splatgames.parison.translation.api.owned.TextOwner;
            import java.util.List;
            import java.util.Optional;

            public final class StageModule implements ParisonModule {
                public static final ModuleId ID = ModuleId.of("acme.stage");
                public static final DocumentType<Scene> SCENE = DocumentType.of(ID, "scene", Scene.class);
                public static final ActionRef<Typed, Stored> WRITE =
                        ActionRef.of(ID, "write", 1, Typed.class, Stored.class);

                public StageModule() {
                }

                @Override
                public void define(ModuleSpec module) {
                    final DataVersion first = new DataVersion(1);
                    final ModuleId translation = ModuleId.of("core.translation");
                    module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Stage")
                            .dependsOn(translation, "^0.1")
                            .integration(translation, () -> spec -> spec.contribute(TranslationApi.TEXT_OWNERS,
                                    TextOwner.of(SCENE, StageModule::texts)));
                    module.document(SCENE).data(first, DataFixers.none(first)).initial(() -> new Scene("", List.of()));
                    module.action(WRITE, StageModule::write).title("Write lines").intent(ToolIntent.CHANGE);
                }

                static DocumentTexts texts(Scene scene) {
                    final DocumentTexts.Builder texts = DocumentTexts.builder();
                    for (Step step : scene.steps()) {
                        final String at = "s." + step.id() + ".";
                        texts.within(at, own -> {
                            switch (step.kind()) {
                                case "say" -> own.slot(slot(at + "text", step, step.note()));
                                case "block" -> step.lines().forEach(line -> own.slot(slot(at + "l." + line.id(), step,
                                        line.note())));
                                case "broken" -> throw new IllegalStateException("The step cannot be read");
                                default -> {
                                    if (Boolean.getBoolean("parison.test.stage.phone")) {
                                        own.slot(slot(at + "text", step, step.note()));
                                    } else {
                                        own.keep(at);
                                    }
                                }
                            }
                        });
                    }
                    return texts.build();
                }

                static OwnedSlot slot(String name, Step step, String note) {
                    final OwnedSlot slot = OwnedSlot.of(name).context(note).maxLength(200);
                    return step.speaker().map(slot::speaker).orElse(slot);
                }

                static Stored write(ActionCall<Typed> call) throws ActionFailure {
                    final OwnedTextResult stored = call.actions().run(OwnedText.ACTION, OwnedText.write(
                            DocumentRef.of(call.input().scene()), ID, "stage", call.input().lines().stream()
                                    .map(line -> new OwnedText.Slot(line.slot(), line.text(), line.shown())).toList()));
                    return new Stored(stored.strings().size());
                }

                public record Scene(String title, List<Step> steps) {
                }

                public record Step(String id, String kind, String note, Optional<DocumentRef> speaker,
                                   List<Line> lines) {
                }

                public record Line(String id, String note) {
                }

                public record Typed(@ToolField("The scene") String scene, @ToolField("The lines") List<Words> lines) {
                }

                public record Words(@ToolField("The slot") String slot, @ToolField("The text") String text,
                                    @ToolField("The text shown before") String shown) {
                }

                public record Stored(@ToolField("The number of rows") int rows) {
                }
            }
            """;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private StageFixture() {
    }

    /**
     * Writes both jars into a directory of their own below {@code target}.
     *
     * @param name the directory's name, one per test class, because a running server keeps its jars open
     * @return the directory, for the server's {@code parison.modules.directory}
     */
    @NotNull
    static Path build(@NotNull final String name) {
        try {
            final Path root = Path.of("target", name);
            final Path sources = Files.createDirectories(root.resolve("src"));
            final Path classes = Files.createDirectories(root.resolve("classes"));
            final Path modules = Files.createDirectories(root.resolve("modules"));
            Files.copy(translationJar(), modules.resolve(TRANSLATION_JAR), StandardCopyOption.REPLACE_EXISTING);
            compile(sources.resolve("StageModule.java"), classes);
            try (OutputStream file = Files.newOutputStream(modules.resolve("stage.jar"));
                 JarOutputStream jar = new JarOutputStream(file);
                 Stream<Path> files = Files.walk(classes)) {
                for (final Path classFile : files.filter(path -> path.toString().endsWith(".class")).sorted()
                        .toList()) {
                    jar.putNextEntry(new JarEntry(classes.relativize(classFile).toString()
                            .replace(File.separatorChar, '/')));
                    try (InputStream input = Files.newInputStream(classFile)) {
                        input.transferTo(jar);
                    }
                    jar.closeEntry();
                }
                jar.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
                jar.write(manifest(classes).toJson().getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
            }
            return modules;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Compiles the fixture module.
     *
     * @param source  where its source is written
     * @param classes the directory for its classes
     * @throws IOException if the source cannot be written
     */
    private static void compile(@NotNull final Path source, @NotNull final Path classes) throws IOException {
        Files.writeString(source, SOURCE, StandardCharsets.UTF_8);
        final List<String> path = new ArrayList<>();
        for (final Class<?> type : List.of(ModuleDefinition.class, DataVersion.class, SimpleTypeRegistry.class,
                JsonNode.class, TreeNode.class, NotNull.class)) {
            path.add(location(type).toString());
        }
        path.add(translationJar().toString());
        final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        final int status = Objects.requireNonNull(ToolProvider.getSystemJavaCompiler(), "tests need a JDK with javac")
                .run(null, errors, errors, "-proc:none", "-nowarn", "-d", classes.toString(), "-cp",
                        String.join(File.pathSeparator, path), source.toString());
        if (status != 0) {
            throw new IllegalStateException("The stage fixture does not compile: "
                    + errors.toString(StandardCharsets.UTF_8));
        }
    }

    /**
     * Returns Translation's jar as the build copied it for the tests.
     *
     * @return the jar
     */
    @NotNull
    private static Path translationJar() {
        return Path.of(Objects.requireNonNull(System.getProperty("parison.test.modules"),
                "the build sets parison.test.modules")).resolve(TRANSLATION_JAR);
    }

    /**
     * Returns where a class was loaded from.
     *
     * @param type the class
     * @return the jar or directory
     */
    @NotNull
    private static Path location(@NotNull final Class<?> type) {
        try {
            return Path.of(Objects.requireNonNull(type.getProtectionDomain().getCodeSource()).getLocation().toURI());
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Builds the manifest of the fixture module from its declaration.
     *
     * @param classes the compiled fixture
     * @return the manifest
     * @throws IOException if the classes cannot be read
     */
    @NotNull
    private static ModuleManifest manifest(@NotNull final Path classes) throws IOException {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {classes.toUri().toURL(),
                translationJar().toUri().toURL()}, StageFixture.class.getClassLoader())) {
            final Class<? extends ParisonModule> type = Class.forName("fixture.stage.StageModule", true, loader)
                    .asSubclass(ParisonModule.class);
            return ModuleManifest.of(ModuleDefinition.of(type.getConstructor().newInstance()), type);
        } catch (final ReflectiveOperationException exception) {
            throw new IllegalStateException("The stage fixture cannot be defined", exception);
        }
    }
}
