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

package de.splatgames.parison.module.api.manifest;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.legal.ModuleLegal;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.InvocationTargetException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Generates the manifest of a module at build time, from the module's own declaration and, for a module with a
 * browser UI, from the built UI.
 *
 * <p>The module's build runs {@link #main(String[])} after compiling, with the module class, the class output
 * directory and optionally the bundle descriptor of the UI build. The writer instantiates the module, checks its
 * declaration with {@link ModuleDefinition#of(ParisonModule)} and writes {@value ModuleManifest#RESOURCE} below the
 * output directory, so the manifest always matches the code and never has to be written by hand. A declaration with
 * problems fails the build with the list of problems.
 *
 * <h2>The UI section</h2>
 * The UI build of {@code @parison/module-sdk/vite} writes the module's UI into {@value ModuleManifest#UI_DIRECTORY}
 * below the class output directory and a bundle descriptor, by default {@code target/parison-ui/bundle.json}, outside
 * it. The descriptor is a JSON object:
 * <pre>{@code
 * { "formatVersion": 1, "module": "acme.quests", "entry": "entry-3f2a1b9c.js", "styles": ["style-9a8b7c6d.css"],
 *   "files": ["chunks/LogEditor-1a2b3c4d.js", "entry-3f2a1b9c.js", "style-9a8b7c6d.css"],
 *   "sdk": "0.1.0", "react": "19.3.1", "radix": "1.8.1", "tailwindcss": "4.3.5" }
 * }</pre>
 * From it the writer fills in {@link ModuleManifest#ui()}:
 * <ul>
 *   <li>It requires the files below the UI directory to be exactly the descriptor's {@code files}. A file on disk the
 *       descriptor does not list is a stale file of an earlier build, and a listed file that is not on disk is a
 *       broken build; either fails with the paths named.</li>
 *   <li>It hashes every file itself, so the hashes describe the bytes that go into the jar.</li>
 *   <li>It requires the descriptor's {@code module} to be the declared module id, and the declared host range
 *       ({@link ModuleDefinition#requiresHost()}) to contain the SDK version the UI was built with, because the SDK
 *       version is the version of the host the UI runs in.</li>
 *   <li>It takes the data version of each document type from the declaration, since the UI's views and the Java side
 *       come from the same jar.</li>
 * </ul>
 * Without a descriptor argument, or when the descriptor file does not exist because the UI build was skipped, the
 * writer writes a manifest without UI and says so. A UI directory that holds files although there is no descriptor
 * fails the build, because those files would end up in the jar without a manifest that describes them. A descriptor
 * path that is a link to a missing file fails as well, since it points at a UI build that went wrong rather than one
 * that was skipped. Nothing is written when any check fails.
 *
 * <h2>What the UI directory may hold</h2>
 * Only regular files and the directories that contain them, because everything below the UI directory goes into the
 * jar. The writer refuses, with the path named:
 * <ul>
 *   <li>a link, whether it is a file below the UI directory, a directory below it, the UI directory itself or one of
 *       {@code META-INF} and {@code META-INF/parison} on the way to it, because a link would put files into the jar
 *       that the writer never checked;</li>
 *   <li>an empty directory below the UI directory, which a stale build leaves behind and the jar would carry;</li>
 *   <li>a descriptor that gives a field twice, or whose {@code formatVersion} is not an integer literal, such as
 *       {@code 1.9}.</li>
 * </ul>
 *
 * <h2>Maven</h2>
 * In a Maven build the writer runs through the exec plugin in the {@code process-classes} phase; a module without a
 * UI leaves out the third argument:
 * {@snippet lang=xml :
 * <plugin>
 *     <groupId>org.codehaus.mojo</groupId>
 *     <artifactId>exec-maven-plugin</artifactId>
 *     <executions>
 *         <execution>
 *             <id>module-manifest</id>
 *             <phase>process-classes</phase>
 *             <goals>
 *                 <goal>java</goal>
 *             </goals>
 *             <configuration>
 *                 <mainClass>de.splatgames.parison.module.api.manifest.ModuleManifestWriter</mainClass>
 *                 <arguments>
 *                     <argument>com.example.ExampleModule</argument>
 *                     <argument>${project.build.outputDirectory}</argument>
 *                     <argument>${project.build.directory}/parison-ui/bundle.json</argument>
 *                 </arguments>
 *             </configuration>
 *         </execution>
 *     </executions>
 * </plugin>
 * }
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleManifest
 * @see ModuleManifest.Ui
 */
public final class ModuleManifestWriter {

    /**
     * The format version of the bundle descriptor this writer reads, the highest it accepts.
     */
    public static final int DESCRIPTOR_FORMAT_VERSION = 1;

    /**
     * Reads the descriptor's JSON text, refusing a field given twice in one object.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    /**
     * The codec of the bundle descriptor, derived from its record.
     */
    private static final Codec<BundleDescriptor> DESCRIPTOR_CODEC = RecordCodecs.derive(MethodHandles.lookup(),
            BundleDescriptor.class);

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ModuleManifestWriter() {
    }

    /**
     * Writes the manifest of a module and prints where it went.
     *
     * @param args the binary name of the module class, the class output directory, and optionally the path of the
     *             bundle descriptor
     * @throws IllegalArgumentException if there are not two or three arguments, or under the conditions of
     *                                  {@link #write(String, Path, Path)}
     * @throws IllegalStateException under the conditions of {@link #write(String, Path, Path)}
     * @throws ModuleDefinitionException if the declaration has problems
     * @throws IOException if a file cannot be read or the manifest cannot be written
     */
    public static void main(@NotNull final String[] args) throws IOException {
        Objects.requireNonNull(args, "args");
        if (args.length != 2 && args.length != 3) {
            throw new IllegalArgumentException("Usage: ModuleManifestWriter <module class> <class output directory> "
                    + "[<bundle descriptor>]");
        }
        final Path outputDirectory = Path.of(args[1]);
        final Path descriptor = args.length == 3 ? Path.of(args[2]) : null;
        final ModuleManifest manifest = writeManifest(args[0], outputDirectory, descriptor);
        final Path written = outputDirectory.resolve(ModuleManifest.RESOURCE);
        if (manifest.ui().isPresent()) {
            System.out.println("Wrote the Parison module manifest " + written + " with the UI of " + descriptor);
        } else if (descriptor == null) {
            System.out.println("Wrote the Parison module manifest " + written + " without a UI");
        } else {
            System.out.println("Wrote the Parison module manifest " + written + " without a UI, because there is no "
                    + "bundle descriptor at " + descriptor);
        }
    }

    /**
     * Writes the manifest of a module without UI below a class output directory.
     *
     * <p>Equivalent to {@code write(moduleClassName, outputDirectory, null)}.
     *
     * @param moduleClassName the binary name of the module class, loaded with the thread's context class loader
     * @param outputDirectory the class output directory
     * @return the written file
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the class is missing, is not a {@link ParisonModule} or cannot be created
     *                                  with its public no-argument constructor
     * @throws IllegalStateException if the UI directory below {@code outputDirectory} holds files
     * @throws ModuleDefinitionException if the declaration has problems
     * @throws IOException if the output directory cannot be read or the manifest cannot be written
     */
    @NotNull
    public static Path write(@NotNull final String moduleClassName, @NotNull final Path outputDirectory)
            throws IOException {
        return write(moduleClassName, outputDirectory, null);
    }

    /**
     * Writes the manifest of a module below a class output directory, with the UI described by a bundle descriptor.
     *
     * <p>The class comment describes how the UI section is made and checked. Nothing is written when a check fails.
     *
     * @param moduleClassName the binary name of the module class, loaded with the thread's context class loader
     * @param outputDirectory the class output directory, which holds the UI below
     *                        {@value ModuleManifest#UI_DIRECTORY}
     * @param uiDescriptor    the bundle descriptor of the UI build; {@code null} or the path of a file that does not
     *                        exist for a module without UI, but not a link to a missing file
     * @return the written file, {@value ModuleManifest#RESOURCE} below {@code outputDirectory}
     * @throws NullPointerException if {@code moduleClassName} or {@code outputDirectory} is {@code null}
     * @throws IllegalArgumentException if the class is missing, is not a {@link ParisonModule} or cannot be created
     *                                  with its public no-argument constructor; or if the descriptor is a link to a
     *                                  missing file, not a file, not JSON, gives a field twice, not a bundle
     *                                  descriptor, of a format version above
     *                                  {@value #DESCRIPTOR_FORMAT_VERSION}, written for another module, built with an
     *                                  SDK outside the declared host range, or lists an invalid or duplicate path
     * @throws IllegalStateException if the files below the UI directory differ from the descriptor's list, a UI file
     *                               is neither a regular file nor a directory, the UI directory or a directory on
     *                               the way to it is a link, a directory below it is empty, or the UI directory
     *                               holds files although there is no descriptor; the message names the paths
     * @throws ModuleDefinitionException if the declaration has problems
     * @throws IOException if a file cannot be read or the manifest cannot be written
     */
    @NotNull
    public static Path write(@NotNull final String moduleClassName,
                             @NotNull final Path outputDirectory,
                             @Nullable final Path uiDescriptor) throws IOException {
        writeManifest(moduleClassName, outputDirectory, uiDescriptor);
        return outputDirectory.resolve(ModuleManifest.RESOURCE);
    }

    /**
     * Builds, checks and writes the manifest.
     *
     * @param moduleClassName the binary name of the module class
     * @param outputDirectory the class output directory
     * @param uiDescriptor    the bundle descriptor, or {@code null}
     * @return the written manifest
     * @throws IOException if a file cannot be read or the manifest cannot be written
     */
    @NotNull
    private static ModuleManifest writeManifest(@NotNull final String moduleClassName,
                                                @NotNull final Path outputDirectory,
                                                @Nullable final Path uiDescriptor) throws IOException {
        Objects.requireNonNull(moduleClassName, "moduleClassName");
        Objects.requireNonNull(outputDirectory, "outputDirectory");
        final Class<? extends ParisonModule> moduleClass = moduleClass(moduleClassName);
        final ParisonModule module = instantiate(moduleClass);
        final ModuleDefinition definition = ModuleDefinition.of(module);
        final ModuleManifest declared = ModuleManifest.of(definition, moduleClass);
        final ModuleManifest manifest = declared.withUi(ui(declared, outputDirectory, uiDescriptor));
        checkLegalResources(manifest, outputDirectory);
        final Path file = outputDirectory.resolve(ModuleManifest.RESOURCE);
        Files.createDirectories(file.getParent());
        Files.writeString(file, manifest.toJson(), StandardCharsets.UTF_8);
        return manifest;
    }

    /**
     * Checks that every resource the legal declaration names exists below the output directory.
     *
     * @param manifest        the manifest
     * @param outputDirectory the class output directory
     * @throws IllegalStateException if a named resource is missing
     */
    private static void checkLegalResources(@NotNull final ModuleManifest manifest,
                                            @NotNull final Path outputDirectory) {
        if (manifest.legal().isEmpty()) {
            return;
        }
        final ModuleLegal legal = manifest.legal().get();
        final java.util.List<String> resources = new java.util.ArrayList<>();
        legal.licenseText().ifPresent(resources::add);
        legal.thirdParty().forEach(notice -> notice.text().ifPresent(resources::add));
        for (final String resource : resources) {
            if (!Files.isRegularFile(outputDirectory.resolve(resource))) {
                throw new IllegalStateException("The legal declaration of " + manifest.id() + " names the resource "
                        + resource + ", which does not exist below " + outputDirectory + "; add the file to the "
                        + "module's resources or remove it from the declaration");
            }
        }
    }

    /**
     * Builds the UI section from the descriptor and the files on disk.
     *
     * @param declared        the manifest of the declaration, without UI
     * @param outputDirectory the class output directory
     * @param uiDescriptor    the bundle descriptor, or {@code null}
     * @return the UI section, or empty if there is no descriptor
     * @throws IOException if a file cannot be read
     */
    @NotNull
    private static Optional<ModuleManifest.Ui> ui(@NotNull final ModuleManifest declared,
                                                  @NotNull final Path outputDirectory,
                                                  @Nullable final Path uiDescriptor) throws IOException {
        final Path uiDirectory = outputDirectory.resolve(ModuleManifest.UI_DIRECTORY);
        requireNoLinkOnTheWay(outputDirectory, uiDirectory);
        if (uiDescriptor != null && Files.notExists(uiDescriptor) && Files.isSymbolicLink(uiDescriptor)) {
            throw new IllegalArgumentException("The bundle descriptor " + uiDescriptor + " is a link to a missing "
                    + "file; rebuild the UI or remove the link");
        }
        if (uiDescriptor == null || Files.notExists(uiDescriptor)) {
            final SortedSet<String> empty = new TreeSet<>();
            final SortedSet<String> present = filesBelow(uiDirectory, empty);
            if (!present.isEmpty()) {
                throw new IllegalStateException("The UI directory " + uiDirectory + " holds files, but there is no "
                        + "bundle descriptor" + (uiDescriptor == null ? "" : " at " + uiDescriptor) + ": "
                        + String.join(", ", present) + "; clean the build");
            }
            requireNoEmptyDirectory(uiDirectory, empty);
            return Optional.empty();
        }
        if (!Files.isRegularFile(uiDescriptor)) {
            throw new IllegalArgumentException("The bundle descriptor " + uiDescriptor + " is not a file");
        }
        final BundleDescriptor descriptor = parseDescriptor(uiDescriptor);
        if (!descriptor.module().equals(declared.id().value())) {
            throw new IllegalArgumentException("The bundle descriptor " + uiDescriptor + " was written for the module "
                    + descriptor.module() + ", but the class declares " + declared.id()
                    + "; give the UI build the module's id");
        }
        if (!declared.requiresHost().matches(descriptor.sdk())) {
            throw new IllegalArgumentException("The module requires the host versions " + declared.requiresHost()
                    + ", but its UI was built with the SDK " + descriptor.sdk() + "; build the UI with an SDK in "
                    + "that range or change the module's requiresHost");
        }
        final SortedSet<String> listed = new TreeSet<>();
        for (final String path : descriptor.files()) {
            if (!ModuleManifest.Ui.isValidPath(path)) {
                throw new IllegalArgumentException("The bundle descriptor " + uiDescriptor + " lists the invalid "
                        + "path \"" + path + "\"");
            }
            if (!listed.add(path)) {
                throw new IllegalArgumentException("The bundle descriptor " + uiDescriptor + " lists the file "
                        + path + " twice");
            }
        }
        final SortedSet<String> empty = new TreeSet<>();
        final SortedSet<String> present = filesBelow(uiDirectory, empty);
        final List<String> stale = new ArrayList<>(present);
        stale.removeAll(listed);
        if (!stale.isEmpty()) {
            throw new IllegalStateException("Stale file" + (stale.size() == 1 ? " " : "s ") + String.join(", ", stale)
                    + " in " + uiDirectory + ", not listed in the bundle descriptor " + uiDescriptor
                    + "; clean the build");
        }
        final List<String> missing = new ArrayList<>(listed);
        missing.removeAll(present);
        if (!missing.isEmpty()) {
            throw new IllegalStateException("The bundle descriptor " + uiDescriptor + " lists "
                    + String.join(", ", missing) + ", missing from " + uiDirectory + "; rebuild the UI");
        }
        requireNoEmptyDirectory(uiDirectory, empty);
        final TreeMap<String, String> files = new TreeMap<>();
        for (final String path : listed) {
            files.put(path, ModuleManifest.Ui.hashOf(Files.readAllBytes(uiDirectory.resolve(path))));
        }
        try {
            return Optional.of(new ModuleManifest.Ui(descriptor.entry(), descriptor.styles(), files, descriptor.sdk(),
                    descriptor.react(), descriptor.radix(), descriptor.tailwindcss(),
                    ModuleManifest.dataVersions(declared.documents())));
        } catch (final IllegalArgumentException exception) {
            throw new IllegalArgumentException("The bundle descriptor " + uiDescriptor + " is invalid: "
                    + exception.getMessage(), exception);
        }
    }

    /**
     * Reads and decodes the bundle descriptor.
     *
     * @param file the descriptor file
     * @return the descriptor
     * @throws IllegalArgumentException if the file is not JSON, gives a field twice, is not a descriptor, is of a
     *                                  format version above {@value #DESCRIPTOR_FORMAT_VERSION}, or its format
     *                                  version is not an integer
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static BundleDescriptor parseDescriptor(@NotNull final Path file) throws IOException {
        final JsonNode tree;
        try {
            tree = MAPPER.readTree(Files.readString(file, StandardCharsets.UTF_8));
        } catch (final JacksonException exception) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " is not valid JSON: "
                    + exception.getOriginalMessage(), exception);
        }
        final JsonNode format = tree.get("formatVersion");
        if (format != null && format.isIntegralNumber()
                && format.bigIntegerValue().compareTo(BigInteger.valueOf(DESCRIPTOR_FORMAT_VERSION)) > 0) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " has format version "
                    + format.bigIntegerValue() + ", but this Parison reads format versions up to "
                    + DESCRIPTOR_FORMAT_VERSION + "; update Parison");
        }
        if (!ModuleManifest.isIntOrNotNumber(format)) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " is invalid: formatVersion must be "
                    + "an integer, was " + format);
        }
        final BundleDescriptor descriptor = DESCRIPTOR_CODEC.parse(JsonNodeOps.INSTANCE, tree).getOrThrow(message ->
                new IllegalArgumentException("The bundle descriptor " + file + " is invalid: " + message));
        if (descriptor.formatVersion() <= 0) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " is invalid: formatVersion must be "
                    + "positive, was " + descriptor.formatVersion());
        }
        return descriptor;
    }

    /**
     * Refuses a link on the way from the class output directory to the UI directory, the UI directory included.
     *
     * <p>{@link #filesBelow(Path, SortedSet)} does not follow links below the UI directory; this closes the way
     * around it, a link at {@code META-INF}, {@code META-INF/parison} or the UI directory itself.
     *
     * @param outputDirectory the class output directory, which may itself be a link
     * @param uiDirectory     the UI directory below it
     * @throws IllegalStateException if a directory on the way is a link; the message names it
     */
    private static void requireNoLinkOnTheWay(@NotNull final Path outputDirectory, @NotNull final Path uiDirectory) {
        Path step = outputDirectory;
        for (final Path name : outputDirectory.relativize(uiDirectory)) {
            step = step.resolve(name);
            if (Files.isSymbolicLink(step)) {
                throw new IllegalStateException("The UI directory " + uiDirectory + " is reached through the link "
                        + step + "; replace links with the directories themselves");
            }
        }
    }

    /**
     * Lists the files below a directory.
     *
     * <p>Directories are walked, not listed; links are not followed.
     *
     * @param directory the directory; a missing directory holds no files
     * @param empty     receives the paths of the empty directories below {@code directory}, relative to it and
     *                  joined with {@code /}; the caller reports them after the files, since a missing file often
     *                  is what left a directory empty
     * @return the paths of the files relative to {@code directory}, joined with {@code /}, sorted
     * @throws IllegalStateException if an entry is neither a regular file nor a directory, such as a link
     * @throws IOException if the directory cannot be read
     */
    @NotNull
    private static SortedSet<String> filesBelow(@NotNull final Path directory,
                                                @NotNull final SortedSet<String> empty) throws IOException {
        final SortedSet<String> files = new TreeSet<>();
        if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return files;
        }
        try (Stream<Path> entries = Files.walk(directory)) {
            for (final Path entry : (Iterable<Path>) entries::iterator) {
                if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                    if (!entry.equals(directory) && isEmptyDirectory(entry)) {
                        empty.add(relativePath(directory, entry));
                    }
                    continue;
                }
                final String relative = relativePath(directory, entry);
                if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IllegalStateException("The UI file " + relative + " in " + directory
                            + " is not a regular file; replace links with the files themselves");
                }
                files.add(relative);
            }
        }
        return files;
    }

    /**
     * Refuses empty directories below the UI directory, which would go into the jar although no file needs them.
     *
     * @param directory the UI directory
     * @param empty     the empty directories below it, as {@link #filesBelow(Path, SortedSet)} found them
     * @throws IllegalStateException if {@code empty} is not empty; the message names the directories
     */
    private static void requireNoEmptyDirectory(@NotNull final Path directory,
                                                @NotNull final SortedSet<String> empty) {
        if (!empty.isEmpty()) {
            throw new IllegalStateException("The UI directory " + directory + " holds the empty "
                    + (empty.size() == 1 ? "directory " : "directories ") + String.join(", ", empty)
                    + "; clean the build");
        }
    }

    /**
     * Tells whether a directory has no entries.
     *
     * @param directory the directory
     * @return {@code true} if it is empty
     * @throws IOException if the directory cannot be read
     */
    private static boolean isEmptyDirectory(@NotNull final Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.findAny().isEmpty();
        }
    }

    /**
     * Returns the path of a file relative to a directory, with {@code /} between the names on every platform.
     *
     * @param directory the directory
     * @param file      a file below it
     * @return the relative path
     */
    @NotNull
    private static String relativePath(@NotNull final Path directory, @NotNull final Path file) {
        final Path relative = directory.relativize(file);
        final StringBuilder text = new StringBuilder();
        for (final Path name : relative) {
            if (!text.isEmpty()) {
                text.append('/');
            }
            text.append(name);
        }
        return text.toString();
    }

    /**
     * Loads the module class.
     *
     * @param name the binary name
     * @return the class
     * @throws IllegalArgumentException if the class is missing or is not a {@link ParisonModule}
     */
    @NotNull
    private static Class<? extends ParisonModule> moduleClass(@NotNull final String name) {
        final Class<?> type;
        try {
            type = Class.forName(name, false, Thread.currentThread().getContextClassLoader());
        } catch (final ClassNotFoundException exception) {
            throw new IllegalArgumentException("The module class " + name + " is not on the class path", exception);
        }
        if (!ParisonModule.class.isAssignableFrom(type)) {
            throw new IllegalArgumentException("The class " + name + " does not implement ParisonModule");
        }
        return type.asSubclass(ParisonModule.class);
    }

    /**
     * Creates the module with its public no-argument constructor.
     *
     * @param moduleClass the module class
     * @return the module
     * @throws IllegalArgumentException if the class has no public no-argument constructor or the constructor fails
     */
    @NotNull
    private static ParisonModule instantiate(@NotNull final Class<? extends ParisonModule> moduleClass) {
        try {
            return moduleClass.getConstructor().newInstance();
        } catch (final NoSuchMethodException | IllegalAccessException | InstantiationException exception) {
            throw new IllegalArgumentException("The module class " + moduleClass.getName() + " needs a public "
                    + "no-argument constructor", exception);
        } catch (final InvocationTargetException exception) {
            throw new IllegalArgumentException("The constructor of " + moduleClass.getName() + " failed: "
                    + exception.getCause(), exception.getCause());
        }
    }

    /**
     * The bundle descriptor the UI build writes, as far as the writer reads it; other fields are ignored.
     *
     * @param formatVersion the format version of the descriptor
     * @param module        the module id the UI was built for
     * @param entry         the entry module
     * @param styles        the stylesheets, in order
     * @param files         every file of the UI output
     * @param sdk           the SDK version the UI was built with
     * @param react         the React version
     * @param radix         the Radix UI version
     * @param tailwindcss   the Tailwind CSS version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BundleDescriptor(int formatVersion,
                                    @NotNull String module,
                                    @NotNull String entry,
                                    @NotNull List<String> styles,
                                    @NotNull List<String> files,
                                    @NotNull SemanticVersion sdk,
                                    @NotNull SemanticVersion react,
                                    @NotNull SemanticVersion radix,
                                    @NotNull SemanticVersion tailwindcss) {
    }
}
