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

package de.splatgames.parison.server.platform.modules.loading;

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

/**
 * Builds the jars of fixture modules that extend each other: a map editor {@code acme.maps} with an extension point
 * and modules that contribute to it, some correctly and some in the ways the server refuses.
 *
 * <p>The fixtures are compiled from the sources below when first needed, into a directory that is not on the test
 * class path. The server's module class loaders fall back to the test class path for classes a jar lacks, so a fixture
 * compiled with the tests would always find the map editor's API; compiled apart, a module whose target is missing
 * truly lacks the target's classes.
 *
 * <p>Every fixture module appends its id and a comma to the system property {@value #DEFINED} when its
 * {@code define} runs, and the NPC integration appends {@code acme.npc} to {@value #INTEGRATED} when it is created,
 * so tests can see the load order and whether an integration ran.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExtensionFixtures {

    /**
     * The system property every fixture module's {@code define} appends its id to.
     */
    public static final String DEFINED = "parison.fixture.defined";

    /**
     * The system property the NPC integration appends its module id to when it is created.
     */
    public static final String INTEGRATED = "parison.fixture.integrated";

    /**
     * The entry point of the map editor.
     */
    public static final String MAPS = "acme.maps.MapsModule";

    /**
     * The entry point of the NPC module.
     */
    public static final String NPC = "acme.npc.NpcModule";

    /**
     * The entry point of the module whose contributions are partly refused.
     */
    public static final String MIXED = "acme.mixed.MixedModule";

    /**
     * The entry class of the module whose spawn kind declares its payload type itself.
     */
    public static final String BRINGER = "acme.bringer.BringerModule";

    /**
     * The entry point of the module whose integration throws.
     */
    public static final String THROWER = "acme.thrower.ThrowerModule";

    /**
     * The entry point of the module whose contribution throws when used.
     */
    public static final String FAULTY = "acme.faulty.FaultyModule";

    /**
     * The entry point of the module that wants a newer map editor.
     */
    public static final String FUTURE = "acme.future.FutureModule";

    /**
     * The sources of the fixtures, by file path.
     */
    private static final Map<String, String> SOURCES = Map.ofEntries(
            Map.entry("acme/maps/api/MapsApi.java", """
                    package acme.maps.api;

                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.extension.ExtensionPoint;

                    public final class MapsApi {
                        public static final ModuleId ID = ModuleId.of("acme.maps");
                        public static final ExtensionPoint<SpawnKind> SPAWN_KINDS =
                                ExtensionPoint.of(ID, "spawn-kinds", 1, SpawnKind.class);

                        private MapsApi() {
                        }
                    }
                    """),
            Map.entry("acme/maps/api/SpawnKind.java", """
                    package acme.maps.api;

                    import de.splatgames.parison.module.api.format.ProjectDocuments;

                    public interface SpawnKind {
                        String describe(String spawn, ProjectDocuments project);
                    }
                    """),
            Map.entry("acme/maps/api/terrain/TerrainKind.java", """
                    package acme.maps.api.terrain;

                    public interface TerrainKind {
                        String label();
                    }
                    """),
            Map.entry("acme/maps/MapsModule.java", """
                    package acme.maps;

                    import acme.maps.api.MapsApi;
                    import de.splatgames.parison.module.api.document.DocumentType;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;

                    public final class MapsModule implements ParisonModule {
                        public static final DocumentType<SpawnMap> MAP =
                                DocumentType.of(MapsApi.ID, "map", SpawnMap.class);

                        public MapsModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            acme.Trace.defined("acme.maps");
                            module.id(MapsApi.ID).version("1.0.0").requiresHost("^0.1").displayName("Maps")
                                    .extensionPoint(MapsApi.SPAWN_KINDS);
                            module.document(MAP).data(acme.Trace.CURRENT, new acme.Trace()).initial(SpawnMap::empty)
                                    .format(new SpawnFormat());
                        }
                    }
                    """),
            Map.entry("acme/maps/SpawnMap.java", """
                    package acme.maps;

                    import java.util.List;

                    public record SpawnMap(List<String> spawns) {
                        public static SpawnMap empty() {
                            return new SpawnMap(List.of());
                        }
                    }
                    """),
            Map.entry("acme/maps/SpawnFormat.java", """
                    package acme.maps;

                    import acme.maps.api.MapsApi;
                    import acme.maps.api.SpawnKind;
                    import de.splatgames.parison.module.api.extension.Contributed;
                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileSet;
                    import de.splatgames.parison.module.api.format.FormatContext;

                    public final class SpawnFormat implements DocumentFormat<SpawnMap> {
                        @Override
                        public String name() {
                            return "spawns";
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file("spawns.txt");
                        }

                        @Override
                        public String displayName() {
                            return "Spawns";
                        }

                        @Override
                        public FileSet write(SpawnMap content) {
                            return write(content, FormatContext.empty());
                        }

                        @Override
                        public FileSet write(SpawnMap content, FormatContext context) {
                            final StringBuilder text = new StringBuilder();
                            for (final String spawn : content.spawns()) {
                                text.append(spawn);
                                for (final Contributed<SpawnKind> kind : context.extensions().of(MapsApi.SPAWN_KINDS)) {
                                    kind.call(extension -> extension.describe(spawn, context.project()))
                                            .ifPresent(description -> text.append(' ').append(description));
                                }
                                text.append('\\n');
                            }
                            return FileSet.builder().text("spawns.txt", text.toString()).build();
                        }
                    }
                    """),
            Map.entry("acme/Trace.java", """
                    package acme;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
                    import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
                    import de.splatgames.aether.datafixers.api.schema.Schema;
                    import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
                    import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;

                    public final class Trace implements DataFixerBootstrap {
                        public static final DataVersion CURRENT = new DataVersion(1);

                        public static void defined(String id) {
                            System.setProperty("parison.fixture.defined",
                                    System.getProperty("parison.fixture.defined", "") + id + ",");
                        }

                        @Override
                        public void registerSchemas(SchemaRegistry schemas) {
                            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
                        }

                        @Override
                        public void registerFixes(FixRegistrar fixes) {
                        }
                    }
                    """),
            Map.entry("acme/bringer/BringerModule.java", """
                    package acme.bringer;

                    import acme.maps.api.MapsApi;
                    import acme.maps.api.SpawnKind;
                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;
                    import de.splatgames.parison.module.api.data.DataFixers;
                    import de.splatgames.parison.module.api.format.ProjectDocuments;
                    import de.splatgames.parison.module.api.payload.PayloadContribution;
                    import de.splatgames.parison.module.api.payload.PayloadDefinition;
                    import de.splatgames.parison.module.api.payload.PayloadType;
                    import java.util.Optional;

                    public final class BringerModule implements ParisonModule {
                        public static final ModuleId ID = ModuleId.of("acme.bringer");

                        public BringerModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            final ModuleId maps = ModuleId.of("acme.maps");
                            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Bringer")
                                    .optionalDependency(maps, "^1.0").integration(maps, () -> spec ->
                                            spec.contribute(MapsApi.SPAWN_KINDS, new Kind()));
                        }

                        static final class Kind implements SpawnKind, PayloadContribution {
                            @Override
                            public String describe(String spawn, ProjectDocuments project) {
                                return "brought";
                            }

                            @Override
                            public PayloadType type() {
                                return PayloadType.of(ID, "camp");
                            }

                            @Override
                            public DataVersion version() {
                                return new DataVersion(1);
                            }

                            @Override
                            public Optional<PayloadDefinition> declaration() {
                                return Optional.of(PayloadDefinition.of(type(), version(),
                                        DataFixers.none(version())));
                            }
                        }
                    }
                    """),
            Map.entry("acme/npc/NpcModule.java", """
                    package acme.npc;

                    import de.splatgames.parison.module.api.document.DocumentType;
                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;

                    public final class NpcModule implements ParisonModule {
                        public static final DocumentType<Cast> CAST =
                                DocumentType.of(ModuleId.of("acme.npc"), "cast", Cast.class);

                        public NpcModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            acme.Trace.defined("acme.npc");
                            final ModuleId maps = ModuleId.of("acme.maps");
                            module.id(ModuleId.of("acme.npc")).version("1.0.0").requiresHost("^0.1")
                                    .displayName("Characters").optionalDependency(maps, "^1.0")
                                    .integration(maps, () -> new NpcMaps());
                            module.document(CAST).data(acme.Trace.CURRENT, new acme.Trace()).initial(Cast::empty);
                        }
                    }
                    """),
            Map.entry("acme/npc/Cast.java", """
                    package acme.npc;

                    import java.util.List;

                    public record Cast(List<String> names) {
                        public static Cast empty() {
                            return new Cast(List.of());
                        }
                    }
                    """),
            Map.entry("acme/npc/NpcMaps.java", """
                    package acme.npc;

                    import acme.maps.api.MapsApi;
                    import acme.maps.api.SpawnKind;
                    import de.splatgames.parison.module.api.extension.IntegrationSpec;
                    import de.splatgames.parison.module.api.extension.ModuleIntegration;
                    import de.splatgames.parison.module.api.format.ProjectDocument;
                    import de.splatgames.parison.module.api.format.ProjectDocuments;

                    final class NpcMaps implements ModuleIntegration, SpawnKind {
                        NpcMaps() {
                            System.setProperty("parison.fixture.integrated",
                                    System.getProperty("parison.fixture.integrated", "") + "acme.npc,");
                        }

                        @Override
                        public void define(IntegrationSpec spec) {
                            spec.contribute(MapsApi.SPAWN_KINDS, this);
                        }

                        @Override
                        public String describe(String spawn, ProjectDocuments project) {
                            for (final ProjectDocument<Cast> cast : project.documents(NpcModule.CAST)) {
                                if (cast.content().names().contains(spawn)) {
                                    return "npc=" + cast.name();
                                }
                            }
                            return null;
                        }
                    }
                    """),
            Map.entry("acme/mixed/MixedModule.java", """
                    package acme.mixed;

                    import acme.maps.api.MapsApi;
                    import acme.maps.api.SpawnKind;
                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;
                    import de.splatgames.parison.module.api.extension.ExtensionPoint;
                    import de.splatgames.parison.module.api.extension.IntegrationSpec;
                    import de.splatgames.parison.module.api.extension.ModuleIntegration;

                    public final class MixedModule implements ParisonModule {
                        public MixedModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            acme.Trace.defined("acme.mixed");
                            final ModuleId maps = ModuleId.of("acme.maps");
                            module.id(ModuleId.of("acme.mixed")).version("1.0.0").requiresHost("^0.1")
                                    .displayName("Mixed").optionalDependency(maps, "^1.0")
                                    .integration(maps, () -> new Mixed());
                        }

                        static final class Mixed implements ModuleIntegration {
                            @Override
                            @SuppressWarnings({"unchecked", "rawtypes"})
                            public void define(IntegrationSpec spec) {
                                final SpawnKind guard = (spawn, project) -> "guard";
                                spec.contribute(MapsApi.SPAWN_KINDS, guard);
                                spec.contribute(ExtensionPoint.of(MapsApi.ID, "spawn-kinds", 2, SpawnKind.class),
                                        guard);
                                spec.contribute(ExtensionPoint.of(MapsApi.ID, "weather", 1, SpawnKind.class), guard);
                                spec.contribute((ExtensionPoint) MapsApi.SPAWN_KINDS, "not a kind");
                            }
                        }
                    }
                    """),
            Map.entry("acme/thrower/ThrowerModule.java", """
                    package acme.thrower;

                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;

                    public final class ThrowerModule implements ParisonModule {
                        public ThrowerModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            acme.Trace.defined("acme.thrower");
                            final ModuleId maps = ModuleId.of("acme.maps");
                            module.id(ModuleId.of("acme.thrower")).version("1.0.0").requiresHost("^0.1")
                                    .displayName("Thrower").optionalDependency(maps, "^1.0")
                                    .integration(maps, () -> spec -> {
                                        throw new IllegalStateException("no maps for me");
                                    });
                        }
                    }
                    """),
            Map.entry("acme/faulty/FaultyModule.java", """
                    package acme.faulty;

                    import acme.maps.api.MapsApi;
                    import acme.maps.api.SpawnKind;
                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;
                    import de.splatgames.parison.module.api.extension.ModuleIntegration;

                    public final class FaultyModule implements ParisonModule {
                        public FaultyModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            acme.Trace.defined("acme.faulty");
                            final ModuleId maps = ModuleId.of("acme.maps");
                            module.id(ModuleId.of("acme.faulty")).version("1.0.0").requiresHost("^0.1")
                                    .displayName("Faulty").optionalDependency(maps, "^1.0")
                                    .integration(maps, () -> new Faulty());
                        }

                        static final class Faulty implements ModuleIntegration {
                            @Override
                            public void define(de.splatgames.parison.module.api.extension.IntegrationSpec spec) {
                                final SpawnKind broken = (spawn, project) -> {
                                    throw new IllegalStateException("broken kind");
                                };
                                spec.contribute(MapsApi.SPAWN_KINDS, broken);
                            }
                        }
                    }
                    """),
            Map.entry("acme/future/FutureModule.java", """
                    package acme.future;

                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;

                    public final class FutureModule implements ParisonModule {
                        public FutureModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            acme.Trace.defined("acme.future");
                            final ModuleId maps = ModuleId.of("acme.maps");
                            module.id(ModuleId.of("acme.future")).version("1.0.0").requiresHost("^0.1")
                                    .displayName("Future").optionalDependency(maps, "^2.0")
                                    .integration(maps, () -> spec -> {
                                        throw new AssertionError("The integration with an older map editor ran");
                                    });
                        }
                    }
                    """));

    /**
     * The compiled fixtures, or {@code null} before the first use.
     */
    @Nullable
    private static Path compiled;

    /**
     * Prevents instantiation; the class only offers static helpers.
     */
    private ExtensionFixtures() {
    }

    /**
     * Writes the jar of one fixture module: the classes of its packages, the shared {@code acme} helper, and the
     * manifest its declaration produces.
     *
     * @param directory  the directory to write into
     * @param file       the jar file name
     * @param entryPoint the binary name of the module class
     * @param packages   the packages whose classes the jar contains, such as {@code acme.maps}; subpackages are not
     *                   included unless listed
     * @return the jar
     */
    @NotNull
    public static Path jar(@NotNull final Path directory,
                           @NotNull final String file,
                           @NotNull final String entryPoint,
                           @NotNull final String... packages) {
        final Path classes = compiled();
        final Path jar = directory.resolve(file);
        try {
            Files.createDirectories(directory);
            final String manifest = manifest(classes, entryPoint).toJson();
            try (OutputStream output = Files.newOutputStream(jar);
                 JarOutputStream entries = new JarOutputStream(output)) {
                final List<String> folders = new ArrayList<>(List.of(packages));
                folders.add("acme");
                for (final String folder : folders) {
                    final Path path = classes.resolve(folder.replace('.', '/'));
                    try (Stream<Path> children = Files.list(path)) {
                        for (final Path child : children.filter(child -> child.toString().endsWith(".class"))
                                .sorted().toList()) {
                            entries.putNextEntry(new JarEntry(classes.relativize(child).toString()
                                    .replace(File.separatorChar, '/')));
                            try (InputStream input = Files.newInputStream(child)) {
                                input.transferTo(entries);
                            }
                            entries.closeEntry();
                        }
                    }
                }
                entries.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
                entries.write(manifest.getBytes(StandardCharsets.UTF_8));
                entries.closeEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        System.clearProperty(DEFINED);
        return jar;
    }

    /**
     * Compiles the fixtures once per test JVM.
     *
     * <p>The test JVMs run side by side, and each compiles into a directory of its own: a JVM that loaded a fixture
     * while another rewrote the class file would read half a class.
     *
     * @return the directory with the compiled classes
     */
    @NotNull
    private static synchronized Path compiled() {
        if (compiled != null) {
            return compiled;
        }
        try {
            final Path root = Files.createDirectories(Path.of("target",
                    "extension-fixtures-" + System.getProperty("parison.test.fork", "1")));
            final Path sources = Files.createDirectories(root.resolve("src"));
            final Path classes = Files.createDirectories(root.resolve("classes"));
            final List<String> arguments = new ArrayList<>(List.of("-proc:none", "-nowarn", "-d", classes.toString(),
                    "-cp", classPath()));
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
                throw new IllegalStateException("The extension fixtures do not compile: "
                        + errors.toString(StandardCharsets.UTF_8));
            }
            compiled = classes;
            return classes;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Returns the class path the fixtures compile against: the module API and what its signatures name.
     *
     * @return the class path text
     */
    @NotNull
    private static String classPath() {
        final List<String> entries = new ArrayList<>();
        for (final Class<?> type : List.of(ModuleDefinition.class, DataVersion.class, SimpleTypeRegistry.class)) {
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
     * Builds the manifest of a fixture module from its declaration.
     *
     * @param classes    the compiled fixtures
     * @param entryPoint the module class
     * @return the manifest
     */
    @NotNull
    private static ModuleManifest manifest(@NotNull final Path classes, @NotNull final String entryPoint) {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {classes.toUri().toURL()},
                ExtensionFixtures.class.getClassLoader())) {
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
}
