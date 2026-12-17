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

package de.splatgames.parison.npc.character;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.extension.CharacterCheck;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Runs the checks other modules contribute to {@link NpcApi#CHECKS} on a character or an archetype, such as an
 * engine's limits on names, sprites or dialog boxes.
 *
 * <p>Each contribution sees the document and the same context as the module's own checks, and reports into it, so
 * its findings show on the document like any other. A contribution that throws is reported against the module that
 * contributed it and skipped; the other contributions still run. A module that is disabled in the project
 * contributes nothing.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ContributedChecks implements DocumentCheck<CharacterContent> {

    /**
     * Creates the runner.
     */
    public ContributedChecks() {
        // Stateless.
    }

    /**
     * Runs every contributed check on the document.
     *
     * @param document the character or archetype
     * @param context  the check's context, whose contributions are run
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void check(@NotNull final ProjectDocument<CharacterContent> document, @NotNull final CheckContext context) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(context, "context");
        for (final Contributed<CharacterCheck> contribution : context.extensions().of(NpcApi.CHECKS)) {
            contribution.call(check -> {
                check.check(document, context);
                return Boolean.TRUE;
            });
        }
    }
}
