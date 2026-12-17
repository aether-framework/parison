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

package de.splatgames.parison.module.api.testing;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.IntegrationDefinition;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FileHead;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatFixture;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.format.view.ViewFormat;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.FramesDefinition;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.prompt.PromptDefinition;
import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.release.ReleaseNotesSpec;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.scope.ScopeContext;
import de.splatgames.parison.module.api.scope.ScopeDefinition;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeResolver;
import de.splatgames.parison.module.api.scope.ScopeValue;
import de.splatgames.parison.module.api.template.FolderTemplate;
import de.splatgames.parison.module.api.template.FolderTemplateCheck;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Checks a module in its own tests the way the server loads it: its declaration, its illustrations, its releases and
 * screenshots, its integrations against a target, and that it still loads when the target of an integration is
 * absent.
 *
 * <p>A module that integrates with another module tests both sides of the optional dependency:
 * {@snippet lang=java id=testIntegration :
 * final ModuleTester tester = ModuleTester.of(NpcModule.class);
 * final ModulePresence maps = new ModulePresence(ModuleId.of("acme.maps"), SemanticVersion.parse("1.2.0"),
 *         "Maps", List.of(MapsApi.SPAWN_KINDS));
 *
 * final IntegrationOutcome outcome = tester.integrate(maps);
 * final ModuleDefinition alone = tester.withoutModule(ModuleId.of("acme.maps"));
 * }
 *
 * <h2>Without the target</h2>
 * {@link #withoutModule(ModuleId)} defines the module again in a class loader that does not see the target's API,
 * as the server's class loader does not when the target is not installed, and fails if anything the module runs
 * while it is defined touches that API. On Java 25 this catches:
 * <ul>
 *   <li>an integration written as a constructor reference, {@code NpcMaps::new}, whose class implements or is
 *       checked against a type of the target's API: linking the reference loads and verifies the class;</li>
 *   <li>a reference to a constant of the target's API in {@code define}, such as the target's module id;</li>
 *   <li>a module class or a class it initializes that refers to the target's API in its signature.</li>
 * </ul>
 * The target's API is found by running the integration once with the target present: the packages of the types of
 * the extension points it contributes to and of the content classes of the document types it contributes formats to
 * are hidden, together with the jar or directory those types come from when it is not the module's own. An
 * integration that contributes only after asking {@link IntegrationSpec#target()} for a point therefore needs the
 * target's presence, {@link #withoutModule(ModulePresence)}.
 *
 * <h2>Failures</h2>
 * Every check reports a failure by throwing an {@link AssertionError} with a message that says what is wrong and how
 * to fix it, so the class works with any test framework.
 *
 * <p>Instances are immutable and thread-safe; each check creates the module anew.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleSpec#integration(ModuleId, java.util.function.Supplier)
 */
public final class ModuleTester {

    /**
     * The module class under test.
     */
    @NotNull
    private final Class<? extends ParisonModule> module;

    /**
     * The module classes, among those the module depends on, whose documents the runs of its tools, prompts and
     * resources read.
     */
    @NotNull
    @Unmodifiable
    private final List<Class<? extends ParisonModule>> reading;

    /**
     * Creates a tester.
     *
     * @param module  the module class under test
     * @param reading the module classes whose documents the runs read
     */
    private ModuleTester(@NotNull final Class<? extends ParisonModule> module,
                         @NotNull @Unmodifiable final List<Class<? extends ParisonModule>> reading) {
        this.module = module;
        this.reading = reading;
    }

    /**
     * Returns a tester of a module class.
     *
     * @param module the module class, with a public no-argument constructor
     * @return the tester
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static ModuleTester of(@NotNull final Class<? extends ParisonModule> module) {
        return new ModuleTester(Objects.requireNonNull(module, "module"), List.of());
    }

    /**
     * Returns a tester whose tool, prompt and resource runs also read the documents of a module this module depends
     * on, as the server's calls do.
     *
     * <p>A module that extends another, such as a game engine's module that checks the maps of the map editor, reads
     * that module's documents in its tools, prompts and resources, and changes them only through that module's own
     * tools. Its tests give the runs fixtures of both modules' types:
     * {@snippet lang=java id=testReading :
     * final ToolRunResult<NpcSpots> result = ModuleTester.of(NpcModule.class)
     *         .reading(MapsModule.class)
     *         .tool(NpcAgent.SPOTS_READ)
     *         .documents(new ProjectDocument<>(MapsModule.MAP, "m1", "Harbor", harbor))
     *         .call(new ReadSpots("m1"));
     * }
     * A fixture of a type neither module declares still fails the run, and so does an edit a tool returns for a
     * document of the other module: the server refuses such a call as a whole.
     *
     * @param dependency the class of a module this module declares with {@link ModuleSpec#dependsOn} or
     *                   {@link ModuleSpec#optionalDependency}
     * @return the new tester
     * @throws NullPointerException if {@code dependency} is {@code null}
     * @throws AssertionError       if either declaration has problems, or this module does not depend on that one
     */
    @NotNull
    @Contract("_ -> new")
    public ModuleTester reading(@NotNull final Class<? extends ParisonModule> dependency) {
        Objects.requireNonNull(dependency, "dependency");
        final ModuleDefinition own = this.definition();
        final ModuleDefinition other = define(dependency);
        if (own.dependencies().stream().noneMatch(declared -> declared.module().equals(other.id()))) {
            throw new AssertionError("Module " + own.id() + " does not depend on " + other.id() + ", so its calls "
                    + "never read that module's documents; declare module.dependsOn(ModuleId.of(\"" + other.id().value()
                    + "\"), ...) or module.optionalDependency(...) first");
        }
        final List<Class<? extends ParisonModule>> more = new ArrayList<>(this.reading);
        more.add(dependency);
        return new ModuleTester(this.module, List.copyOf(more));
    }

    /**
     * Returns the module under test and the modules its runs read.
     *
     * @param own the module's checked definition
     * @return the modules
     */
    @NotNull
    private FixtureModules fixtureModules(@NotNull final ModuleDefinition own) {
        final List<ModuleDefinition> read = new ArrayList<>();
        for (final Class<? extends ParisonModule> dependency : this.reading) {
            read.add(define(dependency));
        }
        return new FixtureModules(own, read);
    }

    /**
     * Creates the module and checks its declaration.
     *
     * @return the checked definition
     * @throws AssertionError if the module cannot be created or its declaration has problems; the message lists them
     */
    @NotNull
    public ModuleDefinition definition() {
        return define(this.module);
    }

    /**
     * Checks every illustration the module declares against its file, as the server does when it loads the module.
     *
     * <p>Each file is read from the class path of the module class at
     * {@code META-INF/parison/illustrations/<name>.svg}, which a build puts there from
     * {@code src/main/resources}, and checked with {@link Illustration#check(IllustrationDefinition, byte[])}:
     * {@snippet lang=java id=testIllustrations :
     * final Map<String, Illustration> illustrations = ModuleTester.of(TilemapModule.class).illustrations();
     * }
     *
     * @return the checked illustrations by name, in declaration order; empty if the module declares none
     * @throws AssertionError if the declaration has problems, or a file is missing or breaks a rule; the message
     *                        lists every problem
     */
    @NotNull
    @Unmodifiable
    public Map<String, Illustration> illustrations() {
        final ModuleDefinition definition = this.definition();
        final ClassLoader loader = Objects.requireNonNullElse(this.module.getClassLoader(),
                ClassLoader.getSystemClassLoader());
        final Map<String, Illustration> checked = new LinkedHashMap<>();
        final List<String> problems = new ArrayList<>();
        for (final IllustrationDefinition illustration : definition.illustrations()) {
            try (InputStream in = loader.getResourceAsStream(illustration.entry())) {
                if (in == null) {
                    problems.add("The illustration " + illustration.name() + " has no file " + illustration.entry()
                            + "; put it into src/main/resources/" + illustration.entry());
                    continue;
                }
                checked.put(illustration.name(), Illustration.check(illustration,
                        in.readNBytes(Illustration.MAX_BYTES + 1)));
            } catch (final IllegalArgumentException exception) {
                problems.add(exception.getMessage());
            } catch (final IOException exception) {
                throw new UncheckedIOException("Reading " + illustration.entry() + " failed", exception);
            }
        }
        if (!problems.isEmpty()) {
            throw new AssertionError("The illustrations of " + this.module.getName() + " have problems:\n- "
                    + String.join("\n- ", problems));
        }
        return Collections.unmodifiableMap(checked);
    }

    /**
     * Checks every folder template the module ships, as the server does when it loads the module, but strictly:
     * where the server leaves a template with problems out and names them among the module's warnings, the test
     * fails.
     *
     * <p>Each file is read from the class path of the module class at
     * {@code META-INF/parison/folder-templates/<name>.yaml}, which a build puts there from
     * {@code src/main/resources}, and checked with {@link FolderTemplate#read(byte[])}. The message of a failure
     * names each problem with its line and column and shows the line:
     * {@snippet lang=java id=testFolderTemplates :
     * final Map<String, FolderTemplate> templates = ModuleTester.of(TilemapModule.class).folderTemplates();
     * }
     *
     * @return the checked templates by name, in declaration order; empty if the module ships none
     * @throws AssertionError if the declaration has problems, or a file is missing or has problems; the message lists
     *                        every problem
     */
    @NotNull
    @Unmodifiable
    public Map<String, FolderTemplate> folderTemplates() {
        final ModuleDefinition definition = this.definition();
        final ClassLoader loader = Objects.requireNonNullElse(this.module.getClassLoader(),
                ClassLoader.getSystemClassLoader());
        final Map<String, FolderTemplate> checked = new LinkedHashMap<>();
        final List<String> problems = new ArrayList<>();
        for (final String name : definition.folderTemplates()) {
            final String entry = FolderTemplate.entry(name);
            try (InputStream in = loader.getResourceAsStream(entry)) {
                if (in == null) {
                    problems.add("The folder template " + name + " has no file " + entry + "; put it into "
                            + "src/main/resources/" + entry);
                    continue;
                }
                final FolderTemplateCheck check = FolderTemplate.read(in.readNBytes(FolderTemplate.MAX_BYTES + 1));
                if (check.template() == null) {
                    problems.add("The folder template " + name + " (" + entry + ") has problems:\n"
                            + check.describe().indent(2).stripTrailing());
                } else {
                    checked.put(name, check.template());
                }
            } catch (final IOException exception) {
                throw new UncheckedIOException("Reading " + entry + " failed", exception);
            }
        }
        if (!problems.isEmpty()) {
            throw new AssertionError("The folder templates of " + this.module.getName() + " have problems:\n- "
                    + String.join("\n- ", problems));
        }
        return Collections.unmodifiableMap(checked);
    }

    /**
     * Checks the module's releases, screenshots, clips and frames as the server does when it loads the module, but
     * strictly: where the server leaves a broken part out with a warning, the test fails.
     *
     * <p>The declaration is checked by the rules of {@link ReleaseNotesSpec}, and every variant of every screenshot and
     * clip is read from the class path of the module class at {@code META-INF/parison/screenshots/} and
     * {@code META-INF/parison/clips/}, as a build puts it there from {@code src/main/resources}, and checked with
     * {@link Screenshot#checkFiles(java.util.Collection, java.util.function.Function)} and
     * {@link Clip#checkFiles(java.util.Collection, java.util.function.Function)}; frames fail when a screenshot they
     * name fails. Missing translations do not fail the check; {@link ReleaseCheck#assertTranslated(String...)} makes
     * them fail. A release with highlights but no headline does not fail it either; {@link ReleaseCheck#warnings()}
     * names it:
     * {@snippet lang=java id=testReleases :
     * final ReleaseCheck releases = ModuleTester.of(TilemapModule.class).releases()
     *         .assertTranslated("de", "ja");
     * final List<ReleaseEntry> forPainters = releases.concerning("paint-maps");
     * }
     *
     * @return the checked releases, screenshot files and clip files
     * @throws AssertionError if the declaration has problems, a release, screenshot, clip, frame sequence or area is
     *                        left out, or a screenshot or clip file is missing or breaks a rule; the message lists
     *                        every problem
     */
    @NotNull
    public ReleaseCheck releases() {
        final ModuleDefinition definition = this.definition();
        final ClassLoader loader = Objects.requireNonNullElse(this.module.getClassLoader(),
                ClassLoader.getSystemClassLoader());
        final List<String> problems = new ArrayList<>(definition.releaseNotes().warnings());
        final Screenshot.Files files = Screenshot.checkFiles(definition.screenshots(), entry -> read(loader, entry,
                Screenshot.MAX_BYTES + 1));
        problems.addAll(files.problems());
        final Clip.Files clips = Clip.checkFiles(definition.releaseNotes().clips(), entry -> read(loader, entry,
                entry.endsWith(".webm") || entry.endsWith(".mp4") ? Clip.MAX_BYTES + 1 : Screenshot.MAX_BYTES + 1));
        problems.addAll(clips.problems());
        for (final FramesDefinition frames : definition.releaseNotes().frames()) {
            for (final FramesDefinition.Frame frame : frames.frames()) {
                if (!files.checked().containsKey(frame.screenshot())) {
                    problems.add("The frames " + frames.name() + " show the screenshot " + frame.screenshot()
                            + ", whose files fail their check; the server leaves the frames out");
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new AssertionError("The releases of " + this.module.getName() + " have problems:\n- "
                    + String.join("\n- ", problems));
        }
        return new ReleaseCheck(this.module.getName(), definition, files.checked(), clips.checked());
    }

    /**
     * Reads a resource of the module, at most a number of bytes.
     *
     * @param loader the module's class loader
     * @param entry  the resource name
     * @param limit  the most bytes to read
     * @return the bytes, or {@code null} if there is no such resource
     * @throws UncheckedIOException if the resource cannot be read
     */
    @Nullable
    private static byte[] read(@NotNull final ClassLoader loader, @NotNull final String entry, final int limit) {
        try (InputStream in = loader.getResourceAsStream(entry)) {
            return in == null ? null : in.readNBytes(limit);
        } catch (final IOException exception) {
            throw new UncheckedIOException("Reading " + entry + " failed", exception);
        }
    }

    /**
     * Runs the module's integration with a target, as the server does when the target loaded.
     *
     * @param target the target as it would load: its id, version, display name and extension points
     * @return the accepted contributions and the reasons for the refused ones, or why the integration failed
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws AssertionError if the declaration has problems or declares no integration with the target
     */
    @NotNull
    public IntegrationOutcome integrate(@NotNull final ModulePresence target) {
        Objects.requireNonNull(target, "target");
        final ModuleDefinition definition = this.definition();
        return this.integration(definition, target.id()).run(definition, target);
    }

    /**
     * Defines the module in a class loader without the API of the target of one of its integrations.
     *
     * <p>The target's API is found by running the integration against a target without extension points that
     * accepts every contribution; see the class comment.
     *
     * @param target the id of the target module
     * @return the definition made without the target's API, equal in its manifest to the one made with it
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws AssertionError if the module declares no integration with the target, the integration contributes
     *                        nothing, defining the module touches the target's API, or the module declares
     *                        something else without the target
     */
    @NotNull
    public ModuleDefinition withoutModule(@NotNull final ModuleId target) {
        Objects.requireNonNull(target, "target");
        return this.withoutModule(new ModulePresence(target, SemanticVersion.parse("0.0.0"), target.value(),
                List.of()));
    }

    /**
     * Defines the module in a class loader without the API of the target of one of its integrations, finding that
     * API by running the integration against the given presence of the target.
     *
     * @param target the target as it would load
     * @return the definition made without the target's API, equal in its manifest to the one made with it
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws AssertionError under the conditions of {@link #withoutModule(ModuleId)}
     */
    @NotNull
    public ModuleDefinition withoutModule(@NotNull final ModulePresence target) {
        Objects.requireNonNull(target, "target");
        final ModuleDefinition present = this.definition();
        final IntegrationDefinition integration = this.integration(present, target.id());
        final List<Class<?>> types = contributedTypes(integration, target);
        if (types.isEmpty()) {
            throw new AssertionError("The integration of " + present.id() + " with " + target.id()
                    + " contributed nothing, so the test cannot tell which classes are the API of " + target.id()
                    + "; pass the target's extension points with withoutModule(ModulePresence)");
        }
        final URL own = location(this.module);
        final Set<String> packages = new LinkedHashSet<>();
        final Set<String> locations = new LinkedHashSet<>();
        final URL kit = location(ModuleDefinition.class);
        for (final Class<?> type : types) {
            packages.add(type.getPackageName());
            final URL source = location(type);
            if (source != null && !source.equals(own) && !source.equals(kit)) {
                locations.add(source.toString());
            }
        }
        if (own == null) {
            throw new AssertionError("The class " + this.module.getName() + " has no code source; test a module "
                    + "loaded from a directory or a jar");
        }
        try (Isolated loader = new Isolated(own, this.module.getClassLoader(), target.id(), packages, locations)) {
            final ModuleDefinition absent = this.defineIsolated(loader, target.id());
            final ModuleManifest withTarget = ModuleManifest.of(present, this.module);
            final ModuleManifest withoutTarget = ModuleManifest.of(absent, loadedModule(loader, this.module));
            if (!withTarget.equals(withoutTarget)) {
                throw new AssertionError("Module " + present.id() + " declares something else when " + target.id()
                        + " is absent; declare the same things on every call of define");
            }
            return absent;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Asks the module's formats which of them recognize a single file, as the server does when someone brings files
     * into a project.
     *
     * <p>The file's head is cut to each recognition's sniff budget, as on the server, so a sniff that needs more than
     * it asked for fails here too:
     * {@snippet lang=java id=testRecognition :
     * final ModuleTester tester = ModuleTester.of(MapsModule.class);
     * final List<ModuleTester.Recognized> claims = tester.recognize("Harbor.txt",
     *         "s1 villager\n".getBytes(StandardCharsets.UTF_8));
     * final SpawnMap harbor = tester.importFile(MapsModule.MAP, "Harbor.txt",
     *         "s1 villager\n".getBytes(StandardCharsets.UTF_8));
     * }
     *
     * @param path    the file's name, or its path with directories, which do not count
     * @param content the whole file
     * @return every format that recognizes the file, in declaration order of types and formats; empty if none does
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the declaration has problems
     */
    @NotNull
    @Unmodifiable
    public List<Recognized> recognize(@NotNull final String path, @NotNull final byte[] content) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(content, "content");
        final String name = path.substring(path.lastIndexOf('/') + 1);
        final List<Recognized> found = new ArrayList<>();
        for (final DocumentDefinition<?> document : this.definition().documents()) {
            for (final DocumentFormat<?> format : document.formats()) {
                final FileRecognition recognition = format.recognition().orElse(null);
                if (format.canRead() && recognition != null && !recognition.isDirectory()
                        && recognition.matches(FileHead.of(name, content, recognition.sniffBytes()))) {
                    found.add(new Recognized(document.type(), format.name()));
                }
            }
        }
        return List.copyOf(found);
    }

    /**
     * Asks the module's formats which of them recognize a directory, as the server does when someone brings files
     * into a project.
     *
     * @param files the files below the directory by their paths relative to it, such as {@code de.yaml}
     * @return every format that recognizes the directory, in declaration order of types and formats; empty if none
     *         does
     * @throws NullPointerException if {@code files} or one of its keys or values is {@code null}
     * @throws AssertionError if the declaration has problems
     */
    @NotNull
    @Unmodifiable
    public List<Recognized> recognizeDirectory(@NotNull final Map<String, byte[]> files) {
        Objects.requireNonNull(files, "files");
        final List<Recognized> found = new ArrayList<>();
        for (final DocumentDefinition<?> document : this.definition().documents()) {
            for (final DocumentFormat<?> format : document.formats()) {
                final FileRecognition recognition = format.recognition().orElse(null);
                if (format.canRead() && recognition != null && recognition.isDirectory()
                        && recognition.matches(heads(files, recognition.sniffBytes()))) {
                    found.add(new Recognized(document.type(), format.name()));
                }
            }
        }
        return List.copyOf(found);
    }

    /**
     * Reads a single file into a new document of a type, as the server does when someone brings the file into a
     * project.
     *
     * <p>The first format of the type that {@linkplain #recognize(String, byte[]) recognizes} the file reads it with
     * {@link DocumentFormat#readNew(FileSet, Object)}, from the type's initial content, with the file at the path its
     * shape declares.
     *
     * @param <T>     the content type
     * @param type    the document type
     * @param path    the file's name, or its path with directories
     * @param content the whole file
     * @return the content of the new document
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the declaration has problems, the module does not declare the type, no format of it
     *                        recognizes the file, or reading it fails; the message says which
     */
    @NotNull
    public <T> T importFile(@NotNull final DocumentType<T> type,
                            @NotNull final String path,
                            @NotNull final byte[] content) {
        return this.importFile(type, path, content, FormatContext.empty());
    }

    /**
     * Reads a single file into a new document of a type with a context, as the server does when it brings the file
     * into a project with the files and documents around it.
     *
     * <p>As {@link #importFile(DocumentType, String, byte[])}, but the format reads with
     * {@link DocumentFormat#readNew(FileSet, Object, FormatContext)} and then completes the document with
     * {@link DocumentFormat#link(Object, FormatContext)}, both with {@code context}; a {@link FormatFixture} gives a
     * context with fake files and documents at fake paths, and lists the paths that found nothing.
     *
     * @param <T>     the content type
     * @param type    the document type
     * @param path    the file's name, or its path with directories
     * @param content the whole file
     * @param context the context both passes read with
     * @return the content of the new document
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the declaration has problems, the module does not declare the type, no format of it
     *                        recognizes the file, or reading or linking fails; the message says which
     */
    @NotNull
    public <T> T importFile(@NotNull final DocumentType<T> type,
                            @NotNull final String path,
                            @NotNull final byte[] content,
                            @NotNull final FormatContext context) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(context, "context");
        final List<Recognized> claims = this.recognize(path, content);
        final DocumentDefinition<T> document = this.document(type);
        for (final DocumentFormat<T> format : document.formats()) {
            if (claims.contains(new Recognized(type, format.name()))) {
                final String at = format.shape().path().orElseThrow();
                return read(format, FileSet.builder().add(at, content).build(), document, path, context);
            }
        }
        throw new AssertionError("No format of " + type.id() + " recognizes the file " + path + "; formats that "
                + "recognize it: " + (claims.isEmpty() ? "none" : claims));
    }

    /**
     * Reads a directory into a new document of a type, as the server does when someone brings the directory into a
     * project.
     *
     * @param <T>   the content type
     * @param type  the document type
     * @param files the files below the directory by their paths relative to it
     * @return the content of the new document
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the declaration has problems, the module does not declare the type, no format of it
     *                        recognizes the directory, or reading it fails; the message says which
     */
    @NotNull
    public <T> T importDirectory(@NotNull final DocumentType<T> type, @NotNull final Map<String, byte[]> files) {
        return this.importDirectory(type, files, FormatContext.empty());
    }

    /**
     * Reads a directory into a new document of a type with a context, as the server does when it brings the directory
     * into a project with the files and documents around it.
     *
     * <p>As {@link #importDirectory(DocumentType, Map)}, reading and linking with {@code context} as
     * {@link #importFile(DocumentType, String, byte[], FormatContext)} does.
     *
     * @param <T>     the content type
     * @param type    the document type
     * @param files   the files below the directory by their paths relative to it
     * @param context the context both passes read with
     * @return the content of the new document
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the declaration has problems, the module does not declare the type, no format of it
     *                        recognizes the directory, or reading or linking fails; the message says which
     */
    @NotNull
    public <T> T importDirectory(@NotNull final DocumentType<T> type,
                                 @NotNull final Map<String, byte[]> files,
                                 @NotNull final FormatContext context) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(context, "context");
        final List<Recognized> claims = this.recognizeDirectory(files);
        final DocumentDefinition<T> document = this.document(type);
        for (final DocumentFormat<T> format : document.formats()) {
            if (claims.contains(new Recognized(type, format.name()))) {
                final FileSet.Builder set = FileSet.builder();
                files.forEach(set::add);
                return read(format, set.build(), document, "the directory", context);
            }
        }
        throw new AssertionError("No format of " + type.id() + " recognizes the directory with " + files.keySet()
                + "; formats that recognize it: " + (claims.isEmpty() ? "none" : claims));
    }

    /**
     * Writes a document with one of its type's formats and checks the files against the format's
     * {@linkplain DocumentFormat#shape() shape}, as every export does.
     *
     * @param <T>     the content type
     * @param type    the document type
     * @param format  the format's name
     * @param content the content
     * @return the files the format wrote
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the declaration has problems, the type or format is not declared, or the files do not
     *                        match the shape
     */
    @NotNull
    public <T> FileSet export(@NotNull final DocumentType<T> type,
                              @NotNull final String format,
                              @NotNull final T content) {
        return this.export(type, format, content, FormatContext.empty());
    }

    /**
     * Writes a document with one of its type's formats and a context, and checks the files against the format's
     * {@linkplain DocumentFormat#shape() shape}, as every export does.
     *
     * <p>As {@link #export(DocumentType, String, Object)}, but the format writes with
     * {@link DocumentFormat#write(Object, FormatContext)}; a {@link FormatFixture} gives a context with fake files and
     * documents at fake paths.
     *
     * @param <T>     the content type
     * @param type    the document type
     * @param format  the format's name
     * @param content the content
     * @param context the context the format writes with
     * @return the files the format wrote
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the declaration has problems, the type or format is not declared, the format refuses
     *                        the document, or the files do not match the shape
     */
    @NotNull
    public <T> FileSet export(@NotNull final DocumentType<T> type,
                              @NotNull final String format,
                              @NotNull final T content,
                              @NotNull final FormatContext context) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(context, "context");
        final DocumentFormat<T> chosen = this.document(type).format(format).orElseThrow(() -> new AssertionError(
                "Document type " + type.id() + " has no format " + format));
        final FormatRefusal refused = chosen.refusal(content).orElse(null);
        if (refused != null) {
            throw new AssertionError("The format " + format + " of " + type.id() + " refuses the document: "
                    + refused.reason().text() + "; an export never writes it, check the refusal with refusal(...)");
        }
        final FileSet files;
        try {
            files = chosen.write(content, context);
        } catch (final FormatRefusedException exception) {
            throw new AssertionError("The format " + format + " of " + type.id() + " refused the document while it "
                    + "wrote: " + exception.refusal().reason().text() + "; check the refusal with refusal(...)",
                    exception);
        }
        final String problem = chosen.shape().problemWith(files);
        if (problem != null) {
            throw new AssertionError("The format " + format + " of " + type.id() + " " + problem
                    + "; declare the shape it really has, or write the declared file");
        }
        return files;
    }

    /**
     * Tells why one of a type's formats cannot write a document, as people read it before and after an export.
     *
     * <p>As an export does, the method asks {@link DocumentFormat#refusal(Object)} first; when that answers nothing,
     * it writes the document with {@link FormatContext#empty()} and returns the refusal of a
     * {@link FormatRefusedException} the format throws, or empty when the files match the format's shape. A refusal
     * must name another format of the type as what to choose instead, if it names one:
     * {@snippet lang=java id=testFormatRefusal :
     * final SpawnMap spaced = new SpawnMap(List.of(new Spawn("north gate", "guard")));
     *
     * final Optional<FormatRefusal> refusal = tester.refusal(MapsModule.MAP, "spawn-list", spaced);
     * }
     *
     * @param <T>     the content type
     * @param type    the document type
     * @param format  the format's name
     * @param content the content
     * @return why the format cannot write the document, or empty if it writes it
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the declaration has problems, the type or format is not declared, the refusal names
     *                        a format the type does not have or the refusing format itself, or the files do not
     *                        match the shape
     */
    @NotNull
    public <T> Optional<FormatRefusal> refusal(@NotNull final DocumentType<T> type,
                                               @NotNull final String format,
                                               @NotNull final T content) {
        return this.refusal(type, format, content, FormatContext.empty());
    }

    /**
     * Tells why one of a type's formats cannot write a document with a context, as people read it before and after
     * an export.
     *
     * <p>As {@link #refusal(DocumentType, String, Object)}, but a format that the content alone does not refuse writes
     * with {@link DocumentFormat#write(Object, FormatContext)} and this context; a {@link FormatFixture} gives one with
     * fake files and documents.
     *
     * @param <T>     the content type
     * @param type    the document type
     * @param format  the format's name
     * @param content the content
     * @param context the context the format writes with
     * @return why the format cannot write the document, or empty if it writes it
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the declaration has problems, the type or format is not declared, the refusal names
     *                        a format the type does not have or the refusing format itself, or the files do not
     *                        match the shape
     */
    @NotNull
    public <T> Optional<FormatRefusal> refusal(@NotNull final DocumentType<T> type,
                                               @NotNull final String format,
                                               @NotNull final T content,
                                               @NotNull final FormatContext context) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(context, "context");
        final DocumentDefinition<T> document = this.document(type);
        final DocumentFormat<T> chosen = document.format(format).orElseThrow(() -> new AssertionError(
                "Document type " + type.id() + " has no format " + format));
        FormatRefusal refusal = chosen.refusal(content).orElse(null);
        if (refusal == null) {
            try {
                final FileSet files = chosen.write(content, context);
                final String problem = chosen.shape().problemWith(files);
                if (problem != null) {
                    throw new AssertionError("The format " + format + " of " + type.id() + " " + problem
                            + "; declare the shape it really has, or write the declared file");
                }
                return Optional.empty();
            } catch (final FormatRefusedException exception) {
                refusal = exception.refusal();
            }
        }
        final String instead = refusal.instead().orElse(null);
        if (instead != null && (instead.equals(format) || document.format(instead).isEmpty())) {
            throw new AssertionError("The format " + format + " of " + type.id() + " refuses a document and names "
                    + instead + " instead, " + (instead.equals(format) ? "which is the format itself"
                    : "which the type does not have") + "; name another format of the type, or none");
        }
        return Optional.of(refusal);
    }

    /**
     * Returns a run of one of the module's tools, after checking its declaration.
     *
     * <p>See {@link ToolRun} for an example. The declaration is checked as the server checks it, so a tool whose input
     * fields lack {@link de.splatgames.parison.module.api.tool.ToolField} descriptions fails here, with a message that
     * names every such field.
     *
     * @param <I> the input record
     * @param <O> the output record
     * @param ref the tool
     * @return the run, with no fixture documents
     * @throws NullPointerException if {@code ref} is {@code null}
     * @throws AssertionError       if the declaration has problems, or the module does not offer the tool
     */
    @NotNull
    @Contract("_ -> new")
    public <I extends Record, O extends Record> ToolRun<I, O> tool(@NotNull final ToolRef<I, O> ref) {
        Objects.requireNonNull(ref, "ref");
        final ModuleDefinition definition = this.definition();
        return ToolRun.of(this.fixtureModules(definition), definition.tool(ref).orElseThrow(() -> new AssertionError(
                "Module " + definition.id() + " offers no tool " + ref + "; offer it with module.tool("
                + ref.name().toUpperCase(Locale.ROOT) + ", ...)")));
    }

    /**
     * Returns a run of one of the module's actions, after checking its declaration.
     * {@snippet lang=java :
     * final ActionRunResult<Renamed> result = ModuleTester.of(MyModule.class)
     *         .action(MyModule.RENAME)
     *         .documents(fixture)
     *         .run(new Rename(fixture.id(), "Hero"));
     * }
     *
     * @param <I> the input record
     * @param <O> the output record
     * @param ref the action
     * @return the run, with no fixture documents, as the person {@code Test person}
     * @throws NullPointerException if {@code ref} is {@code null}
     * @throws AssertionError       if the declaration has problems, or the module does not offer the action
     */
    @NotNull
    @Contract("_ -> new")
    public <I extends Record, O extends Record> ActionRun<I, O> action(@NotNull final ActionRef<I, O> ref) {
        Objects.requireNonNull(ref, "ref");
        final ModuleDefinition definition = this.definition();
        return ActionRun.of(this.fixtureModules(definition), definition.action(ref).orElseThrow(() ->
                new AssertionError("Module " + definition.id() + " offers no action " + ref + "; offer it with "
                        + "module.action(" + ref.name().toUpperCase(Locale.ROOT) + ", ...)")));
    }

    /**
     * Returns a run of one of the module's prompts, after checking its declaration.
     *
     * @param <A> the argument record
     * @param ref the prompt
     * @return the run, with no fixture documents
     * @throws NullPointerException if {@code ref} is {@code null}
     * @throws AssertionError       if the declaration has problems, or the module does not offer the prompt
     */
    @NotNull
    @Contract("_ -> new")
    @SuppressWarnings("unchecked")
    public <A extends Record> PromptRun<A> prompt(@NotNull final PromptRef<A> ref) {
        Objects.requireNonNull(ref, "ref");
        final ModuleDefinition definition = this.definition();
        final PromptDefinition<?> prompt = definition.prompts().stream()
                .filter(candidate -> candidate.ref().equals(ref))
                .findFirst().orElseThrow(() -> new AssertionError("Module " + definition.id() + " offers no prompt "
                        + ref.id()));
        return new PromptRun<>(this.fixtureModules(definition), (PromptDefinition<A>) prompt, List.of());
    }

    /**
     * Returns a run of one of the module's kinds of resource, after checking its declaration.
     *
     * @param ref the resources
     * @return the run, with no fixture documents
     * @throws NullPointerException if {@code ref} is {@code null}
     * @throws AssertionError       if the declaration has problems, or the module does not offer the resources
     */
    @NotNull
    @Contract("_ -> new")
    public ResourceRun resource(@NotNull final ResourceRef ref) {
        Objects.requireNonNull(ref, "ref");
        final ModuleDefinition definition = this.definition();
        return new ResourceRun(this.fixtureModules(definition), definition.resources().stream()
                .filter(candidate -> candidate.ref().equals(ref)).findFirst()
                .orElseThrow(() -> new AssertionError("Module " + definition.id() + " offers no resource " + ref.id())),
                List.of());
    }

    /**
     * Returns a run of the module's checks, after checking the declaration.
     *
     * <p>See {@link CheckRun} for an example. The run executes every check of the module's document types on the
     * fixtures of those types and every check of the project, as the problems list does after a change.
     *
     * @return the run, with no fixture documents, services, contributions or files
     * @throws AssertionError if the declaration has problems
     * @since 0.1.0
     */
    @NotNull
    @Contract("-> new")
    public CheckRun checks() {
        final ModuleDefinition definition = this.definition();
        return CheckRun.of(this.fixtureModules(definition), definition);
    }

    /**
     * Returns a run of a document type's scope resolver, after checking the declaration.
     *
     * <p>See {@link ScopeRun} for an example.
     *
     * @param <T>  the content type
     * @param type the document type, which declares a resolver
     * @return the run
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws AssertionError       if the declaration has problems, or the type is not declared or declares no
     *                              resolver
     */
    @NotNull
    @Contract("_ -> new")
    public <T> ScopeRun<T> scopes(@NotNull final DocumentType<T> type) {
        Objects.requireNonNull(type, "type");
        final DocumentDefinition<T> document = this.document(type);
        final ScopeResolver resolver = document.scopes();
        if (resolver == null) {
            throw new AssertionError("Document type " + type.id() + " declares no scope resolver; declare it with "
                    + "module.document(...).scopes(target -> ...)");
        }
        return new ScopeRun<>(document, resolver, this.definition().scopes().stream()
                .map(scope -> scope.ref().id()).collect(Collectors.toUnmodifiableSet()));
    }

    /**
     * Lists the values a project offers for one of the module's scopes.
     *
     * @param scope     the scope
     * @param languages the project's languages
     * @param documents the module's documents in the project
     * @return the values the module lists
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError       if the declaration has problems, the module does not declare the scope, or the
     *                              function throws or returns {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ScopeValue> scopeValues(@NotNull final ScopeRef scope,
                                        @NotNull final ProjectLanguages languages,
                                        @NotNull final ProjectDocuments documents) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(languages, "languages");
        Objects.requireNonNull(documents, "documents");
        final ModuleDefinition definition = this.definition();
        final ScopeDefinition declared = definition.scopes().stream()
                .filter(candidate -> candidate.ref().equals(scope))
                .findFirst().orElseThrow(() -> new AssertionError("Module " + definition.id() + " declares no scope "
                        + scope));
        final List<ScopeValue> values;
        try {
            values = declared.values().values(new TestScopeContext(languages, documents));
        } catch (final RuntimeException | LinkageError error) {
            throw new AssertionError("Listing the values of scope " + scope + " failed with " + error, error);
        }
        if (values == null) {
            throw new AssertionError("Listing the values of scope " + scope + " returned null");
        }
        return List.copyOf(values);
    }

    /**
     * Describes the tester by its module class.
     *
     * @return for example {@code ModuleTester[com.example.NpcModule]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ModuleTester[" + this.module.getName() + "]";
    }

    /**
     * Defines the module in the isolating class loader.
     *
     * @param loader the class loader without the target's API
     * @param target the target
     * @return the definition
     * @throws AssertionError if defining touches the target's API or fails otherwise
     */
    @NotNull
    private ModuleDefinition defineIsolated(@NotNull final Isolated loader, @NotNull final ModuleId target) {
        try {
            return define(loadedModule(loader, this.module));
        } catch (final LinkageError error) {
            throw touched(this.module, target, error);
        } catch (final AssertionError error) {
            final LinkageError cause = linkageCause(error);
            if (cause != null) {
                throw touched(this.module, target, cause);
            }
            throw error;
        }
    }

    /**
     * Loads the module class in the isolating class loader.
     *
     * @param loader the class loader
     * @param module the module class as the test sees it
     * @return the module class as the isolating class loader defines it
     * @throws LinkageError if loading the class touches the target's API
     * @throws AssertionError if the class cannot be found
     */
    @NotNull
    private static Class<? extends ParisonModule> loadedModule(@NotNull final Isolated loader,
                                                               @NotNull final Class<? extends ParisonModule> module) {
        try {
            return Class.forName(module.getName(), false, loader).asSubclass(ParisonModule.class);
        } catch (final ClassNotFoundException exception) {
            throw new AssertionError("The class " + module.getName() + " is not in its own code source", exception);
        }
    }

    /**
     * Creates a module and checks its declaration.
     *
     * @param module the module class
     * @return the checked definition
     * @throws AssertionError if the module cannot be created or its declaration has problems
     * @throws LinkageError if creating or defining the module touches a class that is absent
     */
    @NotNull
    private static ModuleDefinition define(@NotNull final Class<? extends ParisonModule> module) {
        final ParisonModule instance;
        try {
            instance = module.getConstructor().newInstance();
        } catch (final InvocationTargetException exception) {
            if (exception.getCause() instanceof final LinkageError error) {
                throw error;
            }
            throw new AssertionError("The constructor of " + module.getName() + " failed: " + exception.getCause(),
                    exception.getCause());
        } catch (final NoSuchMethodException | IllegalAccessException | InstantiationException exception) {
            throw new AssertionError("The module " + module.getName() + " needs a public no-argument constructor: "
                    + exception);
        }
        try {
            return ModuleDefinition.of(instance);
        } catch (final ModuleDefinitionException exception) {
            throw new AssertionError(exception.getMessage(), exception);
        }
    }

    /**
     * Returns the declared integration with a target.
     *
     * @param definition the module's definition
     * @param target     the target
     * @return the integration
     * @throws AssertionError if the module declares none with the target
     */
    @NotNull
    private IntegrationDefinition integration(@NotNull final ModuleDefinition definition,
                                              @NotNull final ModuleId target) {
        return definition.integration(target).orElseThrow(() -> new AssertionError("Module " + definition.id()
                + " declares no integration with " + target + "; declare it with module.integration(ModuleId.of(\""
                + target + "\"), () -> new ...())"));
    }

    /**
     * Runs an integration against a specification that accepts every contribution and returns the target's types it
     * names: the types of the points it contributes to and the content classes of the document types it contributes
     * formats to.
     *
     * @param integration the integration
     * @param target      the target the specification reports
     * @return the types, in order, each once
     * @throws AssertionError if the integration fails with the target present
     */
    @NotNull
    private static List<Class<?>> contributedTypes(@NotNull final IntegrationDefinition integration,
                                                   @NotNull final ModulePresence target) {
        final PointRecorder spec = new PointRecorder(target);
        try {
            final ModuleIntegration created = integration.create();
            created.define(spec);
        } catch (final RuntimeException | LinkageError failure) {
            throw new AssertionError("The integration with " + target.id() + " fails even with the target present: "
                    + failure, failure);
        }
        return List.copyOf(spec.types);
    }

    /**
     * Returns where a class was loaded from.
     *
     * @param type the class
     * @return the location of its code source, or {@code null} if it has none
     */
    @Nullable
    private static URL location(@NotNull final Class<?> type) {
        final CodeSource source = type.getProtectionDomain().getCodeSource();
        return source == null ? null : source.getLocation();
    }

    /**
     * Finds a linkage error among the causes of an assertion.
     *
     * @param error the assertion
     * @return the linkage error, or {@code null} if no cause is one
     */
    @Nullable
    private static LinkageError linkageCause(@NotNull final Throwable error) {
        Throwable cause = error.getCause();
        while (cause != null) {
            if (cause instanceof final LinkageError linkage) {
                return linkage;
            }
            cause = cause.getCause();
        }
        return null;
    }

    /**
     * Describes a module that touched the absent target's API.
     *
     * @param module the module class
     * @param target the target
     * @param error  what the JVM threw
     * @return the assertion to throw
     */
    @NotNull
    private static AssertionError touched(@NotNull final Class<?> module,
                                          @NotNull final ModuleId target,
                                          @NotNull final LinkageError error) {
        return new AssertionError("Module " + module.getName() + " touches the API of " + target + " while "
                + target + " is absent: " + error + ". Create the integration with a lambda such as () -> new "
                + "Integration() instead of a constructor reference, name the target with ModuleId.of(\"" + target
                + "\") instead of a constant of its API, and keep its types out of every class that always loads",
                error);
    }

    /**
     * Returns the definition of a document type of the module.
     *
     * @param <T>  the content type
     * @param type the type
     * @return its definition
     * @throws AssertionError if the declaration has problems or does not declare the type
     */
    @NotNull
    private <T> DocumentDefinition<T> document(@NotNull final DocumentType<T> type) {
        return this.definition().document(type).orElseThrow(() -> new AssertionError("Module "
                + this.module.getName() + " declares no document type " + type.id()));
    }

    /**
     * Cuts the files of a directory to heads, in path order.
     *
     * @param files  the files by path
     * @param budget the bytes each head keeps
     * @return the heads
     */
    @NotNull
    private static List<FileHead> heads(@NotNull final Map<String, byte[]> files, final int budget) {
        final List<FileHead> heads = new ArrayList<>();
        for (final Map.Entry<String, byte[]> file : new TreeMap<>(files).entrySet()) {
            heads.add(FileHead.of(file.getKey(), file.getValue(), budget));
        }
        return heads;
    }

    /**
     * Reads files into a new document with a format and links it, turning an error into an assertion.
     *
     * @param <T>      the content type
     * @param format   the format
     * @param files    the files
     * @param document the type's definition
     * @param what     what was read, for the message
     * @param context  the context of both passes
     * @return the content
     * @throws AssertionError if reading or linking fails
     */
    @NotNull
    private static <T> T read(@NotNull final DocumentFormat<T> format,
                              @NotNull final FileSet files,
                              @NotNull final DocumentDefinition<T> document,
                              @NotNull final String what,
                              @NotNull final FormatContext context) {
        final DataResult<T> result = format.readNew(files, document.newContent(), context);
        final T read = result.result().orElseThrow(() -> new AssertionError("The format " + format.name() + " of "
                + document.type().id() + " recognizes " + what + " but cannot read it: "
                + result.error().orElse("no reason given")));
        final DataResult<T> linked = format.link(read, context);
        return linked.result().orElseThrow(() -> new AssertionError("The format " + format.name() + " of "
                + document.type().id() + " read " + what + " but cannot link it: "
                + linked.error().orElse("no reason given")));
    }

    /**
     * A format that recognized a file or a directory.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param type   the document type the file would become
     * @param format the name of the format that would read it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Recognized(@NotNull DocumentType<?> type, @NotNull String format) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Recognized {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(format, "format");
        }

        /**
         * Names the type and the format.
         *
         * @return for example {@code core.translation:table csv}
         */
        @NotNull
        @Override
        public String toString() {
            return this.type.id() + " " + this.format;
        }
    }

    /**
     * Accepts every contribution and records the target's types it names, to find the target's API.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PointRecorder implements IntegrationSpec {

        /**
         * The target the specification reports.
         */
        @NotNull
        private final ModulePresence target;

        /**
         * The types of the points contributed to and the content classes formats are contributed for, in order, each
         * once.
         */
        @NotNull
        private final List<Class<?>> types = new ArrayList<>();

        /**
         * Creates the recorder.
         *
         * @param target the target to report
         */
        PointRecorder(@NotNull final ModulePresence target) {
            this.target = target;
        }

        /**
         * Returns the target.
         *
         * @return the given presence
         */
        @NotNull
        @Override
        public ModulePresence target() {
            return this.target;
        }

        /**
         * Records the type of the point of a contribution.
         *
         * @param <T>       the type of the point
         * @param point     the point
         * @param extension the contribution
         * @return this specification
         */
        @NotNull
        @Override
        public <T> IntegrationSpec contribute(@NotNull final ExtensionPoint<T> point, @NotNull final T extension) {
            Objects.requireNonNull(extension, "extension");
            this.record(Objects.requireNonNull(point, "point").type());
            return this;
        }

        /**
         * Records the content class of the document type of a contributed format.
         *
         * @param <T>     the content type
         * @param type    the target's document type
         * @param version the data version the format was written for
         * @param format  the format
         * @return this specification
         */
        @NotNull
        @Override
        public <T> IntegrationSpec contributeFormat(@NotNull final DocumentType<T> type,
                                                    @NotNull final DataVersion version,
                                                    @NotNull final DocumentFormat<T> format) {
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(format, "format");
            this.record(Objects.requireNonNull(type, "type").valueType());
            return this;
        }

        /**
         * Records the content class of the document type and the view record of a contributed view format.
         *
         * @param <V>    the view record
         * @param view   the target's export view
         * @param range  the versions of the view the format was written for
         * @param format the format
         * @return this specification
         */
        @NotNull
        @Override
        public <V extends Record> IntegrationSpec contributeViewFormat(@NotNull final ExportViewRef<?, V> view,
                                                                       @NotNull final String range,
                                                                       @NotNull final ViewFormat<V> format) {
            Objects.requireNonNull(range, "range");
            Objects.requireNonNull(format, "format");
            this.record(Objects.requireNonNull(view, "view").type().valueType());
            this.record(view.view());
            return this;
        }

        /**
         * Records a type once.
         *
         * @param type the type
         */
        private void record(@NotNull final Class<?> type) {
            if (!this.types.contains(type)) {
                this.types.add(type);
            }
        }
    }

    /**
     * Loads the module's own classes anew and hides the target's API, delegating everything else.
     *
     * <p>A class found in the module's own code source is defined by this loader, so its references resolve here;
     * a class of a hidden package or a hidden location is not found; every other class comes from the parent, which
     * keeps the module API shared, as the server shares it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Isolated extends URLClassLoader {

        static {
            ClassLoader.registerAsParallelCapable();
        }

        /**
         * The target whose API is hidden, for the message.
         */
        @NotNull
        private final ModuleId target;

        /**
         * The hidden package names; each hides its sub-packages as well.
         */
        @NotNull
        private final Set<String> packages;

        /**
         * The hidden code source locations as URL text.
         */
        @NotNull
        private final Set<String> locations;

        /**
         * Creates the loader.
         *
         * @param own       the module's own code source
         * @param parent    the class loader of the test
         * @param target    the target whose API is hidden
         * @param packages  the hidden packages, each with its sub-packages
         * @param locations the hidden locations
         */
        Isolated(@NotNull final URL own,
                 @Nullable final ClassLoader parent,
                 @NotNull final ModuleId target,
                 @NotNull final Set<String> packages,
                 @NotNull final Set<String> locations) {
            super(new URL[] {own}, parent);
            this.target = target;
            this.packages = Set.copyOf(packages);
            this.locations = Set.copyOf(locations);
        }

        /**
         * Returns whether a package belongs to the hidden API: an API package covers its sub-packages.
         *
         * @param name the package name
         * @return whether the package is a hidden package or lies below one
         */
        private boolean hiddenPackage(@NotNull final String name) {
            for (final String hidden : this.packages) {
                if (name.equals(hidden) || name.startsWith(hidden + ".")) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Loads a class: hidden ones fail, the module's own come from its code source, the rest from the parent.
         *
         * @param name    the binary class name
         * @param resolve whether to link the class
         * @return the class
         * @throws ClassNotFoundException if the class is hidden or not found
         */
        @NotNull
        @Override
        protected Class<?> loadClass(@NotNull final String name, final boolean resolve)
                throws ClassNotFoundException {
            final int dot = name.lastIndexOf('.');
            if (dot > 0 && this.hiddenPackage(name.substring(0, dot))) {
                throw new ClassNotFoundException(name + " is part of the API of " + this.target + ", which is absent");
            }
            synchronized (this.getClassLoadingLock(name)) {
                Class<?> type = this.findLoadedClass(name);
                if (type == null && this.findResource(name.replace('.', '/') + ".class") != null) {
                    type = this.findClass(name);
                }
                if (type == null) {
                    final URL resource = this.getParent() == null ? null
                            : this.getParent().getResource(name.replace('.', '/') + ".class");
                    if (resource != null && this.hidden(resource.toString())) {
                        throw new ClassNotFoundException(name + " comes with the API of " + this.target
                                + ", which is absent");
                    }
                    return super.loadClass(name, resolve);
                }
                if (resolve) {
                    this.resolveClass(type);
                }
                return type;
            }
        }

        /**
         * Tells whether a class resource lies in a hidden location.
         *
         * @param resource the URL text of the class file
         * @return {@code true} if it is inside a hidden jar or directory
         */
        private boolean hidden(@NotNull final String resource) {
            for (final String location : this.locations) {
                if (resource.startsWith(location) || resource.startsWith("jar:" + location + "!")) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * The project a scope's values are listed for in a test.
     *
     * @param languages the project's languages
     * @param documents the module's documents
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TestScopeContext(@NotNull ProjectLanguages languages, @NotNull ProjectDocuments documents)
            implements ScopeContext {

        /**
         * Returns the project of a test.
         *
         * @return {@code test-project}
         */
        @NotNull
        @Override
        public String project() {
            return "test-project";
        }
    }
}
