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
package de.splatgames.parison.glazz2d.npc.check;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.extension.CharacterCheck;
import de.splatgames.parison.npc.api.rig.RigContent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Checks that the rigs a character or an archetype draws its looks on fit the Glazz2D engine; see {@link RigFit}.
 *
 * <p>The check looks at the looks the document sets itself, the base look and the looks of its variants, so a look
 * inherited from an archetype is reported on the archetype only. Each fault of a rig is reported once per document,
 * at the first look that names the rig: the base look before the variants, the variants in their order. Every fault
 * is a warning that says what to change in the rig; the engine export refuses a rig of another frame size on its
 * own. The message names the rig, so a reader who may not open the rig does not get the warning: they could not
 * repair it.
 * A look whose rig does not exist is left to the Characters module's own check.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class RigFitCheck implements CharacterCheck {

    /**
     * The longest rig name quoted in a message; a longer one is cut.
     */
    static final int MAX_NAME = 80;

    /**
     * Where a document's own appearance sits.
     */
    @NotNull
    private static final DocumentPath APPEARANCE = DocumentPath.ROOT.property("values").property("appearance");

    /**
     * Creates the check.
     */
    public RigFitCheck() {
        // Stateless.
    }

    /**
     * Reports the faults of the rigs the document's own looks name.
     *
     * @param document the character or archetype
     * @param context  the project's documents and the problem list
     */
    @Override
    public void check(@NotNull final ProjectDocument<CharacterContent> document, @NotNull final CheckContext context) {
        Objects.requireNonNull(context, "context");
        final Optional<Appearance> own = Objects.requireNonNull(document, "document").content().values()
                .appearance();
        if (own.isEmpty()) {
            return;
        }
        final Map<String, DocumentPath> rigs = new LinkedHashMap<>();
        rigs.putIfAbsent(own.get().look().rig().rig().id(), rigPath(own.get().look(), APPEARANCE.property("look")));
        for (final Variant variant : own.get().variants()) {
            rigs.putIfAbsent(variant.look().rig().rig().id(), rigPath(variant.look(),
                    APPEARANCE.property("variants").element(variant.id()).property("look")));
        }
        for (final ProjectDocument<RigContent> rig : context.documents().documents(NpcApi.RIG)) {
            final DocumentPath path = rigs.get(rig.id());
            if (path == null) {
                continue;
            }
            for (final RigFit.Fault fault : RigFit.faults(rig.content())) {
                context.report(fault.problem(Place.of(document, path),
                        Mention.withheld("rig", DocumentRef.of(rig.id()), shortName(rig.name()))));
            }
        }
    }

    /**
     * Names the check.
     *
     * @return {@code RigFitCheck}
     */
    @NotNull
    @Override
    public String toString() {
        return "RigFitCheck";
    }

    /**
     * Returns the path of a look's rig.
     *
     * @param look the look
     * @param path the look's path
     * @return the path of its rig reference
     */
    @NotNull
    private static DocumentPath rigPath(@NotNull final Look look, @NotNull final DocumentPath path) {
        return path.property(look instanceof Look.Layered ? "layered" : "sheet").property("rig");
    }

    /**
     * Cuts a rig's name to {@value #MAX_NAME} characters and to its first line.
     *
     * @param name the name
     * @return the name to quote
     */
    @NotNull
    static String shortName(@NotNull final String name) {
        final String line = name.strip().lines().findFirst().orElse("");
        return line.length() <= MAX_NAME ? line : line.substring(0, MAX_NAME - 1) + "…";
    }
}
