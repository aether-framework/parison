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

import de.splatgames.parison.server.platform.modules.dev.ModuleDevUi;
import de.splatgames.parison.server.platform.modules.ui.ShellManifest;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The configuration of module loading, under the prefix {@code parison.modules}.
 *
 * <p>For example:
 * <pre>{@code
 * parison.modules.directory=/srv/parison/modules
 * parison.modules.disabled=acme.experimental,acme.legacy
 * # development mode only (Spring profile dev and parison.dev-mode=true):
 * parison.modules.dev-ui[acme.quests]=/work/translation/target/classes/META-INF/parison/ui
 * }</pre>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param directory     the directory the module jars are loaded from; a relative path is resolved against the working
 *                      directory of the server; defaults to {@code modules}
 * @param disabled      the ids of modules to keep installed but not load; each is listed as failed with the reason;
 *                      defaults to none
 * @param devUi         the local folders to serve module UIs from in development mode, by module id; each folder is
 *                      a UI build output, normally {@code target/classes/META-INF/parison/ui} of the module's
 *                      project; ignored with a warning unless development mode is on; defaults to none
 * @param shellManifest the location of the shell's {@code parison-shell.json} as a Spring resource location;
 *                      defaults to {@code classpath:static/parison-shell.json}, where the shell build puts it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleDevUi
 */
@ConfigurationProperties(prefix = "parison.modules")
public record ModuleProperties(@DefaultValue("modules") @NotNull Path directory,
                               @DefaultValue @NotNull @Unmodifiable List<String> disabled,
                               @DefaultValue @NotNull @Unmodifiable Map<String, Path> devUi,
                               @DefaultValue("classpath:static/" + ShellManifest.FILE_NAME)
                               @NotNull String shellManifest) {

    /**
     * Validates the components and copies the collections.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleProperties {
        Objects.requireNonNull(directory, "directory");
        disabled = List.copyOf(Objects.requireNonNull(disabled, "disabled"));
        devUi = Collections.unmodifiableMap(new TreeMap<>(Objects.requireNonNull(devUi, "devUi")));
        Objects.requireNonNull(shellManifest, "shellManifest");
    }
}
