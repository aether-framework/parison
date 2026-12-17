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

package de.splatgames.parison.server.platform.releases.service;

import de.splatgames.parison.module.api.release.ReleaseNotes;
import de.splatgames.parison.module.api.release.ReleaseNotesSpec;
import java.util.Collection;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;

/**
 * Declares Parison's own releases, the owner {@value ReleaseOwner#SHELL}, through the same specification a module
 * uses in its {@code define}.
 *
 * <p>The server has exactly one such bean, {@link ParisonReleases}; the declaration is checked by
 * {@link ReleaseNotes#declare(String, Collection, Consumer) ReleaseNotes.declare}
 * with the rules a module's releases follow. Its pictures are files on the server's class path, in the directories a
 * module jar uses: {@code META-INF/parison/illustrations/} and {@code META-INF/parison/screenshots/}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseOwners
 */
@FunctionalInterface
public interface ShellReleases {

    /**
     * Declares the releases, and the illustrations and screenshots they show.
     *
     * @param spec the specification to declare into; valid only during the call
     */
    void declare(@NotNull final ReleaseNotesSpec spec);
}
