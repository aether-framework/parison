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


package de.splatgames.parison.npc.appearance;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.expression.Expression;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Checks a character's portraits against the cast's expressions: a character with portraits, its own or inherited,
 * has one for every expression of the cast, so a dialog never asks for a face that is not drawn.
 *
 * <p>A character without any portraits is not reported; it is shown without a face.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PortraitCheck implements DocumentCheck<CharacterContent> {

    /**
     * The code of an expression without a portrait.
     */
    @NotNull
    public static final String MISSING = "portrait-missing";

    /**
     * The path of the portraits in a character's document.
     */
    @NotNull
    private static final DocumentPath PORTRAITS = DocumentPath.ROOT.property("values").property("portraits");

    /**
     * Creates the check.
     */
    public PortraitCheck() {
        // No state: the check reads the documents it is given.
    }

    /**
     * Reports each expression of the cast the character's portraits leave out.
     *
     * @param document the character or archetype
     * @param context  where problems are reported, and the cast and archetypes
     */
    @Override
    public void check(@NotNull final ProjectDocument<CharacterContent> document,
                      @NotNull final CheckContext context) {
        Objects.requireNonNull(document, "document");
        final Optional<CastContent> cast = Objects.requireNonNull(context, "context").documents()
                .documents(NpcApi.CAST).stream().map(ProjectDocument::content).findFirst();
        if (cast.isEmpty() || cast.get().expressions().isEmpty()) {
            return;
        }
        final Optional<Map<String, AssetRef>> portraits = Inheritance.resolve(document.id(), document.content(),
                Archetypes.of(context.documents())).values().portraits();
        if (portraits.isEmpty()) {
            return;
        }
        for (final Expression expression : cast.get().expressions()) {
            if (!portraits.get().containsKey(expression.id())) {
                context.report(Problem.warning(MISSING, Place.of(document, PORTRAITS),
                        "No portrait is drawn for the expression '" + expression.name() + "'")
                        .translated("de", "Für den Ausdruck „" + expression.name() + "“ ist kein Porträt gezeichnet")
                        .translated("ja", "表情「" + expression.name() + "」の肖像画が描かれていません"));
            }
        }
    }
}
