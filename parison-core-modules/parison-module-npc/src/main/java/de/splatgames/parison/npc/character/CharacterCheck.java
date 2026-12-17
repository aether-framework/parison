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
import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.field.FieldValues;
import de.splatgames.parison.module.api.field.FieldViolation;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.ExportKeys;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks a character or an archetype against the rest of the project: export keys another kind of document holds,
 * and the team's field values against the cast's field schema.
 *
 * <p>Export keys are kept unique within each document type when they are stored. A character and an archetype can
 * still end up with the same key, because they are of two types; this check reports it as an error at the key of
 * both, so the person renames one before an export uses the key.
 *
 * <p>Field values are checked with {@link FieldValues#check(de.splatgames.parison.module.api.field.FieldSchema,
 * tools.jackson.databind.JsonNode)} and never changed: a value that no longer fits its field, after the team changed
 * the schema, stays as stored and is reported. A mandatory field a character leaves empty is not reported while the
 * character inherits from an archetype, which may set it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterCheck implements DocumentCheck<CharacterContent> {

    /**
     * The code of an export key both a character and an archetype hold.
     */
    @NotNull
    public static final String SHARED_KEY = "export-key-shared";

    /**
     * The code of a team field value that breaks the cast's field schema.
     */
    @NotNull
    public static final String FIELD_VALUE = "field-value";

    /**
     * The document type whose keys this type's keys must not meet.
     */
    @NotNull
    private final DocumentType<CharacterContent> other;

    /**
     * Creates the check for one of the two types.
     *
     * @param other the other type: {@link NpcApi#ARCHETYPE} for characters, {@link NpcApi#CHARACTER} for archetypes
     */
    public CharacterCheck(@NotNull final DocumentType<CharacterContent> other) {
        this.other = Objects.requireNonNull(other, "other");
    }

    /**
     * Checks one character or archetype.
     *
     * @param document the document
     * @param context  the project's documents and where to report
     */
    @Override
    public void check(@NotNull final ProjectDocument<CharacterContent> document,
                      @NotNull final CheckContext context) {
        final CharacterContent content = document.content();
        this.checkKeys(document, content, context);
        checkFields(document, content, context);
    }

    /**
     * Reports the keys a document of the other type holds too.
     *
     * @param document the document
     * @param content  its content
     * @param context  where to report
     */
    private void checkKeys(@NotNull final ProjectDocument<CharacterContent> document,
                           @NotNull final CharacterContent content,
                           @NotNull final CheckContext context) {
        final List<ProjectDocument<CharacterContent>> others = context.documents().documents(this.other);
        for (final String key : ExportKeys.held(content)) {
            for (final ProjectDocument<CharacterContent> holder : others) {
                if (ExportKeys.held(holder.content()).contains(key)) {
                    final String path = key.equals(content.key()) ? "key" : "formerKeys";
                    context.report(Problem.error(SHARED_KEY, Place.of(document, DocumentPath.ROOT.property(path)),
                            "The export key " + key + " is also held by {holder}; a game could not tell them"
                                    + " apart. Give one of them another key.")
                            .translated("de", "Den Exportschlüssel " + key + " hat auch {holder}; ein Spiel könnte "
                                    + "sie nicht unterscheiden. Gib einer von beiden einen anderen Schlüssel.")
                            .translated("ja", "書き出しキー " + key + " は{holder}も使っています。ゲームで区別できません。"
                                    + "どちらかに別のキーを付けてください。")
                            .mentioning(Mention.of("holder", holder, this.other.equals(NpcApi.ARCHETYPE)
                                    ? "another archetype" : "another character")));
                }
            }
        }
    }

    /**
     * Reports the team field values that break the cast's field schema.
     *
     * @param document the document
     * @param content  its content
     * @param context  the project's cast and where to report
     */
    private static void checkFields(@NotNull final ProjectDocument<CharacterContent> document,
                                    @NotNull final CharacterContent content,
                                    @NotNull final CheckContext context) {
        final Optional<CastContent> cast = context.documents().documents(NpcApi.CAST).stream()
                .map(ProjectDocument::content).findFirst();
        if (cast.isEmpty()) {
            return;
        }
        final ObjectNode values = JsonNodeFactory.instance.objectNode();
        content.fields().forEach(values::set);
        for (final FieldViolation violation : FieldValues.check(cast.get().fields(), values)) {
            if (FieldViolation.REQUIRED.equals(violation.code()) && content.inherits().isPresent()) {
                continue;
            }
            final String field = violation.path().split("[.\\[]", 2)[0];
            final DocumentPath path = field.isEmpty() ? DocumentPath.ROOT.property("fields")
                    : DocumentPath.ROOT.property("fields").property(field);
            context.report(Problem.warning(FIELD_VALUE, Place.of(document, path), violation.message()));
        }
    }
}
