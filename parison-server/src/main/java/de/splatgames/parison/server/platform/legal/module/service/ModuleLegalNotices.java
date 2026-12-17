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

package de.splatgames.parison.server.platform.legal.module.service;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.legal.ModuleLegal;
import de.splatgames.parison.module.api.legal.ThirdPartyNotice;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.server.platform.legal.module.dto.ModuleLegalInfo;
import de.splatgames.parison.server.platform.legal.module.dto.ModuleLegalText;
import de.splatgames.parison.server.platform.legal.module.dto.ModuleThirdParty;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Lists what each active module declares about its license and notices, read from the module's manifest, and reads
 * the license texts it ships from its jar.
 *
 * <p>The server only displays what a module declared; it never assumes a license for a module that declares none.
 *
 * <p>Anybody may ask for a text without signing in, so a text is read from its jar once and then kept for as long as
 * memory allows. Modules do not change while the server runs.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ModuleLegalNotices {

    /**
     * The key of a module's own license text.
     */
    private static final String OWN_TEXT = "license";

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The texts read so far, by module and file; empty for a file that is missing or too large. Only files a module
     * declares get here, so the number of entries is bounded.
     */
    @NotNull
    private final ConcurrentMap<Source, SoftReference<Loaded>> texts = new ConcurrentHashMap<>();

    /**
     * Creates the service.
     *
     * @param registry the installed modules
     * @throws NullPointerException if {@code registry} is {@code null}
     */
    public ModuleLegalNotices(@NotNull final ModuleRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Returns the legal declaration of every active module.
     *
     * @return one entry per active module in file-name order, also for a module that declares nothing
     */
    @NotNull
    public List<ModuleLegalInfo> modules() {
        return this.registry.active().stream().map(ModuleLegalNotices::info).toList();
    }

    /**
     * Returns one license text a module ships.
     *
     * <p>Only the texts the module declares can be read, each by the key its entry in {@link #modules()} names.
     *
     * @param module the module id
     * @param key    the key of the text
     * @return the text, or empty if no active module has the id, the module declares no such text, or its jar lacks
     *         the file or holds one too large to show
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<ModuleLegalText> text(@NotNull final String module, @NotNull final String key) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(key, "key");
        final Optional<ModuleManifest> found = this.registry.active().stream()
                .map(active -> Objects.requireNonNull(active.manifest()))
                .filter(manifest -> manifest.id().toString().equals(module)).findFirst();
        if (found.isEmpty() || found.get().legal().isEmpty()) {
            return Optional.empty();
        }
        final ModuleManifest manifest = found.get();
        final ModuleLegal declared = manifest.legal().get();
        if (OWN_TEXT.equals(key)) {
            return declared.licenseText().flatMap(resource -> this.read(manifest.id(), resource))
                    .map(text -> new ModuleLegalText(manifest.displayName(), manifest.displayName(),
                            manifest.version().toString(), declared.license().orElse(null), text));
        }
        for (int index = 0; index < declared.thirdParty().size(); index++) {
            if (libraryKey(index).equals(key)) {
                final ThirdPartyNotice library = declared.thirdParty().get(index);
                return library.text().flatMap(resource -> this.read(manifest.id(), resource))
                        .map(text -> new ModuleLegalText(manifest.displayName(), library.name(), library.version(),
                                library.license(), text));
            }
        }
        return Optional.empty();
    }

    /**
     * Returns a license text, read from the module's jar the first time.
     *
     * @param module   the module
     * @param resource the file in the jar, one the module declares
     * @return the text, or empty if the jar lacks the file or it is too large to show
     */
    @NotNull
    private Optional<String> read(@NotNull final ModuleId module, @NotNull final String resource) {
        final Source source = new Source(module, resource);
        final SoftReference<Loaded> kept = this.texts.get(source);
        Loaded loaded = kept == null ? null : kept.get();
        if (loaded == null) {
            loaded = new Loaded(this.registry.legalText(module, resource).orElse(null));
            this.texts.put(source, new SoftReference<>(loaded));
        }
        return Optional.ofNullable(loaded.text());
    }

    /**
     * Describes the libraries a module brings along.
     *
     * @param declared the module's declaration
     * @return the libraries in declaration order, each with the key of its text
     */
    @NotNull
    private static List<ModuleThirdParty> libraries(@NotNull final ModuleLegal declared) {
        final List<ModuleThirdParty> libraries = new ArrayList<>();
        for (final ThirdPartyNotice library : declared.thirdParty()) {
            final String key = libraryKey(libraries.size());
            libraries.add(new ModuleThirdParty(library.name(), library.version(), library.license(),
                    library.text().map(resource -> key).orElse(null)));
        }
        return libraries;
    }

    /**
     * Returns the key of a library's license text.
     *
     * @param index the library's position in the declaration, from 0
     * @return the key, counted from 1
     */
    @NotNull
    private static String libraryKey(final int index) {
        return "library-" + (index + 1);
    }

    /**
     * Describes one active module.
     *
     * @param module the module
     * @return its legal declaration
     */
    @NotNull
    private static ModuleLegalInfo info(@NotNull final InstalledModule module) {
        final ModuleManifest manifest = Objects.requireNonNull(module.manifest());
        final Optional<ModuleLegal> legal = manifest.legal();
        if (legal.isEmpty()) {
            return new ModuleLegalInfo(manifest.id().toString(), manifest.displayName(),
                    manifest.version().toString(), false, null, null, null, List.of(),
                    List.of(), null, Map.of());
        }
        final ModuleLegal declared = legal.get();
        return new ModuleLegalInfo(manifest.id().toString(), manifest.displayName(), manifest.version().toString(),
                true, declared.license().orElse(null), declared.licenseText().map(resource -> OWN_TEXT).orElse(null),
                declared.copyright().orElse(null), libraries(declared),
                declared.trademarks(), declared.notice().orElse(null), declared.noticeTranslations());
    }

    /**
     * Names a license text.
     *
     * @param module   the module
     * @param resource the file in its jar
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Source(@NotNull ModuleId module, @NotNull String resource) {
    }

    /**
     * Holds what reading a license text gave.
     *
     * @param text the text, or {@code null} if the file is missing or too large to show
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Loaded(@Nullable String text) {
    }
}
