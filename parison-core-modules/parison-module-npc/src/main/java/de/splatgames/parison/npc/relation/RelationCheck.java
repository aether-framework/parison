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

package de.splatgames.parison.npc.relation;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.ProjectCheck;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.relation.Relation;
import de.splatgames.parison.npc.api.relation.Relations;
import de.splatgames.parison.npc.service.CharacterService;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Checks the relations characters and archetypes state, when the cast has relations switched on.
 *
 * <ul>
 *   <li>{@value #KIND_UNKNOWN}: a relation's kind is not one of the cast's relation kinds. The relation is kept as it
 *       is; a person chooses a kind the cast offers or adds the kind to the cast.</li>
 *   <li>{@value #SELF}: a character states a relation to itself.</li>
 *   <li>{@value #MISMATCH}: two characters state the same one-way kind of each other, such as Mira calling Tom her
 *       parent while Tom calls Mira his parent, so each would be the other's parent. Both relations are reported,
 *       since either may be the one to change. Kinds that are their own inverse, such as friend, never disagree, and
 *       two characters may well be related in several ways at once, such as parent and rival.</li>
 * </ul>
 *
 * <p>Problems point at the relation's kind, {@code /values/relations/{id}/kind}. With relations switched off the check
 * reports nothing: the stored relations are kept and not shown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RelationCheck implements ProjectCheck {

    /**
     * The code of a kind the cast does not offer.
     */
    @NotNull
    public static final String KIND_UNKNOWN = "relation-kind-unknown";

    /**
     * The code of a relation to oneself.
     */
    @NotNull
    public static final String SELF = "relation-self";

    /**
     * The code of two relations that disagree.
     */
    @NotNull
    public static final String MISMATCH = "relation-mismatch";

    /**
     * Creates the check.
     */
    public RelationCheck() {
        // Stateless.
    }

    /**
     * Checks the relations of every character and archetype.
     *
     * @param context the check's context
     */
    @Override
    public void check(@NotNull final CheckContext context) {
        Objects.requireNonNull(context, "context");
        final CastContent cast = CharacterService.cast(context.documents());
        if (!cast.relations()) {
            return;
        }
        final List<ProjectDocument<CharacterContent>> characters = context.documents().documents(NpcApi.CHARACTER);
        for (final ProjectDocument<CharacterContent> archetype : context.documents().documents(NpcApi.ARCHETYPE)) {
            for (final Relation relation : relations(archetype)) {
                unknownKind(archetype, relation, cast, context);
            }
        }
        for (final ProjectDocument<CharacterContent> character : characters) {
            for (final Relation relation : relations(character)) {
                unknownKind(character, relation, cast, context);
                if (relation.other().character().id().equals(character.id())) {
                    context.report(Problem.warning(SELF, Place.of(character, kindPath(relation)), "This relation"
                            + " points at the character itself. Choose the other character it is meant for.")
                            .translated("de", "Diese Beziehung zeigt auf die Figur selbst. Wähle die andere Figur, "
                                    + "für die sie gedacht ist.")
                            .translated("ja", "この関係はキャラクター自身を指しています。相手のキャラクターを選んでください。"));
                    continue;
                }
                for (final ProjectDocument<CharacterContent> other : characters) {
                    if (!other.id().equals(relation.other().character().id())) {
                        continue;
                    }
                    final String inverse = Relations.inverse(relation.kind(), cast);
                    if (cast.relationType(relation.kind()) == null || inverse.equals(relation.kind())) {
                        continue;
                    }
                    for (final Relation back : relations(other)) {
                        if (back.other().character().id().equals(character.id())
                                && back.kind().equals(relation.kind())) {
                            context.report(Problem.warning(MISMATCH, Place.of(character, kindPath(relation)),
                                    "{other} states the same relation back, \"" + back.kind() + "\", so each"
                                            + " would be the other's. From the other side this one reads as \""
                                            + inverse + "\". Change one of the two, or remove one; a relation"
                                            + " stated once is read from both sides.")
                                    .translated("de", "{other} gibt dieselbe Beziehung zurück an, „" + back.kind()
                                            + "“, also wäre jede die der anderen. Von der anderen Seite liest sich "
                                            + "diese als „" + inverse + "“. Ändere eine der beiden oder entferne "
                                            + "eine; eine einmal angegebene Beziehung gilt von beiden Seiten.")
                                    .translated("ja", "{other}も同じ関係「" + back.kind() + "」を返しています。"
                                            + "相手側からはこの関係は「" + inverse + "」と読めます。どちらかを変更"
                                            + "するか削除してください。関係は一度書けば両側から読まれます。")
                                    .mentioning(Mention.withheld("other", DocumentRef.of(other.id()),
                                            other.name())));
                        }
                    }
                }
            }
        }
    }

    /**
     * Reports a kind the cast does not offer.
     *
     * @param document the character or archetype
     * @param relation the relation
     * @param cast     the cast
     * @param context  the check's context
     */
    private static void unknownKind(@NotNull final ProjectDocument<CharacterContent> document,
                                    @NotNull final Relation relation, @NotNull final CastContent cast,
                                    @NotNull final CheckContext context) {
        if (cast.relationType(relation.kind()) == null) {
            context.report(Problem.warning(KIND_UNKNOWN, Place.of(document, kindPath(relation)), "The relation kind \""
                    + relation.kind() + "\" is not in the cast. The relation is kept; choose a kind of the cast or"
                    + " add this one to it.")
                    .translated("de", "Die Beziehungsart „" + relation.kind() + "“ steht nicht in der Besetzung. Die "
                            + "Beziehung bleibt; wähle eine Art der Besetzung oder füge diese hinzu.")
                    .translated("ja", "関係の種類「" + relation.kind() + "」はキャストにありません。関係はそのまま"
                            + "残ります。キャストの種類を選ぶか、この種類を追加してください。"));
        }
    }

    /**
     * Returns a document's own relations.
     *
     * @param document the character or archetype
     * @return its relations, empty if it states none
     */
    @NotNull
    private static List<Relation> relations(@NotNull final ProjectDocument<CharacterContent> document) {
        return document.content().values().relations().orElse(List.of());
    }

    /**
     * Returns the path of a relation's kind.
     *
     * @param relation the relation
     * @return {@code /values/relations/{id}/kind}
     */
    @NotNull
    static DocumentPath kindPath(@NotNull final Relation relation) {
        return DocumentPath.ROOT.property("values").property("relations").element(relation.id()).property("kind");
    }
}
