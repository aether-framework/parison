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

package de.splatgames.parison.server.platform.modules.dev;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleProperties;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.ui.ShellManifest;
import de.splatgames.parison.server.platform.modules.ui.UiBundle;
import de.splatgames.parison.server.platform.modules.web.v1.ModuleDevEventsController;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Serves module UIs from local build folders in development mode, so a module author sees a rebuilt UI without
 * rebuilding the jar or restarting the server.
 *
 * <h2>Enabling</h2>
 * Development mode is on only when the Spring profile {@value #PROFILE} is active <em>and</em>
 * {@value #SWITCH}{@code =true} is set; no single setting can switch it on by mistake. Each module to serve this way
 * is named with {@code parison.modules.dev-ui[<module id>]=<folder>}, where the folder is the UI build output
 * {@code <project>/target/classes/META-INF/parison/ui} of the module's project; start-up fails for a folder that does
 * not end in {@code classes/META-INF/parison/ui} below some other directory, because the bundle descriptor is found
 * relative to it. Without both switches every such setting is ignored with a warning. The module itself must be
 * installed and active; its Java side always comes from its jar.
 *
 * <h2>What is served</h2>
 * The index of a folder is built from its bundle descriptor alone, {@code target/parison-ui/bundle.json} beside the
 * folder's {@code target/classes} directory: exactly the files it lists, read into memory with their hashes computed
 * on the fly, so a stale file left in the folder is never served. Symbolic links are refused, for the folder, the
 * descriptor and its directory, and every listed file and the directories on its way. Each file is opened without
 * following a link in its last name and read up to its limit, so a file swapped for a link or grown after the checks
 * is refused or cut off rather than followed or read whole. The same checks as for a jar run ({@link UiBundle}).
 * Each successful rebuild gets a new stamp {@code dev-<millis>}, which replaces the jar's stamp in the UI's URLs, and
 * its files are served with {@code Cache-Control: no-store}. A rebuild that fails keeps the previous index and
 * reports the problem among the module's warnings.
 *
 * <h2>Reloading</h2>
 * A background thread watches the folders and their descriptors. When files change, it waits until 30 ms pass without
 * a further change, rebuilds the index, and announces a new stamp to every subscriber of
 * {@code GET /dev/modules/events} as {@code {"id":"acme.quests","stamp":"dev-1764150000000"}}. The stream lives
 * below {@code /dev/}, beside the module files below {@code /modules/}, because it is a tool of the module author's
 * dev loop rather than part of the API; the shell reserves {@code /dev/} like {@code /modules/} and never answers it
 * with its entry page.
 *
 * <h2>Subscriptions</h2>
 * A subscription is refused with {@code 429} beyond {@value #MAX_SUBSCRIPTIONS_PER_OWNER} open ones per owner (a
 * browser session, or a user with API tokens) and beyond {@value #MAX_SUBSCRIPTIONS} in all. Every
 * {@link #HEARTBEAT} the watcher sends each subscriber a comment, which finds clients that went away without closing
 * the connection, and ends the subscriptions whose owner is no longer valid, such as a session that logged out or
 * expired. A subscription also ends after {@link #SUBSCRIPTION_TIMEOUT}; an {@code EventSource} reconnects on its
 * own and then receives the current stamps again.
 *
 * <h2>Safety</h2>
 * Start-up fails when a development folder lies inside the modules directory, so a production installation cannot
 * be pointed at its own jars' surroundings. While any module is served this way, its {@link ModuleInfo.Ui} reports
 * {@code development: true}, and the shell shows every user a banner.
 *
 * <p>The class is thread-safe; {@link #close()} stops the watcher and ends every subscription and is idempotent. As a
 * {@link SmartLifecycle} in the latest phase it also ends the subscriptions when the server begins to stop, so the
 * web server's graceful shutdown does not wait for event streams that never end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleDevEventsController
 */
public final class ModuleDevUi implements AutoCloseable, SmartLifecycle {

    /**
     * The Spring profile development mode needs.
     */
    public static final String PROFILE = "dev";

    /**
     * The property development mode needs set to {@code true}.
     */
    public static final String SWITCH = "parison.dev-mode";

    /**
     * How long the watcher waits after a change for further changes before it rebuilds.
     */
    static final Duration QUIET = Duration.ofMillis(30);

    /**
     * The most open subscriptions one owner may have.
     */
    static final int MAX_SUBSCRIPTIONS_PER_OWNER = 16;

    /**
     * The most open subscriptions of all owners together.
     */
    static final int MAX_SUBSCRIPTIONS = 256;

    /**
     * How often each subscriber gets a heartbeat comment and its owner is checked.
     */
    static final Duration HEARTBEAT = Duration.ofSeconds(20);

    /**
     * How long a subscription stays open before the server ends it and the client reconnects.
     */
    static final Duration SUBSCRIPTION_TIMEOUT = Duration.ofMinutes(30);

    /**
     * The largest bundle descriptor the server reads, in bytes: 1 MiB, far more than 2,048 listed paths need.
     */
    static final int MAX_DESCRIPTOR_BYTES = 1 << 20;

    /**
     * The end of every development UI folder's path: the UI directory below the classes directory of a build.
     */
    private static final Path FOLDER_SUFFIX = Path.of("classes", "META-INF", "parison", "ui");

    /**
     * Logs the rebuilds and their problems.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ModuleDevUi.class);

    /**
     * How long the watcher waits for a change before it looks for new directories to watch, in milliseconds.
     */
    private static final long IDLE_MILLIS = 500;

    /**
     * How long {@link #close()} waits for the watcher thread to end.
     */
    private static final Duration STOP_TIMEOUT = Duration.ofSeconds(5);

    /**
     * Reads descriptors and writes events.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The folders served, by module id, in the order of the settings.
     */
    @NotNull
    private final Map<ModuleId, Folder> folders;

    /**
     * The shell's manifest the UIs are checked against, or {@code null}.
     */
    @Nullable
    private final ShellManifest shell;

    /**
     * The source of stamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * The last stamp handed out, in milliseconds, so stamps only grow even when the clock does not.
     */
    @NotNull
    private final AtomicLong lastStamp = new AtomicLong();

    /**
     * The open event subscriptions; additions check the limits under {@link #subscriptionLock}.
     */
    @NotNull
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();

    /**
     * Guards the check of the limits together with the addition of a subscriber.
     */
    @NotNull
    private final Object subscriptionLock = new Object();

    /**
     * The directories watched, by their watch key.
     */
    @NotNull
    private final Map<WatchKey, Folder> watched = new ConcurrentHashMap<>();

    /**
     * The file system watcher, or {@code null} if nothing is served.
     */
    @Nullable
    private final WatchService watcher;

    /**
     * The thread that waits for changes, or {@code null} if nothing is served.
     */
    @Nullable
    private final Thread thread;

    /**
     * Set by {@link #close()}.
     */
    private volatile boolean closed;

    /**
     * Whether the lifecycle is started, between {@link #start()} and {@link #stop()}.
     */
    private volatile boolean running;

    /**
     * Creates the development UIs and builds their first indexes.
     *
     * @param folders the folders to serve, by module id
     * @param shell   the shell's manifest, or {@code null}
     * @param clock   the source of stamps
     * @param watch   whether to start the watcher thread
     * @throws IOException if the watcher cannot be created
     */
    private ModuleDevUi(@NotNull final Map<ModuleId, Folder> folders,
                        @Nullable final ShellManifest shell,
                        @NotNull final Clock clock,
                        final boolean watch) throws IOException {
        this.folders = Collections.unmodifiableMap(new LinkedHashMap<>(folders));
        this.shell = shell;
        this.clock = clock;
        for (final Folder folder : this.folders.values()) {
            this.rebuild(folder);
        }
        if (watch && !this.folders.isEmpty()) {
            this.watcher = FileSystems.getDefault().newWatchService();
            this.registerAll();
            this.thread = Thread.ofPlatform().daemon().name("parison-dev-ui").unstarted(this::watch);
            this.thread.start();
        } else {
            this.watcher = null;
            this.thread = null;
        }
    }

    /**
     * Tells whether development mode is on: the profile {@value #PROFILE} is active and {@value #SWITCH} is
     * {@code true}.
     *
     * @param environment the Spring environment
     * @return {@code true} only if both switches are set
     * @throws NullPointerException if {@code environment} is {@code null}
     */
    public static boolean enabled(@NotNull final Environment environment) {
        Objects.requireNonNull(environment, "environment");
        return environment.matchesProfiles(PROFILE)
                && Boolean.TRUE.equals(environment.getProperty(SWITCH, Boolean.class, Boolean.FALSE));
    }

    /**
     * Creates the development UIs of a server.
     *
     * @param enabled    whether development mode is on, see {@link #enabled(Environment)}
     * @param properties the module configuration with the development folders
     * @param registry   the installed modules
     * @param clock      the source of stamps
     * @param watch      whether to watch the folders for changes
     * @return the development UIs; serving nothing if development mode is off or no folder is configured
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if development mode is on and a setting names an invalid module id, a folder
     *                               that is missing, a symbolic link, not a UI build output, or inside the modules
     *                               directory
     * @throws IOException if a folder cannot be resolved or the watcher cannot be created
     */
    @NotNull
    public static ModuleDevUi create(final boolean enabled,
                                     @NotNull final ModuleProperties properties,
                                     @NotNull final ModuleRegistry registry,
                                     @NotNull final Clock clock,
                                     final boolean watch) throws IOException {
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(clock, "clock");
        if (!enabled) {
            if (!properties.devUi().isEmpty()) {
                LOG.warn("Ignoring parison.modules.dev-ui for {}: development mode needs the Spring profile {} and "
                        + "{}=true", String.join(", ", properties.devUi().keySet()), PROFILE, SWITCH);
            }
            return new ModuleDevUi(Map.of(), registry.shell(), clock, false);
        }
        final Path modules = realOrAbsolute(properties.directory());
        final Map<ModuleId, Folder> folders = new LinkedHashMap<>();
        for (final Map.Entry<String, Path> setting : properties.devUi().entrySet()) {
            if (!ModuleId.isValid(setting.getKey())) {
                throw new IllegalStateException("parison.modules.dev-ui names \"" + setting.getKey() + "\", which is "
                        + "not a valid module id");
            }
            final ModuleId id = ModuleId.of(setting.getKey());
            final Path folder = setting.getValue().toAbsolutePath().normalize();
            if (Files.isSymbolicLink(folder)) {
                throw new IllegalStateException("The development UI folder " + folder + " of " + id + " is a "
                        + "symbolic link; name the folder itself");
            }
            if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalStateException("The development UI folder " + folder + " of " + id + " does not "
                        + "exist; build the module's UI first");
            }
            final Path real = folder.toRealPath();
            if (real.getNameCount() <= FOLDER_SUFFIX.getNameCount() || !real.endsWith(FOLDER_SUFFIX)) {
                throw new IllegalStateException("The development UI folder " + folder + " of " + id + " is no UI "
                        + "build output; name the folder <project>/target/classes/META-INF/parison/ui, beside which "
                        + "the build writes target/parison-ui/bundle.json");
            }
            if (real.startsWith(modules)) {
                throw new IllegalStateException("The development UI folder " + folder + " of " + id + " lies inside "
                        + "the modules directory " + modules + "; serve UIs only from a module's build output");
            }
            final InstalledModule module = registry.find(id).orElse(null);
            if (module == null) {
                LOG.warn("Ignoring the development UI folder of {}: the module is not installed or not active", id);
                continue;
            }
            folders.put(id, new Folder(id, Objects.requireNonNull(module.manifest()), real, descriptorOf(real)));
        }
        if (!folders.isEmpty()) {
            LOG.warn("Development mode: serving the UIs of {} from local folders", String.join(", ",
                    folders.keySet().stream().map(ModuleId::value).toList()));
        }
        return new ModuleDevUi(folders, registry.shell(), clock, watch);
    }

    /**
     * Returns the bundle descriptor of a UI build folder.
     *
     * @param folder a folder {@code .../target/classes/META-INF/parison/ui}
     * @return {@code .../target/parison-ui/bundle.json}
     * @throws IllegalArgumentException if the folder does not end in {@code classes/META-INF/parison/ui} below another
     *                                  directory, so no descriptor beside it can be named
     */
    @NotNull
    static Path descriptorOf(@NotNull final Path folder) {
        if (folder.getNameCount() <= FOLDER_SUFFIX.getNameCount() || !folder.endsWith(FOLDER_SUFFIX)) {
            throw new IllegalArgumentException("The folder " + folder + " does not end in " + FOLDER_SUFFIX);
        }
        Path target = folder;
        for (int level = 0; level < FOLDER_SUFFIX.getNameCount(); level++) {
            target = Objects.requireNonNull(target.getParent());
        }
        return target.resolve("parison-ui").resolve("bundle.json");
    }

    /**
     * Tells whether any module UI is served from a local folder.
     *
     * @return {@code true} in development mode with at least one folder
     */
    public boolean active() {
        return !this.folders.isEmpty();
    }

    /**
     * Returns the UI the server serves for a module: its development folder's in development mode, otherwise its
     * jar's.
     *
     * @param module the installed module
     * @return the UI, or {@code null} if the module has none, is not active, or its development folder has not built
     *         successfully yet
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @Nullable
    public UiBundle uiOf(@NotNull final InstalledModule module) {
        Objects.requireNonNull(module, "module");
        final ModuleManifest manifest = module.manifest();
        if (module.state() != InstalledModule.State.ACTIVE || manifest == null) {
            return null;
        }
        final Folder folder = this.folders.get(manifest.id());
        return folder == null ? module.ui() : folder.bundle;
    }

    /**
     * Returns the warnings of a module's development folder.
     *
     * <p>Only an administrator learns where the folder lies and why a rebuild failed, since both name paths of the
     * server's file system; every other user learns that the UI comes from a local folder and that its latest rebuild
     * failed.
     *
     * @param module        the installed module
     * @param administrator whether the warnings are for an administrator
     * @return the warnings of the latest successful rebuild and the problem of a later failed one; empty if the module
     *         is not served from a folder
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<String> warningsOf(@NotNull final InstalledModule module, final boolean administrator) {
        Objects.requireNonNull(module, "module");
        final ModuleManifest manifest = module.manifest();
        final Folder folder = manifest == null ? null : this.folders.get(manifest.id());
        if (folder == null) {
            return List.of();
        }
        final List<String> warnings = new ArrayList<>();
        warnings.add(administrator ? "Development mode: the UI is served from " + folder.path
                : "Development mode: the UI is served from a local folder");
        warnings.addAll(folder.warnings);
        final String problem = folder.problem;
        if (problem != null) {
            warnings.add(administrator ? "The latest rebuild of the development UI failed: " + problem
                    : "The latest rebuild of the development UI failed; an administrator sees why");
        }
        return List.copyOf(warnings);
    }

    /**
     * Opens a subscription to the stamps of rebuilt UIs.
     *
     * <p>The subscriber first receives the current stamp of every folder that has built, then one event per
     * successful rebuild, and a heartbeat comment every {@link #HEARTBEAT}. The subscription ends when the client
     * goes away, when {@code alive} answers {@code false} at a heartbeat, after {@link #SUBSCRIPTION_TIMEOUT}, or when
     * the server stops.
     *
     * @param owner who opens the subscription, such as a session; at most {@value #MAX_SUBSCRIPTIONS_PER_OWNER}
     *              subscriptions per owner are open at a time
     * @param alive tells at each heartbeat whether the owner may still receive events
     * @return the event stream
     * @throws NullPointerException if an argument is {@code null}
     * @throws ApiException with status 404 if no UI is served from a local folder, 429 if the owner or the server has
     *                      as many open subscriptions as allowed
     * @throws IllegalStateException if the development UIs are closed
     */
    @NotNull
    public SseEmitter subscribe(@NotNull final String owner, @NotNull final BooleanSupplier alive) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(alive, "alive");
        if (!this.active()) {
            throw ApiException.notFound("No module UI is served in development mode");
        }
        if (this.closed) {
            throw new IllegalStateException("The development UIs are closed");
        }
        final SseEmitter emitter = new SseEmitter(SUBSCRIPTION_TIMEOUT.toMillis());
        final Subscriber subscriber = new Subscriber(emitter, owner, alive);
        synchronized (this.subscriptionLock) {
            if (this.subscribers.size() >= MAX_SUBSCRIPTIONS) {
                throw ApiException.tooManyRequests("The server already streams " + MAX_SUBSCRIPTIONS + " development "
                        + "event subscriptions; close some tabs or try again later");
            }
            if (this.subscribers.stream().filter(open -> open.owner().equals(owner)).count()
                    >= MAX_SUBSCRIPTIONS_PER_OWNER) {
                throw ApiException.tooManyRequests("This session already has " + MAX_SUBSCRIPTIONS_PER_OWNER
                        + " open development event subscriptions; close some tabs first");
            }
            this.subscribers.add(subscriber);
        }
        emitter.onCompletion(() -> this.subscribers.remove(subscriber));
        emitter.onTimeout(() -> this.end(subscriber));
        emitter.onError(error -> this.subscribers.remove(subscriber));
        for (final Folder folder : this.folders.values()) {
            final UiBundle bundle = folder.bundle;
            if (bundle != null) {
                send(emitter, folder.id, bundle.stamp());
            }
        }
        return emitter;
    }

    /**
     * Returns how many subscriptions are open.
     *
     * @return the number of open subscriptions
     */
    int subscriptions() {
        return this.subscribers.size();
    }

    /**
     * Sends every subscriber a heartbeat comment and ends the subscriptions whose client went away or whose owner is
     * no longer valid; the watcher calls it every {@link #HEARTBEAT}.
     */
    void heartbeat() {
        for (final Subscriber subscriber : this.subscribers) {
            final boolean alive;
            try {
                alive = subscriber.alive().getAsBoolean();
            } catch (final RuntimeException exception) {
                LOG.debug("Checking a development UI subscriber failed", exception);
                this.end(subscriber);
                continue;
            }
            if (!alive) {
                this.end(subscriber);
                continue;
            }
            try {
                subscriber.emitter().send(SseEmitter.event().comment("heartbeat"));
            } catch (final IOException | IllegalStateException exception) {
                LOG.debug("A development UI subscriber went away", exception);
                this.end(subscriber);
            }
        }
    }

    /**
     * Ends one subscription and forgets it.
     *
     * @param subscriber the subscription
     */
    private void end(@NotNull final Subscriber subscriber) {
        this.subscribers.remove(subscriber);
        try {
            subscriber.emitter().complete();
        } catch (final IllegalStateException exception) {
            LOG.debug("A development UI subscription was already complete", exception);
        }
    }

    /**
     * Rebuilds the index of a module's folder now, as the watcher does after a change.
     *
     * @param id the module
     * @return {@code true} if the UI changed and a new stamp was announced
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if the module is not served from a folder
     */
    boolean rebuild(@NotNull final ModuleId id) {
        final Folder folder = this.folders.get(Objects.requireNonNull(id, "id"));
        if (folder == null) {
            throw new IllegalArgumentException("The module " + id + " is not served from a development folder");
        }
        return this.rebuild(folder);
    }

    /**
     * Marks the lifecycle as started; the watcher runs from construction on.
     */
    @Override
    public void start() {
        this.running = true;
    }

    /**
     * Ends every subscription, so the web server can stop without waiting for them.
     */
    @Override
    public void stop() {
        this.running = false;
        this.endSubscriptions();
    }

    /**
     * Tells whether the lifecycle is started.
     *
     * @return {@code true} between {@link #start()} and {@link #stop()}
     */
    @Override
    public boolean isRunning() {
        return this.running;
    }

    /**
     * Stops the watcher and ends every subscription; calling it again does nothing.
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        if (this.watcher != null) {
            try {
                this.watcher.close();
            } catch (final IOException exception) {
                LOG.debug("Closing the development UI watcher failed", exception);
            }
        }
        if (this.thread != null) {
            this.thread.interrupt();
            try {
                this.thread.join(STOP_TIMEOUT);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
        this.endSubscriptions();
    }

    /**
     * Completes every open subscription and forgets it.
     */
    private void endSubscriptions() {
        for (final Subscriber subscriber : List.copyOf(this.subscribers)) {
            this.end(subscriber);
        }
    }

    /**
     * Rebuilds the index of a folder and announces a changed UI.
     *
     * @param folder the folder
     * @return {@code true} if the UI changed
     */
    private boolean rebuild(@NotNull final Folder folder) {
        final UiBundle built;
        synchronized (folder) {
            final ModuleManifest.Ui ui;
            final SortedMap<String, byte[]> files;
            try {
                final Descriptor descriptor = readDescriptor(folder);
                files = readFiles(folder, descriptor.files());
                final TreeMap<String, String> hashes = new TreeMap<>();
                for (final Map.Entry<String, byte[]> file : files.entrySet()) {
                    hashes.put(file.getKey(), ModuleManifest.Ui.hashOf(file.getValue()));
                }
                ui = new ModuleManifest.Ui(descriptor.entry(), descriptor.styles(), hashes, descriptor.sdk(),
                        descriptor.react(), descriptor.radix(), descriptor.tailwindcss(),
                        dataVersions(folder.manifest));
            } catch (final IOException | IllegalArgumentException | IllegalStateException exception) {
                return this.fail(folder, exception.getMessage());
            }
            final UiBundle current = folder.bundle;
            if (current != null && current.ui().equals(ui)) {
                folder.problem = null;
                return false;
            }
            final UiBundle.Checked checked = UiBundle.check(folder.id, ui, files, this.shell, this.nextStamp(),
                    true);
            if (checked.bundle() == null) {
                return this.fail(folder, String.join(" ", checked.problems()));
            }
            built = checked.bundle();
            folder.bundle = built;
            folder.warnings = checked.warnings();
            folder.problem = null;
        }
        LOG.info("Development UI of {} rebuilt as {}", folder.id, built.stamp());
        for (final Subscriber subscriber : this.subscribers) {
            if (!send(subscriber.emitter(), folder.id, built.stamp())) {
                this.end(subscriber);
            }
        }
        return true;
    }

    /**
     * Records a failed rebuild, keeping the previous index.
     *
     * @param folder  the folder
     * @param problem why the rebuild failed
     * @return {@code false}, since nothing changed
     */
    private boolean fail(@NotNull final Folder folder, @Nullable final String problem) {
        final String text = problem == null ? "unknown error" : problem;
        if (!text.equals(folder.problem)) {
            LOG.warn("The development UI of {} could not be rebuilt: {}", folder.id, text);
        }
        folder.problem = text;
        return false;
    }

    /**
     * Returns a new stamp, later than every earlier one.
     *
     * @return {@code dev-<millis>}
     */
    @NotNull
    private String nextStamp() {
        final long now = this.clock.millis();
        return "dev-" + this.lastStamp.updateAndGet(last -> Math.max(now, last + 1));
    }

    /**
     * Waits for changes and rebuilds, until {@link #close()}.
     */
    private void watch() {
        final WatchService service = Objects.requireNonNull(this.watcher);
        long nextHeartbeat = System.nanoTime() + HEARTBEAT.toNanos();
        try {
            while (!this.closed) {
                WatchKey key = service.poll(IDLE_MILLIS, TimeUnit.MILLISECONDS);
                final Set<Folder> changed = new LinkedHashSet<>(this.registerAll());
                while (key != null) {
                    final Folder folder = this.watched.get(key);
                    if (folder != null) {
                        changed.add(folder);
                    }
                    key.pollEvents();
                    if (!key.reset()) {
                        this.watched.remove(key);
                    }
                    key = service.poll(QUIET.toMillis(), TimeUnit.MILLISECONDS);
                }
                changed.addAll(this.registerAll());
                for (final Folder folder : changed) {
                    this.rebuild(folder);
                }
                if (System.nanoTime() - nextHeartbeat >= 0) {
                    this.heartbeat();
                    nextHeartbeat = System.nanoTime() + HEARTBEAT.toNanos();
                }
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (final ClosedWatchServiceException exception) {
            LOG.debug("The development UI watcher stopped");
        }
    }

    /**
     * Registers every directory of the folders and the descriptors' directories that is not watched yet.
     *
     * @return the folders that gained a watched directory, which may have missed changes
     */
    @NotNull
    private Set<Folder> registerAll() {
        final Set<Folder> gained = new LinkedHashSet<>();
        final WatchService service = Objects.requireNonNull(this.watcher);
        for (final Folder folder : this.folders.values()) {
            final List<Path> directories = new ArrayList<>();
            if (Files.isDirectory(folder.descriptor.getParent(), LinkOption.NOFOLLOW_LINKS)) {
                directories.add(folder.descriptor.getParent());
            }
            if (Files.isDirectory(folder.path, LinkOption.NOFOLLOW_LINKS)) {
                try (Stream<Path> tree = Files.walk(folder.path)) {
                    tree.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).forEach(directories::add);
                } catch (final IOException | UncheckedIOException exception) {
                    LOG.debug("Cannot list {}", folder.path, exception);
                }
            }
            for (final Path directory : directories) {
                try {
                    final WatchKey key = directory.register(service, StandardWatchEventKinds.ENTRY_CREATE,
                            StandardWatchEventKinds.ENTRY_DELETE, StandardWatchEventKinds.ENTRY_MODIFY);
                    if (this.watched.put(key, folder) == null) {
                        gained.add(folder);
                    }
                } catch (final IOException exception) {
                    LOG.debug("Cannot watch {}", directory, exception);
                }
            }
        }
        return gained;
    }

    /**
     * Reads and decodes a folder's bundle descriptor.
     *
     * @param folder the folder
     * @return the descriptor
     * @throws IOException if the descriptor cannot be read
     * @throws IllegalArgumentException if the descriptor is missing, a link, in a linked directory, larger than
     *                                  {@value #MAX_DESCRIPTOR_BYTES} bytes, not a descriptor, of a newer format, or
     *                                  written for another module
     */
    @NotNull
    private static Descriptor readDescriptor(@NotNull final Folder folder) throws IOException {
        final Path file = folder.descriptor;
        final Path directory = Objects.requireNonNull(file.getParent());
        if (Files.isSymbolicLink(directory)) {
            throw new IllegalArgumentException("The directory " + directory + " of the bundle descriptor is a "
                    + "symbolic link");
        }
        if (Files.isSymbolicLink(file)) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " is a symbolic link");
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("There is no bundle descriptor at " + file + "; build the UI");
        }
        final byte[] bytes = readLimited(file, MAX_DESCRIPTOR_BYTES);
        if (bytes.length > MAX_DESCRIPTOR_BYTES) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " is larger than "
                    + MAX_DESCRIPTOR_BYTES + " bytes");
        }
        final JsonNode tree;
        try {
            tree = MAPPER.readTree(new String(bytes, StandardCharsets.UTF_8));
        } catch (final JacksonException exception) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " is not valid JSON: "
                    + exception.getOriginalMessage(), exception);
        }
        final JsonNode format = tree.get("formatVersion");
        if (format == null || !format.isInt() || format.intValue() < 1 || format.intValue() > 1) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " has no supported formatVersion; "
                    + "this server reads format version 1");
        }
        final String module = text(tree, "module", file);
        if (!module.equals(folder.id.value())) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " was written for the module "
                    + module + ", not " + folder.id);
        }
        return new Descriptor(text(tree, "entry", file), texts(tree, "styles", file), texts(tree, "files", file),
                version(tree, "sdk", file), version(tree, "react", file), version(tree, "radix", file),
                version(tree, "tailwindcss", file));
    }

    /**
     * Reads the files a descriptor lists from a folder, refusing links and enforcing the limits.
     *
     * @param folder the folder
     * @param listed the listed paths
     * @return the files by path
     * @throws IOException if a file cannot be read
     * @throws IllegalArgumentException if a path is invalid or listed twice, a file is missing or a link, or a limit
     *                                  is exceeded
     */
    @NotNull
    private static SortedMap<String, byte[]> readFiles(@NotNull final Folder folder,
                                                       @NotNull final List<String> listed) throws IOException {
        if (listed.size() > UiBundle.MAX_FILES) {
            throw new IllegalArgumentException("The bundle descriptor lists more than " + UiBundle.MAX_FILES
                    + " files");
        }
        final SortedMap<String, byte[]> files = new TreeMap<>();
        long total = 0;
        for (final String path : listed) {
            if (!ModuleManifest.Ui.isValidPath(path)) {
                throw new IllegalArgumentException("The bundle descriptor lists the invalid path \"" + path + "\"");
            }
            if (files.containsKey(path)) {
                throw new IllegalArgumentException("The bundle descriptor lists " + path + " twice");
            }
            Path current = folder.path;
            for (final String segment : path.split("/", -1)) {
                current = current.resolve(segment);
                if (Files.isSymbolicLink(current)) {
                    throw new IllegalArgumentException("The development UI file " + path + " is reached through the "
                            + "symbolic link " + current + "; links are not served");
                }
            }
            if (!Files.isRegularFile(current, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException("The bundle descriptor lists " + path + ", which is missing from "
                        + folder.path);
            }
            final byte[] bytes = readLimited(current, UiBundle.MAX_FILE_BYTES);
            if (bytes.length > UiBundle.MAX_FILE_BYTES) {
                throw new IllegalArgumentException("The UI file " + path + " is larger than "
                        + UiBundle.MAX_FILE_BYTES + " bytes");
            }
            total += bytes.length;
            if (total > UiBundle.MAX_TOTAL_BYTES) {
                throw new IllegalArgumentException("The module's UI files are larger than "
                        + UiBundle.MAX_TOTAL_BYTES + " bytes together");
            }
            files.put(path, bytes);
        }
        return files;
    }

    /**
     * Reads a file without following a link in its last name, up to one byte more than a limit.
     *
     * <p>The checks before the read see the file as it was; opening it with {@link LinkOption#NOFOLLOW_LINKS} refuses
     * a file that was replaced by a link since, and the bound keeps a file that grew since from being read whole.
     *
     * @param file  the file
     * @param limit the most bytes the caller accepts
     * @return the bytes, at most {@code limit + 1} of them; more than {@code limit} means the file is too large
     * @throws IOException if the file cannot be opened, for example because it is now a link
     */
    @NotNull
    private static byte[] readLimited(@NotNull final Path file, final int limit) throws IOException {
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            return input.readNBytes(limit + 1);
        }
    }

    /**
     * Returns the data version of each document type of a module.
     *
     * @param manifest the module's manifest
     * @return the data versions by document type name
     */
    @NotNull
    private static SortedMap<String, Integer> dataVersions(@NotNull final ModuleManifest manifest) {
        final SortedMap<String, Integer> versions = new TreeMap<>();
        for (final ModuleManifest.Document document : manifest.documents()) {
            versions.put(document.name(), document.dataVersion());
        }
        return versions;
    }

    /**
     * Sends one stamp to a subscriber.
     *
     * @param emitter the subscriber
     * @param id      the module
     * @param stamp   the new stamp
     * @return {@code false} if the subscriber is gone
     */
    private static boolean send(@NotNull final SseEmitter emitter,
                                @NotNull final ModuleId id,
                                @NotNull final String stamp) {
        try {
            emitter.send(SseEmitter.event().data(MAPPER.writeValueAsString(Map.of("id", id.value(), "stamp", stamp)),
                    MediaType.APPLICATION_JSON));
            return true;
        } catch (final IOException | IllegalStateException exception) {
            LOG.debug("A development UI subscriber went away", exception);
            return false;
        }
    }

    /**
     * Resolves a directory to its real path, or to its absolute path if it does not exist.
     *
     * @param directory the directory
     * @return the path to compare folders with
     * @throws IOException if the existing directory cannot be resolved
     */
    @NotNull
    private static Path realOrAbsolute(@NotNull final Path directory) throws IOException {
        return Files.exists(directory) ? directory.toRealPath() : directory.toAbsolutePath().normalize();
    }

    /**
     * Reads a text field of a descriptor.
     *
     * @param tree  the descriptor
     * @param field the field
     * @param file  the descriptor's file, for the message
     * @return the text
     * @throws IllegalArgumentException if the field is missing or not text
     */
    @NotNull
    private static String text(@NotNull final JsonNode tree, @NotNull final String field, @NotNull final Path file) {
        final JsonNode value = tree.get(field);
        if (value == null || !value.isString()) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " has no text field " + field);
        }
        return value.stringValue();
    }

    /**
     * Reads a list of texts of a descriptor.
     *
     * @param tree  the descriptor
     * @param field the field
     * @param file  the descriptor's file, for the message
     * @return the texts in order
     * @throws IllegalArgumentException if the field is missing or not a list of texts
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode tree,
                                      @NotNull final String field,
                                      @NotNull final Path file) {
        final JsonNode value = tree.get(field);
        if (value == null || !value.isArray()) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " has no list " + field);
        }
        final List<String> texts = new ArrayList<>();
        for (final JsonNode element : value) {
            if (!element.isString()) {
                throw new IllegalArgumentException("The bundle descriptor " + file + " lists a non-text " + field);
            }
            texts.add(element.stringValue());
        }
        return texts;
    }

    /**
     * Reads a version field of a descriptor.
     *
     * @param tree  the descriptor
     * @param field the field
     * @param file  the descriptor's file, for the message
     * @return the version
     * @throws IllegalArgumentException if the field is missing or not a semantic version
     */
    @NotNull
    private static SemanticVersion version(@NotNull final JsonNode tree,
                                           @NotNull final String field,
                                           @NotNull final Path file) {
        final String text = text(tree, field, file);
        try {
            return SemanticVersion.parse(text);
        } catch (final IllegalArgumentException exception) {
            throw new IllegalArgumentException("The bundle descriptor " + file + " has the invalid " + field + " \""
                    + text + "\"", exception);
        }
    }

    /**
     * One open event subscription.
     *
     * @param emitter the event stream
     * @param owner   who opened it, for the limit per owner
     * @param alive   tells whether the owner may still receive events
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Subscriber(@NotNull SseEmitter emitter, @NotNull String owner, @NotNull BooleanSupplier alive) {
    }

    /**
     * The bundle descriptor of a development folder, as far as the server reads it.
     *
     * @param entry       the entry module
     * @param styles      the stylesheets, in order
     * @param files       every file of the build output
     * @param sdk         the SDK version
     * @param react       the React version
     * @param radix       the Radix UI version
     * @param tailwindcss the Tailwind CSS version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Descriptor(@NotNull String entry,
                              @NotNull List<String> styles,
                              @NotNull List<String> files,
                              @NotNull SemanticVersion sdk,
                              @NotNull SemanticVersion react,
                              @NotNull SemanticVersion radix,
                              @NotNull SemanticVersion tailwindcss) {
    }

    /**
     * One development folder and the latest state of its index.
     *
     * <p>The state fields are written under the folder's lock and read without it; each is volatile.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Folder {

        /**
         * The module served from the folder.
         */
        @NotNull
        private final ModuleId id;

        /**
         * The module's manifest, for its document data versions.
         */
        @NotNull
        private final ModuleManifest manifest;

        /**
         * The folder's real path.
         */
        @NotNull
        private final Path path;

        /**
         * The folder's bundle descriptor.
         */
        @NotNull
        private final Path descriptor;

        /**
         * The latest successfully built bundle, or {@code null} before the first.
         */
        @Nullable
        private volatile UiBundle bundle;

        /**
         * The warnings of the latest successful build.
         */
        @NotNull
        private volatile List<String> warnings = List.of();

        /**
         * Why the latest rebuild failed, or {@code null} if it succeeded.
         */
        @Nullable
        private volatile String problem;

        /**
         * Creates a folder without an index.
         *
         * @param id         the module
         * @param manifest   the module's manifest
         * @param path       the folder's real path
         * @param descriptor the folder's bundle descriptor
         */
        Folder(@NotNull final ModuleId id,
               @NotNull final ModuleManifest manifest,
               @NotNull final Path path,
               @NotNull final Path descriptor) {
            this.id = id;
            this.manifest = manifest;
            this.path = path;
            this.descriptor = descriptor;
        }
    }
}
