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
 * Builds a directory of real module jars for the tests of the Map module's extension surface: the Map module's jar as
 * the build made it, and the jar of {@code test.mapper}, a module that exists for these tests only and is never
 * shipped.
 *
 * <p>{@code test.mapper} depends on the Map module and contributes the object kind {@code npc-spot} (Tiled type
 * {@code npc_spot}, a location, a schema with the enum {@code face} of {@code down} and {@code up}, and the payload
 * {@value #SPOT}). The payload type is in data version 2: version 1 named its one field {@code who}, version 2 names it
 * {@code character}. It keeps schedules, documents of type {@code schedule} stored whole: a name and a list
 * {@code places} of location references. Their one format {@code places} writes {@code schedule.places}: per place a
 * line with the target, the location's name or {@code missing}, its cell, and the number of problems its map has, all
 * read through the service {@code core.map/maps@1}; {@code no maps} when the service is not there.
 *
 * <p>It also contributes the format {@code strict-grid} to the Map module's maps, which writes {@code strict.txt}
 * with the map's orientation. It refuses a map that is not orthogonal before writing, naming {@code tmx} instead, and
 * an infinite map while it writes, naming nothing, so the tests see both kinds of refusal.
 *
 * <p>The module is compiled against the module API and the Map module's jar, into a directory that is not on the test
 * class path, so the server loads it as it loads any third-party jar.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapContributorFixture {

    /**
     * The id of the fixture module.
     */
    public static final String ID = "test.mapper";

    /**
     * The id of the module's payload type, which it keeps on map objects.
     */
    public static final String SPOT = ID + ":spot";

    /**
     * The entry point of the fixture module.
     */
    private static final String ENTRY_POINT = "fixture.mapper.MapperModule";

    /**
     * The file name of the Map module's jar in the directory of the test modules.
     */
    private static final String MAP_JAR = "parison-module-map.jar";

    /**
     * The sources of the fixture module, by file path.
     */
    private static final Map<String, String> SOURCES = Map.ofEntries(
            Map.entry("fixture/mapper/MapperModule.java", """
                    package fixture.mapper;

                    import de.splatgames.parison.module.api.document.DocumentType;
                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;
                    import de.splatgames.parison.module.api.payload.PayloadType;

                    public final class MapperModule implements ParisonModule {
                        public static final ModuleId ID = ModuleId.of("test.mapper");
                        public static final PayloadType SPOT = PayloadType.of(ID, "spot");
                        public static final DocumentType<Schedule> SCHEDULE = DocumentType.of(ID, "schedule",
                                Schedule.class);

                        public MapperModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            final ModuleId maps = ModuleId.of("core.map");
                            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Mapper")
                                    .dependsOn(maps, "^0.1")
                                    .integration(maps, () -> new MapperMaps());
                            module.payload(SPOT, SpotData.CURRENT, new SpotData());
                            module.document(SCHEDULE).data(SpotData.FIRST, new ScheduleData())
                                    .initial(Schedule::empty).format(new SchedulePlaces());
                        }
                    }
                    """),
            Map.entry("fixture/mapper/MapperMaps.java", """
                    package fixture.mapper;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.parison.map.api.MapApi;
                    import de.splatgames.parison.map.api.object.ObjectShape;
                    import de.splatgames.parison.map.api.extension.ObjectKind;
                    import de.splatgames.parison.map.api.schema.PropertySchema;
                    import de.splatgames.parison.module.api.LocalizedText;
                    import de.splatgames.parison.module.api.extension.IntegrationSpec;
                    import de.splatgames.parison.module.api.extension.ModuleIntegration;

                    final class MapperMaps implements ModuleIntegration {
                        @Override
                        public void define(IntegrationSpec spec) {
                            spec.contributeFormat(MapApi.MAP, new DataVersion(1), new StrictGrid());
                            spec.contribute(MapApi.OBJECT_KINDS, ObjectKind.builder("npc-spot")
                                    .displayName(LocalizedText.of("NPC spot"))
                                    .icon("user-round")
                                    .shapes(ObjectShape.POINT)
                                    .tmxType("npc_spot")
                                    .location()
                                    .schema(PropertySchema.builder().enumeration("face", "down", "up").build())
                                    .payload(MapperModule.SPOT)
                                    .build());
                        }
                    }
                    """),
            Map.entry("fixture/mapper/StrictGrid.java", """
                    package fixture.mapper;

                    import de.splatgames.parison.map.api.tilemap.TileMap;
                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileSet;
                    import de.splatgames.parison.module.api.format.FormatContext;
                    import de.splatgames.parison.module.api.format.FormatRefusal;
                    import de.splatgames.parison.module.api.format.FormatRefusedException;
                    import java.util.Map;
                    import java.util.Optional;

                    final class StrictGrid implements DocumentFormat<TileMap> {
                        @Override
                        public String name() {
                            return "strict-grid";
                        }

                        @Override
                        public String displayName() {
                            return "Strict grid";
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file("strict.txt");
                        }

                        @Override
                        public Optional<FormatRefusal> refusal(TileMap content) {
                            if (content.head().orientation().equals("orthogonal")) {
                                return Optional.empty();
                            }
                            return Optional.of(FormatRefusal.of("A strict grid needs an orthogonal map; this one is "
                                    + content.head().orientation() + ".", Map.of("de", "Ein strenges Raster braucht "
                                    + "eine orthogonale Karte.", "ja", "厳密なグリッドには直交マップが必要です。"))
                                    .instead("tmx"));
                        }

                        @Override
                        public FileSet write(TileMap content) {
                            return this.write(content, FormatContext.empty());
                        }

                        @Override
                        public FileSet write(TileMap content, FormatContext context) {
                            if (content.head().infinite()) {
                                throw new FormatRefusedException(FormatRefusal.of("A strict grid needs a map of "
                                        + "fixed size, which only writing finds out, for this test.", Map.of()));
                            }
                            return FileSet.builder().text("strict.txt", content.head().orientation() + "\\n")
                                    .build();
                        }
                    }
                    """),
            Map.entry("fixture/mapper/Schedule.java", """
                    package fixture.mapper;

                    import de.splatgames.parison.map.api.LocationRef;
                    import java.util.List;

                    public record Schedule(String name, List<LocationRef> places) {
                        public static Schedule empty() {
                            return new Schedule("", List.of());
                        }
                    }
                    """),
            Map.entry("fixture/mapper/SchedulePlaces.java", """
                    package fixture.mapper;

                    import de.splatgames.parison.map.api.Location;
                    import de.splatgames.parison.map.api.LocationRef;
                    import de.splatgames.parison.map.api.MapApi;
                    import de.splatgames.parison.map.api.Maps;
                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileSet;
                    import de.splatgames.parison.module.api.format.FormatContext;
                    import java.util.Optional;

                    final class SchedulePlaces implements DocumentFormat<Schedule> {
                        @Override
                        public String name() {
                            return "places";
                        }

                        @Override
                        public String displayName() {
                            return "Places";
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file("schedule.places");
                        }

                        @Override
                        public FileSet write(Schedule content) {
                            return this.write(content, FormatContext.empty());
                        }

                        @Override
                        public FileSet write(Schedule content, FormatContext context) {
                            final Optional<Maps> maps = context.services().find(MapApi.MAPS, "^1.1");
                            if (maps.isEmpty()) {
                                return FileSet.builder().text("schedule.places", "no maps\\n").build();
                            }
                            final StringBuilder lines = new StringBuilder();
                            for (final LocationRef place : content.places()) {
                                final Optional<Location> found = maps.get().location(place);
                                lines.append(place.target()).append('\\t')
                                        .append(found.map(Location::name).orElse("missing")).append('\\t')
                                        .append(found.map(location -> location.cell().toString()).orElse("-"))
                                        .append('\\t').append("problems:")
                                        .append(maps.get().problems(place.map().id()).size()).append('\\n');
                            }
                            return FileSet.builder().text("schedule.places", lines.toString()).build();
                        }
                    }
                    """),
            Map.entry("fixture/mapper/ScheduleData.java", """
                    package fixture.mapper;

                    import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
                    import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
                    import de.splatgames.aether.datafixers.api.schema.Schema;
                    import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
                    import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;

                    public final class ScheduleData implements DataFixerBootstrap {
                        @Override
                        public void registerSchemas(SchemaRegistry schemas) {
                            schemas.register(new Schema(SpotData.FIRST, new SimpleTypeRegistry()));
                        }

                        @Override
                        public void registerFixes(FixRegistrar fixes) {
                        }
                    }
                    """),
            Map.entry("fixture/mapper/SpotData.java", """
                    package fixture.mapper;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.aether.datafixers.api.TypeReference;
                    import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
                    import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
                    import de.splatgames.aether.datafixers.api.fix.DataFix;
                    import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
                    import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
                    import de.splatgames.aether.datafixers.api.schema.Schema;
                    import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
                    import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;

                    public final class SpotData implements DataFixerBootstrap {
                        public static final DataVersion FIRST = new DataVersion(1);
                        public static final DataVersion CURRENT = new DataVersion(2);

                        @Override
                        public void registerSchemas(SchemaRegistry schemas) {
                            schemas.register(new Schema(FIRST, new SimpleTypeRegistry()));
                            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
                        }

                        @Override
                        public void registerFixes(FixRegistrar fixes) {
                            fixes.register(MapperModule.SPOT.typeReference(), new DataFix<Object>() {
                                @Override
                                public String name() {
                                    return "who-to-character";
                                }

                                @Override
                                public DataVersion fromVersion() {
                                    return FIRST;
                                }

                                @Override
                                public DataVersion toVersion() {
                                    return CURRENT;
                                }

                                @Override
                                public Dynamic<Object> apply(TypeReference type, Dynamic<Object> input,
                                                             DataFixerContext context) {
                                    return input.getOptional("who")
                                            .map(who -> input.remove("who").set("character", who)).orElse(input);
                                }
                            });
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
    private MapContributorFixture() {
    }

    /**
     * Returns the directory with the Map module's jar and the fixture module's jar, writing it on the first call in a
     * test JVM.
     *
     * <p>Each test JVM writes a directory of its own, once, for the reasons
     * {@link ContributorFixture#modulesDirectory()} gives.
     *
     * @return the directory, for the server's {@code parison.modules.directory}
     */
    @NotNull
    public static synchronized Path modulesDirectory() {
        if (modules != null) {
            return modules;
        }
        final Path directory = Path.of("target", "mapper-modules-" + System.getProperty("parison.test.fork", "1"));
        try {
            Files.createDirectories(directory);
            final Path map = directory.resolve(MAP_JAR + ".tmp");
            Files.copy(mapJar(), map, StandardCopyOption.REPLACE_EXISTING);
            Files.move(map, directory.resolve(MAP_JAR), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            final Path mapper = directory.resolve("test-mapper.jar.tmp");
            writeJar(mapper);
            Files.move(mapper, directory.resolve("test-mapper.jar"), StandardCopyOption.REPLACE_EXISTING,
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
                "mapper-fixture-" + System.getProperty("parison.test.fork", "1")));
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
            throw new IllegalStateException("The mapper fixture does not compile: "
                    + errors.toString(StandardCharsets.UTF_8));
        }
        compiled = classes;
        return classes;
    }

    /**
     * Returns the class path the fixture compiles against: the module API, what its signatures name, and the Map
     * module's jar for the Map module's API.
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
        entries.add(mapJar().toString());
        return String.join(File.pathSeparator, entries);
    }

    /**
     * Returns the Map module's jar as the build copied it for the tests.
     *
     * @return the jar
     */
    @NotNull
    private static Path mapJar() {
        return Path.of(Objects.requireNonNull(System.getProperty("parison.test.modules"),
                "the build sets parison.test.modules")).resolve(MAP_JAR);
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
        try (URLClassLoader loader = new URLClassLoader(new URL[] {classes.toUri().toURL(), mapJar().toUri().toURL()},
                MapContributorFixture.class.getClassLoader())) {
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
