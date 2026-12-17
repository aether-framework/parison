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

package de.splatgames.parison.server.platform.mcp.content;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.TreeNode;
import tools.jackson.databind.JsonNode;

/**
 * Builds a directory of module jars for the tests of agents' prompts, resources and core tools: the jars of
 * {@link ContributorFixture} (Translation and {@code test.contributor}, whose rosters have export formats and whose
 * canvases are stored in parts) and the jar of {@code test.desk}, a module that exists for these tests only.
 *
 * <p>{@code test.desk} keeps notes, documents of type {@code note} stored whole: a {@code title} and a {@code text},
 * with the export format {@code txt}, one file {@code note.txt} holding the title, a line break and the text. Its
 * ledgers, type {@code ledger} with one {@code text}, are declared as changed only through the module's own tools. It
 * declares two prompts and one resource:
 * <ul>
 *   <li>{@value #REVIEW}, argument {@code note} (a note's id, completed from the notes the caller may read): a user
 *       message, then the note's document resource and its {@value #NOTE_TEXT} resource, attached by the id given,
 *       whether or not the caller may read it, so the host's check is what keeps a hidden note out;</li>
 *   <li>{@value #DIGEST}, argument {@code focus}: a user message and the document resource of every note the call
 *       lists;</li>
 *   <li>the resource {@value #NOTE_TEXT}, template {@code notes/{note}.txt}: every note as text.</li>
 * </ul>
 * The module is compiled from the sources below against the module API, into a directory that is not on the test
 * class path, so the server loads it as it loads any third-party jar.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DeskFixture {

    /**
     * The id of the fixture module.
     */
    @NotNull
    public static final String ID = "test.desk";

    /**
     * The published name of the prompt that reviews one note.
     */
    @NotNull
    public static final String REVIEW = "test_desk__review_note";

    /**
     * The published name of the prompt that attaches every note.
     */
    @NotNull
    public static final String DIGEST = "test_desk__digest";

    /**
     * The address template of a note as text.
     */
    @NotNull
    public static final String NOTE_TEXT = "parison://projects/{project}/modules/test.desk/notes/{note}.txt";

    /**
     * The entry point of the fixture module.
     */
    @NotNull
    private static final String ENTRY_POINT = "fixture.desk.DeskModule";

    /**
     * The sources of the fixture module, by file path.
     */
    @NotNull
    private static final Map<String, String> SOURCES = Map.ofEntries(
            Map.entry("fixture/desk/DeskModule.java", """
                    package fixture.desk;

                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;
                    import de.splatgames.parison.module.api.document.DocumentType;
                    import de.splatgames.parison.module.api.format.ListedDocument;
                    import de.splatgames.parison.module.api.format.ProjectDocument;
                    import de.splatgames.parison.module.api.prompt.PromptMessages;
                    import de.splatgames.parison.module.api.prompt.PromptRef;
                    import de.splatgames.parison.module.api.resource.ResourceRef;
                    import de.splatgames.parison.module.api.resource.ResourceUri;
                    import java.util.Map;

                    public final class DeskModule implements ParisonModule {
                        public static final ModuleId ID = ModuleId.of("test.desk");
                        public static final DocumentType<Note> NOTE = DocumentType.of(ID, "note", Note.class);
                        public static final DocumentType<Ledger> LEDGER = DocumentType.of(ID, "ledger", Ledger.class);
                        public static final PromptRef<Review> REVIEW = PromptRef.of(ID, "review_note", 1,
                                Review.class);
                        public static final PromptRef<Digest> DIGEST = PromptRef.of(ID, "digest", 1, Digest.class);
                        public static final ResourceRef NOTE_TEXT = ResourceRef.of(ID, "note_text",
                                "notes/{note}.txt", "text/plain");

                        public DeskModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Desk");
                            module.document(NOTE).data(DeskData.CURRENT, new DeskData()).initial(Note::empty)
                                    .format(new NoteText());
                            module.document(LEDGER).data(DeskData.CURRENT, new DeskData()).initial(Ledger::empty)
                                    .onlyThroughTools();
                            module.prompt(REVIEW, call -> PromptMessages
                                            .user("Review the note " + call.input().note() + ".")
                                            .resource(ResourceUri.document(call.project(), call.input().note()))
                                            .resource(NOTE_TEXT.uri(call.project(), Map.of("note",
                                                    call.input().note()))))
                                    .title("Review a note")
                                    .description("Asks the model to review one note")
                                    .complete("note", (prefix, documents) -> documents.documents(NOTE).stream()
                                            .map(ProjectDocument::id).filter(id -> id.startsWith(prefix)).toList());
                            module.prompt(DIGEST, call -> {
                                PromptMessages messages = PromptMessages.user("Summarize every note, focusing on "
                                        + call.input().focus() + ".");
                                for (ListedDocument note : call.listed(NOTE)) {
                                    messages = messages.resource(ResourceUri.document(call.project(), note.id()));
                                }
                                return messages;
                            }).title("Digest of notes").description("Attaches every note for a summary");
                            module.resource(NOTE_TEXT, new NoteTextResource())
                                    .title("Note as text")
                                    .description("A note's title and text as plain text");
                        }
                    }
                    """),
            Map.entry("fixture/desk/Note.java", """
                    package fixture.desk;

                    public record Note(String title, String text) {
                        public static Note empty() {
                            return new Note("", "");
                        }
                    }
                    """),
            Map.entry("fixture/desk/Ledger.java", """
                    package fixture.desk;

                    public record Ledger(String text) {
                        public static Ledger empty() {
                            return new Ledger("");
                        }
                    }
                    """),
            Map.entry("fixture/desk/Review.java", """
                    package fixture.desk;

                    import de.splatgames.parison.module.api.tool.ToolField;

                    public record Review(@ToolField("Id of the note to review") String note) {
                    }
                    """),
            Map.entry("fixture/desk/Digest.java", """
                    package fixture.desk;

                    import de.splatgames.parison.module.api.tool.ToolField;

                    public record Digest(@ToolField("What the summary focuses on") String focus) {
                    }
                    """),
            Map.entry("fixture/desk/DeskData.java", """
                    package fixture.desk;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
                    import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
                    import de.splatgames.aether.datafixers.api.schema.Schema;
                    import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
                    import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;

                    public final class DeskData implements DataFixerBootstrap {
                        public static final DataVersion CURRENT = new DataVersion(1);

                        @Override
                        public void registerSchemas(SchemaRegistry schemas) {
                            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
                        }

                        @Override
                        public void registerFixes(FixRegistrar fixes) {
                        }
                    }
                    """),
            Map.entry("fixture/desk/NoteText.java", """
                    package fixture.desk;

                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileSet;

                    public final class NoteText implements DocumentFormat<Note> {
                        @Override
                        public String name() {
                            return "txt";
                        }

                        @Override
                        public String displayName() {
                            return "Text";
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file("note.txt");
                        }

                        @Override
                        public FileSet write(Note content) {
                            return FileSet.builder().text("note.txt", content.title() + "\\n" + content.text())
                                    .build();
                        }
                    }
                    """),
            Map.entry("fixture/desk/NoteTextResource.java", """
                    package fixture.desk;

                    import de.splatgames.parison.module.api.format.ProjectDocument;
                    import de.splatgames.parison.module.api.resource.ResourceCall;
                    import de.splatgames.parison.module.api.resource.ResourceContent;
                    import de.splatgames.parison.module.api.resource.ResourceEntry;
                    import de.splatgames.parison.module.api.resource.ResourceProvider;
                    import de.splatgames.parison.module.api.tool.ToolFailure;
                    import java.util.List;
                    import java.util.Map;

                    public final class NoteTextResource implements ResourceProvider {
                        @Override
                        public List<ResourceEntry> list(ResourceCall call) {
                            return call.documents().documents(DeskModule.NOTE).stream()
                                    .map(note -> new ResourceEntry(DeskModule.NOTE_TEXT.uri(call.project(),
                                            Map.of("note", note.id())), note.name(), null, "text/plain"))
                                    .toList();
                        }

                        @Override
                        public ResourceContent read(ResourceCall call, Map<String, String> variables)
                                throws ToolFailure {
                            final String id = variables.get("note");
                            final ProjectDocument<Note> note = call.documents().documents(DeskModule.NOTE).stream()
                                    .filter(document -> document.id().equals(id)).findFirst()
                                    .orElseThrow(() -> new ToolFailure("There is no note " + id));
                            return ResourceContent.text(note.content().title() + "\\n" + note.content().text(),
                                    "text/plain");
                        }
                    }
                    """));

    /**
     * The compiled fixture, or {@code null} before the first use.
     */
    @Nullable
    private static Path compiled;

    /**
     * The directory with the test modules, or {@code null} before the first use in this test JVM.
     */
    @Nullable
    private static Path modules;

    /**
     * Prevents instantiation; the class only offers static helpers.
     */
    private DeskFixture() {
    }

    /**
     * Returns the directory with the jars of {@link ContributorFixture} and the fixture module's jar, writing it on
     * the first call in a test JVM; each test JVM writes a directory of its own.
     *
     * @return the directory, for the server's {@code parison.modules.directory}
     */
    @NotNull
    public static synchronized Path modulesDirectory() {
        if (modules != null) {
            return modules;
        }
        final Path directory = Path.of("target", "desk-modules-" + System.getProperty("parison.test.fork", "1"));
        try {
            Files.createDirectories(directory);
            try (DirectoryStream<Path> jars = Files.newDirectoryStream(ContributorFixture.modulesDirectory(),
                    "*.jar")) {
                for (final Path jar : jars) {
                    final Path copy = directory.resolve(jar.getFileName() + ".tmp");
                    Files.copy(jar, copy, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(copy, directory.resolve(jar.getFileName()), StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                }
            }
            final Path desk = directory.resolve("test-desk.jar.tmp");
            writeJar(desk);
            Files.move(desk, directory.resolve("test-desk.jar"), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        modules = directory;
        return directory;
    }

    /**
     * Writes the fixture module's jar: its classes and the manifest its declaration produces.
     *
     * @param jar the jar to write
     * @throws IOException if the jar cannot be written
     */
    private static void writeJar(@NotNull final Path jar) throws IOException {
        final Path classes = compiled();
        final String manifest = manifest(classes).toJson();
        try (OutputStream output = Files.newOutputStream(jar);
             JarOutputStream entries = new JarOutputStream(output);
             Stream<Path> files = Files.walk(classes)) {
            for (final Path file : files.filter(path -> path.toString().endsWith(".class")).sorted().toList()) {
                entries.putNextEntry(new JarEntry(classes.relativize(file).toString().replace(File.separatorChar,
                        '/')));
                try (InputStream input = Files.newInputStream(file)) {
                    input.transferTo(entries);
                }
                entries.closeEntry();
            }
            entries.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
            entries.write(manifest.getBytes(StandardCharsets.UTF_8));
            entries.closeEntry();
        }
    }

    /**
     * Compiles the fixture module once per test JVM.
     *
     * @return the directory with the compiled classes
     * @throws IOException if the sources or classes cannot be written
     */
    @NotNull
    private static Path compiled() throws IOException {
        if (compiled != null) {
            return compiled;
        }
        final Path root = Files.createDirectories(Path.of("target",
                "desk-fixture-" + System.getProperty("parison.test.fork", "1")));
        final Path sources = Files.createDirectories(root.resolve("src"));
        final Path classes = Files.createDirectories(root.resolve("classes"));
        final List<String> arguments = new ArrayList<>(List.of("-proc:none", "-nowarn", "-parameters", "-d",
                classes.toString(), "-cp", classPath()));
        for (final Map.Entry<String, String> source : SOURCES.entrySet()) {
            final Path path = sources.resolve(source.getKey());
            Files.createDirectories(Objects.requireNonNull(path.getParent()));
            Files.writeString(path, source.getValue(), StandardCharsets.UTF_8);
            arguments.add(path.toString());
        }
        final JavaCompiler compiler = Objects.requireNonNull(ToolProvider.getSystemJavaCompiler(),
                "the tests need a JDK with javac");
        final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        final int status = compiler.run(null, errors, errors, arguments.toArray(String[]::new));
        if (status != 0) {
            throw new IllegalStateException("The desk fixture does not compile: "
                    + errors.toString(StandardCharsets.UTF_8));
        }
        compiled = classes;
        return classes;
    }

    /**
     * Returns the class path the fixture compiles against: the module API and what its signatures name.
     *
     * @return the class path text
     */
    @NotNull
    private static String classPath() {
        final List<String> entries = new ArrayList<>();
        for (final Class<?> type : List.of(ModuleDefinition.class, DataVersion.class, SimpleTypeRegistry.class,
                JsonNode.class, TreeNode.class)) {
            entries.add(location(type).toString());
        }
        return String.join(File.pathSeparator, entries);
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
     */
    @NotNull
    private static ModuleManifest manifest(@NotNull final Path classes) {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {classes.toUri().toURL()},
                DeskFixture.class.getClassLoader())) {
            final Class<? extends ParisonModule> type = Class.forName(ENTRY_POINT, true, loader)
                    .asSubclass(ParisonModule.class);
            return ModuleManifest.of(ModuleDefinition.of(type.getConstructor().newInstance()), type);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final ClassNotFoundException | NoSuchMethodException | InstantiationException
                       | IllegalAccessException | InvocationTargetException exception) {
            throw new IllegalStateException("The fixture " + ENTRY_POINT + " cannot be defined", exception);
        }
    }
}
