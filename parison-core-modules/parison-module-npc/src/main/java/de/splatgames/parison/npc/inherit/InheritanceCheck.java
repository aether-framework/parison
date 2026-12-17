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


package de.splatgames.parison.npc.inherit;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Reports a character's or an archetype's broken inheritance and the own values that no longer fit the cast.
 *
 * <ul>
 *   <li>{@value #CYCLE} (error): the chain of archetypes loops, as two saves made at the same time can leave it. The
 *       values found before the loop are still inherited; cutting the loop at any archetype repairs it.</li>
 *   <li>{@value #MISSING} (warning): the chain names an archetype that is deleted or in the trash. Own values and
 *       everything inherited before it stay.</li>
 *   <li>{@value #MISFIT} (warning): an own role or portrait names something the cast no longer has. The person keeps
 *       or discards it; it is never dropped by itself. Team fields the cast no longer has are reported by the field
 *       check of the type.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InheritanceCheck implements DocumentCheck<CharacterContent> {

    /**
     * The code of a chain of archetypes that loops.
     */
    @NotNull
    public static final String CYCLE = "inheritance-cycle";

    /**
     * The code of a chain that names a missing archetype.
     */
    @NotNull
    public static final String MISSING = "archetype-missing";

    /**
     * The code of an own value that no longer fits the cast.
     */
    @NotNull
    public static final String MISFIT = "value-misfit";

    /**
     * The path of what a document inherits from.
     */
    @NotNull
    private static final DocumentPath INHERITS = DocumentPath.ROOT.property("inherits");

    /**
     * Creates the check.
     */
    public InheritanceCheck() {
        // Stateless.
    }

    /**
     * Resolves the document's inheritance and reports a break and the own values that no longer fit.
     *
     * @param document the character or archetype
     * @param context  the project's documents and the report
     */
    @Override
    public void check(@NotNull final ProjectDocument<CharacterContent> document,
                      @NotNull final CheckContext context) {
        final CharacterContent content = document.content();
        final Resolution resolution = Inheritance.resolve(document.id(), content,
                Archetypes.of(context.documents()));
        resolution.broken().ifPresent(broken -> context.report(broken.kind() == Break.Kind.CYCLE
                ? Problem.error(CYCLE, Place.of(document, INHERITS), "The archetypes this inherits from inherit from"
                        + " each other in a loop, so the values past the loop are not inherited. Let one archetype of"
                        + " the loop inherit from another archetype or from none.")
                .translated("de", "Die Archetypen, von denen dies erbt, erben im Kreis voneinander, daher werden "
                        + "die Werte hinter dem Kreis nicht geerbt. Lass einen Archetyp des Kreises von einem anderen "
                        + "oder von keinem erben.")
                .translated("ja", "継承元のアーキタイプが互いにループして継承しているため、ループの先の値は継承されません。"
                        + "ループ内のアーキタイプの一つを別のアーキタイプから継承させるか、継承をやめてください。")
                : Problem.warning(MISSING, Place.of(document, INHERITS), "An archetype this inherits from is deleted,"
                        + " in the trash or not an archetype, so its values are not inherited. Restore it or choose"
                        + " another archetype; the own values are kept.")
                .translated("de", "Ein Archetyp, von dem dies erbt, ist gelöscht, im Papierkorb oder kein "
                        + "Archetyp, daher werden seine Werte nicht geerbt. Stelle ihn wieder her oder wähle einen "
                        + "anderen Archetyp; die eigenen Werte bleiben.")
                .translated("ja", "継承元のアーキタイプが削除されたか、ゴミ箱にあるか、アーキタイプではないため、"
                        + "その値は継承されません。復元するか別のアーキタイプを選んでください。自分の値は残ります。")));
        final Optional<CastContent> cast = context.documents().documents(NpcApi.CAST).stream()
                .map(ProjectDocument::content).findFirst();
        if (cast.isEmpty()) {
            return;
        }
        for (final Misfit misfit : Misfits.of(content, Vocabulary.of(cast.get()))) {
            final Place place = Place.of(document, misfit.path());
            final Problem problem = switch (misfit.kind()) {
                case ROLE -> Problem.warning(MISFIT, place, "The role " + misfit.value() + " is no longer in the"
                                + " cast. Keep it or let the role be inherited again.")
                        .translated("de", "Die Rolle " + misfit.value() + " steht nicht mehr in der Besetzung. "
                                + "Behalte sie oder lass die Rolle wieder erben.")
                        .translated("ja", "役割 " + misfit.value() + " はもうキャストにありません。そのまま残すか、"
                                + "役割を再び継承させてください。");
                case PORTRAIT -> Problem.warning(MISFIT, place, "This portrait belongs to an expression that is no"
                                + " longer in the cast. Keep it or discard it.")
                        .translated("de", "Dieses Porträt gehört zu einem Ausdruck, der nicht mehr in der Besetzung "
                                + "steht. Behalte es oder verwirf es.")
                        .translated("ja", "この肖像画の表情はもうキャストにありません。残すか破棄してください。");
                case FIELD -> null;
            };
            if (problem != null) {
                context.report(problem);
            }
        }
    }
}
