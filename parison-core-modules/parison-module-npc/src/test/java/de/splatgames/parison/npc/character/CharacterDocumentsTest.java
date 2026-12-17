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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.UniqueKey;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.document.write.ProjectGuard;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.ExportKeys;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests the declaration of the character, archetype and cast documents and the check of characters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CharacterDocumentsTest {

    /**
     * The module's definition.
     */
    private static final ModuleDefinition DEFINITION = ModuleTester.of(NpcModule.class).definition();

    @Test
    @DisplayName("characters and archetypes are declared with the shared codec, data version 1, one shared key")
    void charactersDeclared() {
        for (final de.splatgames.parison.module.api.document.DocumentType<CharacterContent> type
                : List.of(NpcApi.CHARACTER, NpcApi.ARCHETYPE)) {
            final DocumentDefinition<CharacterContent> definition = DEFINITION.document(type).orElseThrow();
            assertThat(definition.codec()).isSameAs(CharacterContent.CODEC);
            assertThat(definition.currentVersion()).isEqualTo(CharacterData.CURRENT);
            assertThat(definition.onePerProject()).isFalse();
            assertThat(definition.uniqueKeys()).extracting(UniqueKey::name)
                    .containsExactly(CharacterDocuments.EXPORT_KEY);
            final CharacterContent renamed = ExportKeys.rename(definition.initial().get(), "mira");
            assertThat(definition.uniqueKeys().getFirst().keys().apply(renamed))
                    .containsExactlyInAnyOrderElementsOf(ExportKeys.held(renamed));
            assertThat(definition.uniqueKeys().getFirst().sharedWith()).as("the export key is one namespace")
                    .containsExactly(type.equals(NpcApi.CHARACTER) ? NpcApi.ARCHETYPE : NpcApi.CHARACTER);
            assertThat(definition.checks()).extracting(check -> check.getClass().getSimpleName())
                    .containsExactly("CharacterCheck", "ContributedChecks", "InheritanceCheck", "AppearanceCheck",
                            "PortraitCheck");
        }
    }

    @Test
    @DisplayName("each new character gets an export key of its own")
    void freshKeysDiffer() {
        final DocumentDefinition<CharacterContent> definition = DEFINITION.document(NpcApi.CHARACTER).orElseThrow();
        final CharacterContent first = definition.initial().get();
        final CharacterContent second = definition.initial().get();
        assertThat(first.key()).startsWith("character_").isNotEqualTo(second.key());
        assertThat(DEFINITION.document(NpcApi.ARCHETYPE).orElseThrow().initial().get().key())
                .startsWith("archetype_");
    }

    @Test
    @DisplayName("the cast exists once per project and starts with relation kinds and both switches on")
    void castDeclared() {
        final DocumentDefinition<CastContent> definition = DEFINITION.document(NpcApi.CAST).orElseThrow();
        assertThat(definition.onePerProject()).isTrue();
        assertThat(definition.codec()).isSameAs(CastContent.CODEC);
        final CastContent initial = definition.initial().get();
        assertThat(initial.relationTypes()).isNotEmpty();
        assertThat(initial.relations()).isTrue();
        assertThat(initial.social()).isTrue();
    }

    @Test
    @DisplayName("the kinds of references into characters, archetypes and the cast are declared")
    void kindsDeclared() {
        assertThat(DEFINITION.referenceKinds()).contains(NpcApi.CHARACTER_KIND, NpcApi.ARCHETYPE_KIND,
                NpcApi.ACTIVITY_KIND, NpcApi.EXPRESSION_KIND, NpcApi.PLAN_KIND);
    }

    @Test
    @DisplayName("a key a character and an archetype share is reported at both, former keys included")
    void sharedKeyReported() {
        final ProjectDocument<CharacterContent> mira = document(NpcApi.CHARACTER, "c1", "Mira",
                ExportKeys.rename(character("mira"), "mira_smith"));
        final ProjectDocument<CharacterContent> guard = document(NpcApi.ARCHETYPE, "a1", "Guard", character("mira"));
        final ProjectDocument<CharacterContent> other = document(NpcApi.ARCHETYPE, "a2", "Farmer",
                character("farmer"));
        final List<Problem> problems = check(new CharacterCheck(NpcApi.ARCHETYPE), mira, List.of(mira, guard, other));
        assertThat(problems).extracting(Problem::code).containsExactly(CharacterCheck.SHARED_KEY);
        assertThat(problems.getFirst().text()).contains("mira", "Guard");
        assertThat(problems.getFirst().message()).doesNotContain("Guard");
        assertThat(problems.getFirst().text(ref -> !ref.id().equals("a1"))).hasValueSatisfying(text ->
                assertThat(text).contains("another archetype").doesNotContain("Guard"));
        assertThat(check(new CharacterCheck(NpcApi.CHARACTER), guard, List.of(mira, guard, other)))
                .extracting(Problem::code).containsExactly(CharacterCheck.SHARED_KEY);
        assertThat(check(new CharacterCheck(NpcApi.CHARACTER), other, List.of(mira, guard, other))).isEmpty();
    }

    @Test
    @DisplayName("a save that makes an archetype inherit from itself through others is refused, as the writer sees it")
    void cycleRefused() {
        final ProjectGuard<CharacterContent> guard = DEFINITION.document(NpcApi.ARCHETYPE).orElseThrow().guard()
                .orElseThrow();
        final CharacterContent knight = character("knight");
        final CharacterContent guardsman = inherits(character("guardsman"), "a1");
        final ProjectDocuments project = ProjectDocuments.of(List.of(document(NpcApi.ARCHETYPE, "a1", "Knight",
                knight), document(NpcApi.ARCHETYPE, "a2", "Guardsman", guardsman)));

        assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("a1"), knight, inherits(knight, "a2"),
                EditSource.direct(), project))).contains("cannot inherit from itself").endsWith("Nothing was changed.");
        assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("a1"), knight, inherits(knight, "a1"),
                EditSource.direct(), project))).contains("cannot inherit from itself");
        assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("a2"), guardsman, character("guardsman"),
                EditSource.direct(), project))).isNull();
        assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("a1"), knight, inherits(knight, "a2"),
                EditSource.direct(), ProjectDocuments.of(List.of(document(NpcApi.ARCHETYPE, "a1", "Knight",
                        knight)))))).isNull();
    }

    @Test
    @DisplayName("a save that drops an export key is refused for characters and archetypes; a rename keeps it")
    void droppedKeyRefused() {
        for (final de.splatgames.parison.module.api.document.DocumentType<CharacterContent> type
                : List.of(NpcApi.CHARACTER, NpcApi.ARCHETYPE)) {
            final ProjectGuard<CharacterContent> guard = DEFINITION.document(type).orElseThrow().guard()
                    .orElseThrow();
            final CharacterContent mira = character("mira");
            assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("c1"), mira, character("mara"),
                    EditSource.direct(), ProjectDocuments.none()))).as(type.name()).contains("mira")
                    .endsWith("Nothing was changed.");
            assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("c1"), mira, ExportKeys.rename(mira, "mara"),
                    EditSource.direct(), ProjectDocuments.none()))).as(type.name()).isNull();
        }
    }

    @Test
    @DisplayName("a creation keeps no key of the type's initial content, while the same change of a stored one is "
            + "refused")
    void creationHoldsNoKey() {
        for (final de.splatgames.parison.module.api.document.DocumentType<CharacterContent> type
                : List.of(NpcApi.CHARACTER, NpcApi.ARCHETYPE)) {
            final ProjectGuard<CharacterContent> guard = DEFINITION.document(type).orElseThrow().guard()
                    .orElseThrow();
            final CharacterContent initial = DEFINITION.document(type).orElseThrow().newContent();
            final CharacterContent mira = character("mira");
            assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("c1"), initial, mira, EditSource.direct(),
                    ProjectDocuments.none(), true))).as(type.name()).isNull();
            assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("c1"), initial, mira, EditSource.direct(),
                    ProjectDocuments.none()))).as(type.name()).contains(initial.key())
                    .endsWith("Nothing was changed.").doesNotContain("this character");
        }
    }

    @Test
    @DisplayName("team field values that break the cast's schema are reported and kept; inherited ones may be empty")
    void fieldsChecked() {
        final CastContent cast = new CastContent(List.of(), List.of(), List.of(), CastContent.STARTING_RELATION_TYPES,
                FieldSchema.of(Field.of("health", LocalizedText.of("Health"), FieldType.INT).asMandatory(),
                        Field.of("title", LocalizedText.of("Title"), FieldType.TEXT)), true, true);
        final ProjectDocument<CastContent> castDocument = new ProjectDocument<>(NpcApi.CAST, "cast", "Cast", cast);
        final ProjectDocument<CharacterContent> wrong = document(NpcApi.CHARACTER, "c1", "Mira", new CharacterContent(
                "mira", List.of(), Optional.empty(), CharacterValues.INHERIT_ALL, List.of(),
                Map.of("health", JsonNodeFactory.instance.stringNode("lots")), OptionalInt.empty()));
        final ProjectDocument<CharacterContent> empty = document(NpcApi.CHARACTER, "c2", "Bo", character("bo"));
        final ProjectDocument<CharacterContent> inheriting = document(NpcApi.CHARACTER, "c3", "Cy",
                new CharacterContent("cy", List.of(), Optional.of(new ArchetypeRef(DocumentRef.of("a1"))),
                        CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.empty()));
        final List<ProjectDocument<?>> all = List.of(castDocument, wrong, empty, inheriting);
        final CharacterCheck check = new CharacterCheck(NpcApi.ARCHETYPE);
        assertThat(check(check, wrong, all)).extracting(Problem::code).containsExactly(CharacterCheck.FIELD_VALUE);
        assertThat(check(check, empty, all)).extracting(Problem::code).containsExactly(CharacterCheck.FIELD_VALUE);
        assertThat(check(check, inheriting, all)).isEmpty();
        assertThat(wrong.content().fields().get("health").asString()).isEqualTo("lots");
    }

    /**
     * Runs a check.
     *
     * @param check    the check
     * @param document the document
     * @param all      the project's documents
     * @return what it reported
     */
    @NotNull
    private static List<Problem> check(@NotNull final CharacterCheck check,
                                       @NotNull final ProjectDocument<CharacterContent> document,
                                       @NotNull final List<? extends ProjectDocument<?>> all) {
        final Context context = new Context(ProjectDocuments.of(all), new ArrayList<>());
        check.check(document, context);
        return context.problems();
    }

    /**
     * Makes a project document.
     *
     * @param type    the type
     * @param id      the id
     * @param name    the name
     * @param content the content
     * @return the document
     */
    @NotNull
    private static ProjectDocument<CharacterContent> document(
            @NotNull final de.splatgames.parison.module.api.document.DocumentType<CharacterContent> type,
            @NotNull final String id, @NotNull final String name, @NotNull final CharacterContent content) {
        return new ProjectDocument<>(type, id, name, content);
    }

    /**
     * Makes a content inherit from an archetype.
     *
     * @param content   the content
     * @param archetype the archetype's id
     * @return the content inheriting from it
     */
    @NotNull
    private static CharacterContent inherits(@NotNull final CharacterContent content, @NotNull final String archetype) {
        return new CharacterContent(content.key(), content.formerKeys(), Optional.of(new ArchetypeRef(
                DocumentRef.of(archetype))), content.values(), content.aspects(), content.fields(),
                content.instanceLimit());
    }

    /**
     * Makes a character with nothing but a key.
     *
     * @param key the key
     * @return the character
     */
    @NotNull
    private static CharacterContent character(@NotNull final String key) {
        return new CharacterContent(key, List.of(), Optional.empty(), CharacterValues.INHERIT_ALL, List.of(),
                Map.of(), OptionalInt.empty());
    }

    /**
     * A check context over fixed documents that keeps what is reported.
     *
     * @param documents the project's documents
     * @param problems  what was reported
     */
    private record Context(@NotNull ProjectDocuments documents, @NotNull List<Problem> problems)
            implements CheckContext {

        /**
         * Returns the project.
         *
         * @return a fixed project id
         */
        @NotNull
        @Override
        public String project() {
            return "project";
        }

        /**
         * Returns no services.
         *
         * @return no services
         */
        @NotNull
        @Override
        public Services services() {
            return Services.none();
        }

        /**
         * Keeps a problem.
         *
         * @param problem the problem
         */
        @Override
        public void report(@NotNull final Problem problem) {
            this.problems.add(problem);
        }
    }
}
