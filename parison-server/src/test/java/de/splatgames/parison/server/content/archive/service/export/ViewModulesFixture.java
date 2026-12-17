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

package de.splatgames.parison.server.content.archive.service.export;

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
import java.lang.reflect.InvocationTargetException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * Builds a directory of two real module jars for the tests of export views: a host whose view grew a minor after a
 * format was written for it, and the format's module, compiled against the host's older minor and never again.
 *
 * <p>{@code test.cards} keeps cards, documents of type {@code card} with a {@code key} and a {@code title}. Its own
 * format {@code card-text} writes {@code card.txt} with the key. It declares the export view {@code face}, which in
 * version 1.0 was the record {@code Face(String key)} and in version 1.1, the one in its jar, is
 * {@code Face(String key, Optional<String> title)}. Its mapper fails for a card whose key is {@code broken}.
 *
 * <p>{@code test.cardprint} depends on {@code test.cards} and contributes the view format {@code face-print} for the
 * range {@code ^1}: it writes {@code face.print} with {@code key=<key>} and refuses a card whose key starts with
 * {@code draft}, naming {@code card-text} instead. It is compiled against the classes of version 1.0 of the host, so
 * it runs on 1.1 exactly as a format frozen at 1.0 would.
 *
 * <p>Both are compiled into directories that are not on the test class path, so the server loads them as it loads any
 * third-party jar.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ViewModulesFixture {

    /**
     * The id of the host module.
     */
    static final String HOST = "test.cards";

    /**
     * The id of the module that contributes the view format.
     */
    static final String PRINTER = "test.cardprint";

    /**
     * The sources of the host that stay the same across its view versions, by file path.
     */
    private static final Map<String, String> HOST_SOURCES = Map.ofEntries(
            Map.entry("fixture/cards/CardsModule.java", """
                    package fixture.cards;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;

                    public final class CardsModule implements ParisonModule {
                        public CardsModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            module.id(CardsApi.ID).version("1.0.0").requiresHost("^0.1").displayName("Cards");
                            module.document(CardsApi.CARD).data(new DataVersion(1), new CardData())
                                    .initial(Card::empty).format(new CardText())
                                    .exportView(CardsApi.FACE, Faces.VERSION, new Faces());
                        }
                    }
                    """),
            Map.entry("fixture/cards/CardsApi.java", """
                    package fixture.cards;

                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.document.DocumentType;
                    import de.splatgames.parison.module.api.format.view.ExportViewRef;

                    public final class CardsApi {
                        public static final ModuleId ID = ModuleId.of("test.cards");
                        public static final DocumentType<Card> CARD = DocumentType.of(ID, "card", Card.class);
                        public static final ExportViewRef<Card, Face> FACE = ExportViewRef.of(CARD, "face",
                                Face.class);

                        private CardsApi() {
                        }
                    }
                    """),
            Map.entry("fixture/cards/Card.java", """
                    package fixture.cards;

                    public record Card(String key, String title) {
                        public static Card empty() {
                            return new Card("", "");
                        }
                    }
                    """),
            Map.entry("fixture/cards/CardText.java", """
                    package fixture.cards;

                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileSet;

                    final class CardText implements DocumentFormat<Card> {
                        @Override
                        public String name() {
                            return "card-text";
                        }

                        @Override
                        public String displayName() {
                            return "Card text";
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file("card.txt");
                        }

                        @Override
                        public FileSet write(Card content) {
                            return FileSet.builder().text("card.txt", content.key() + "\\n").build();
                        }
                    }
                    """),
            Map.entry("fixture/cards/CardData.java", """
                    package fixture.cards;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
                    import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
                    import de.splatgames.aether.datafixers.api.schema.Schema;
                    import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
                    import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;

                    public final class CardData implements DataFixerBootstrap {
                        @Override
                        public void registerSchemas(SchemaRegistry schemas) {
                            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
                        }

                        @Override
                        public void registerFixes(FixRegistrar fixes) {
                        }
                    }
                    """));

    /**
     * The view and its mapper in version 1.0 of the host.
     */
    private static final Map<String, String> FIRST_MINOR = Map.ofEntries(
            Map.entry("fixture/cards/Face.java", """
                    package fixture.cards;

                    public record Face(String key) {
                    }
                    """),
            Map.entry("fixture/cards/Faces.java", """
                    package fixture.cards;

                    import de.splatgames.parison.module.api.format.FormatContext;
                    import de.splatgames.parison.module.api.format.ProjectDocument;
                    import de.splatgames.parison.module.api.format.view.ExportViewMapper;

                    final class Faces implements ExportViewMapper<Card, Face> {
                        static final String VERSION = "1.0";

                        @Override
                        public Face map(ProjectDocument<Card> document, FormatContext context) {
                            return new Face(document.content().key());
                        }
                    }
                    """));

    /**
     * The view and its mapper in version 1.1 of the host, the one its jar holds: the view gained an optional title.
     */
    private static final Map<String, String> SECOND_MINOR = Map.ofEntries(
            Map.entry("fixture/cards/Face.java", """
                    package fixture.cards;

                    import java.util.Optional;

                    public record Face(String key, Optional<String> title) {
                    }
                    """),
            Map.entry("fixture/cards/Faces.java", """
                    package fixture.cards;

                    import de.splatgames.parison.module.api.format.FormatContext;
                    import de.splatgames.parison.module.api.format.ProjectDocument;
                    import de.splatgames.parison.module.api.format.view.ExportViewMapper;
                    import java.util.Optional;

                    final class Faces implements ExportViewMapper<Card, Face> {
                        static final String VERSION = "1.1";

                        @Override
                        public Face map(ProjectDocument<Card> document, FormatContext context) {
                            if (document.content().key().equals("broken")) {
                                throw new IllegalStateException("the card broken has no face");
                            }
                            final String title = document.content().title();
                            return new Face(document.content().key(),
                                    title.isEmpty() ? Optional.empty() : Optional.of(title));
                        }
                    }
                    """));

    /**
     * The sources of the module that contributes the view format, by file path.
     */
    private static final Map<String, String> PRINTER_SOURCES = Map.ofEntries(
            Map.entry("fixture/print/PrintModule.java", """
                    package fixture.print;

                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;

                    public final class PrintModule implements ParisonModule {
                        public PrintModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            final ModuleId cards = ModuleId.of("test.cards");
                            module.id(ModuleId.of("test.cardprint")).version("1.0.0").requiresHost("^0.1")
                                    .displayName("Card print").dependsOn(cards, "^1.0")
                                    .integration(cards, () -> new PrintCards());
                        }
                    }
                    """),
            Map.entry("fixture/print/PrintCards.java", """
                    package fixture.print;

                    import de.splatgames.parison.module.api.extension.IntegrationSpec;
                    import de.splatgames.parison.module.api.extension.ModuleIntegration;
                    import fixture.cards.CardsApi;

                    final class PrintCards implements ModuleIntegration {
                        @Override
                        public void define(IntegrationSpec spec) {
                            spec.contributeViewFormat(CardsApi.FACE, "^1", new FacePrint());
                        }
                    }
                    """),
            Map.entry("fixture/print/FacePrint.java", """
                    package fixture.print;

                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileSet;
                    import de.splatgames.parison.module.api.format.FormatRefusal;
                    import de.splatgames.parison.module.api.format.view.ViewFormat;
                    import fixture.cards.Face;
                    import java.util.Map;
                    import java.util.Optional;

                    final class FacePrint implements ViewFormat<Face> {
                        @Override
                        public String name() {
                            return "face-print";
                        }

                        @Override
                        public String displayName() {
                            return "Face print";
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file("face.print");
                        }

                        @Override
                        public Optional<FormatRefusal> refusal(Face content) {
                            if (!content.key().startsWith("draft")) {
                                return Optional.empty();
                            }
                            return Optional.of(FormatRefusal.of("A draft card is not printed.",
                                    Map.of("de", "Ein Entwurf wird nicht gedruckt.")).instead("card-text"));
                        }

                        @Override
                        public FileSet write(Face content) {
                            return FileSet.builder().text("face.print", "key=" + content.key() + "\\n").build();
                        }
                    }
                    """));

    /**
     * The directory with the two jars, once built.
     */
    @Nullable
    private static Path modules;

    /**
     * Not instantiable.
     */
    private ViewModulesFixture() {
    }

    /**
     * Returns the directory with the jars of both modules, building it on the first call.
     *
     * @return the directory
     * @throws UncheckedIOException  if a file cannot be written
     * @throws IllegalStateException if a module does not compile or cannot be defined
     */
    @NotNull
    static synchronized Path modulesDirectory() {
        if (modules != null) {
            return modules;
        }
        final String fork = System.getProperty("parison.test.fork", "1");
        final Path root = Path.of("target", "view-fixture-" + fork);
        final Path directory = Path.of("target", "view-modules-" + fork);
        try {
            Files.createDirectories(directory);
            final Path first = compile(root.resolve("host-1.0"), merged(FIRST_MINOR), List.of());
            final Path second = compile(root.resolve("host-1.1"), merged(SECOND_MINOR), List.of());
            final Path printer = compile(root.resolve("printer"), PRINTER_SOURCES, List.of(first));
            writeJar(directory, "test-cards.jar", second, manifest(List.of(second), "fixture.cards.CardsModule"));
            writeJar(directory, "test-cardprint.jar", printer, manifest(List.of(printer, second),
                    "fixture.print.PrintModule"));
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        modules = directory;
        return directory;
    }

    /**
     * Returns the host's sources with one minor's view and mapper.
     *
     * @param minor the view and mapper of the minor
     * @return all sources of the host
     */
    @NotNull
    private static Map<String, String> merged(@NotNull final Map<String, String> minor) {
        final Map<String, String> sources = new LinkedHashMap<>(HOST_SOURCES);
        sources.putAll(minor);
        return sources;
    }

    /**
     * Compiles sources into a fresh class directory.
     *
     * @param root    the directory for sources and classes
     * @param sources the sources by file path
     * @param extra   class directories to compile against besides the module API
     * @return the class directory
     * @throws IOException if a file cannot be written
     */
    @NotNull
    private static Path compile(@NotNull final Path root,
                                @NotNull final Map<String, String> sources,
                                @NotNull final List<Path> extra) throws IOException {
        final Path sourceDirectory = Files.createDirectories(root.resolve("src"));
        final Path classes = Files.createDirectories(root.resolve("classes"));
        final List<String> path = new ArrayList<>(classPath());
        extra.forEach(entry -> path.add(entry.toString()));
        final List<String> arguments = new ArrayList<>(List.of("-proc:none", "-nowarn", "-d", classes.toString(),
                "-cp", String.join(File.pathSeparator, path)));
        for (final Map.Entry<String, String> source : sources.entrySet()) {
            final Path file = sourceDirectory.resolve(source.getKey());
            Files.createDirectories(Objects.requireNonNull(file.getParent()));
            Files.writeString(file, source.getValue(), StandardCharsets.UTF_8);
            arguments.add(file.toString());
        }
        final JavaCompiler compiler = Objects.requireNonNull(ToolProvider.getSystemJavaCompiler(),
                "the tests need a JDK with javac");
        final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        final int status = compiler.run(null, errors, errors, arguments.toArray(String[]::new));
        if (status != 0) {
            throw new IllegalStateException("The view fixture in " + root + " does not compile: "
                    + errors.toString(StandardCharsets.UTF_8));
        }
        return classes;
    }

    /**
     * Writes a module jar from a class directory and a manifest, replacing an earlier one atomically.
     *
     * @param directory the directory of the jars
     * @param name      the jar's file name
     * @param classes   the class directory
     * @param manifest  the module manifest
     * @throws IOException if the jar cannot be written
     */
    private static void writeJar(@NotNull final Path directory,
                                 @NotNull final String name,
                                 @NotNull final Path classes,
                                 @NotNull final ModuleManifest manifest) throws IOException {
        final Path temporary = directory.resolve(name + ".tmp");
        try (OutputStream output = Files.newOutputStream(temporary);
             JarOutputStream entries = new JarOutputStream(output);
             Stream<Path> files = Files.walk(classes)) {
            for (final Path file : files.filter(each -> each.toString().endsWith(".class")).sorted().toList()) {
                entries.putNextEntry(new JarEntry(classes.relativize(file).toString().replace(File.separatorChar,
                        '/')));
                try (InputStream input = Files.newInputStream(file)) {
                    input.transferTo(entries);
                }
                entries.closeEntry();
            }
            entries.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
            entries.write(manifest.toJson().getBytes(StandardCharsets.UTF_8));
            entries.closeEntry();
        }
        Files.move(temporary, directory.resolve(name), StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Returns the class path the fixtures compile against: the module API and what its signatures name.
     *
     * @return the entries
     */
    @NotNull
    private static List<String> classPath() {
        final List<String> entries = new ArrayList<>();
        for (final Class<?> type : List.of(ModuleDefinition.class, DataVersion.class, SimpleTypeRegistry.class,
                JsonNode.class, TreeNode.class)) {
            entries.add(location(type).toString());
        }
        return entries;
    }

    /**
     * Returns where a class was loaded from.
     *
     * @param type the class
     * @return its jar or class directory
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
     * Defines a compiled module and makes its manifest.
     *
     * @param classes    the class directories, the module's first
     * @param entryPoint the module class
     * @return the manifest
     */
    @NotNull
    private static ModuleManifest manifest(@NotNull final List<Path> classes, @NotNull final String entryPoint) {
        final URL[] urls = classes.stream().map(ViewModulesFixture::url).toArray(URL[]::new);
        try (URLClassLoader loader = new URLClassLoader(urls, ViewModulesFixture.class.getClassLoader())) {
            final Class<? extends ParisonModule> type = Class.forName(entryPoint, true, loader)
                    .asSubclass(ParisonModule.class);
            return ModuleManifest.of(ModuleDefinition.of(type.getConstructor().newInstance()), type);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final ClassNotFoundException | NoSuchMethodException | InstantiationException
                       | IllegalAccessException | InvocationTargetException exception) {
            throw new IllegalStateException("The fixture " + entryPoint + " cannot be defined", exception);
        }
    }

    /**
     * Turns a class directory into a URL.
     *
     * @param directory the directory
     * @return its URL
     */
    @NotNull
    private static URL url(@NotNull final Path directory) {
        try {
            return directory.toUri().toURL();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
