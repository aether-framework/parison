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

package de.splatgames.parison.server.platform.system.service;

import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Fingerprints the set of active modules the server runs, so a browser can tell a changed module set from a plain
 * restart.
 *
 * <p>The fingerprint covers, for each active module in the order of its id, the id, the version and the SHA-256 hash
 * of its jar, so it changes when a module is added, removed, upgraded or rebuilt under the same version, and stays
 * the same when the server restarts with the same jars. Failed modules are left out: the browser never loads them.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModulesHash {

    /**
     * The fingerprint of no modules at all, so a server without modules has a hash too.
     */
    public static final String NONE = of(List.of());

    /**
     * Prevents instantiation; the class only offers {@link #of(List)}.
     */
    private ModulesHash() {
    }

    /**
     * Returns the fingerprint of the active modules among some modules.
     *
     * @param modules the installed modules, active or failed, in any order
     * @return the SHA-256 hash in lower-case hexadecimal, 64 characters
     * @throws NullPointerException if {@code modules} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String of(@NotNull final List<InstalledModule> modules) {
        Objects.requireNonNull(modules, "modules");
        final MessageDigest digest = digest();
        modules.stream().filter(module -> module.state() == InstalledModule.State.ACTIVE)
                .sorted(Comparator.comparing(module -> Objects.requireNonNull(module.manifest()).id().value()))
                .forEach(module -> {
                    final ModuleManifest manifest = Objects.requireNonNull(module.manifest());
                    final InstalledModule.Provenance provenance = module.provenance();
                    final String jar = provenance == null ? "-" : provenance.sha256();
                    digest.update((manifest.id().value() + '\n' + manifest.version() + '\n' + jar + '\n')
                            .getBytes(StandardCharsets.UTF_8));
                });
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Creates the digest.
     *
     * @return a new SHA-256 digest
     */
    @NotNull
    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java runtime has SHA-256", exception);
        }
    }
}
