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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.cast.RelationType;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.relation.Relation;
import de.splatgames.parison.npc.api.relation.Relations;
import de.splatgames.parison.npc.api.relation.Tie;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests relations as a cast vocabulary: a relation stored once is read from both sides with the inverse kind, and the
 * check reports unknown kinds, relations to oneself and relations that disagree, but nothing while relations are off.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RelationsTest {

    /**
     * A cast with a two-sided kind besides the starting ones.
     */
    private static final CastContent CAST = cast(true);

    /**
     * Mira.
     */
    private static final String MIRA = stable();

    /**
     * Tom.
     */
    private static final String TOM = stable();

    @Test
    @DisplayName("a relation stated by one character is read back by the other with the inverse kind")
    void readsBothSides() {
        final Relation parent = relation(TOM, "parent");
        final Map<CharacterRef, List<Relation>> stated = Map.of(ref(MIRA), List.of(parent), ref(TOM), List.of());

        final List<Tie> mira = Relations.of(ref(MIRA), stated, CAST);
        final List<Tie> tom = Relations.of(ref(TOM), stated, CAST);

        assertThat(mira).containsExactly(new Tie(ref(TOM), "parent", parent.id(), ref(MIRA), true));
        assertThat(tom).containsExactly(new Tie(ref(MIRA), "child", parent.id(), ref(MIRA), false));
        assertThat(Relations.inverse("friend", CAST)).isEqualTo("friend");
        assertThat(Relations.inverse("unknown_kind", CAST)).isEqualTo("unknown_kind");
    }

    @Test
    @DisplayName("a relation both characters state is shown once on each side")
    void bothStated() {
        final Map<CharacterRef, List<Relation>> stated = Map.of(ref(MIRA), List.of(relation(TOM, "parent")),
                ref(TOM), List.of(relation(MIRA, "child")));

        assertThat(Relations.of(ref(MIRA), stated, CAST)).hasSize(1).allMatch(Tie::stated);
        assertThat(Relations.of(ref(TOM), stated, CAST)).hasSize(1).allMatch(Tie::stated);
    }

    @Test
    @DisplayName("a relation kind must be a key; any key is kept, even one the cast does not offer")
    void kindIsAKey() {
        assertThat(relation(TOM, "acme_mentor").kind()).isEqualTo("acme_mentor");
        assertThatThrownBy(() -> relation(TOM, "Not A Key")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("the check reports unknown kinds, relations to oneself and one-way kinds stated both ways")
    void checks() {
        final Relation unknown = relation(TOM, "acme_mentor");
        final Relation self = relation(MIRA, "friend");
        final Relation parent = relation(TOM, "parent");
        final Relation back = relation(MIRA, "parent");
        final List<Problem> problems = check(CAST, character(MIRA, unknown, self, parent),
                character(TOM, back, relation(MIRA, "rival")));

        assertThat(problems).extracting(Problem::code).containsExactlyInAnyOrder(RelationCheck.KIND_UNKNOWN,
                RelationCheck.SELF, RelationCheck.MISMATCH, RelationCheck.MISMATCH);
        assertThat(problems).filteredOn(problem -> problem.code().equals(RelationCheck.SELF))
                .extracting(problem -> problem.place().path().toString())
                .containsExactly("/values/relations/{" + self.id() + "}/kind");
        assertThat(problems).filteredOn(problem -> problem.code().equals(RelationCheck.MISMATCH))
                .allSatisfy(problem -> {
                    assertThat(problem.text(ref -> false)).as("withheld from who cannot read the other").isEmpty();
                    assertThat(problem.text(ref -> true)).isPresent();
                });
    }

    @Test
    @DisplayName("relations that are each other's inverse, symmetric kinds and several ties at once agree")
    void agreeing() {
        assertThat(check(CAST, character(MIRA, relation(TOM, "parent"), relation(TOM, "rival")),
                character(TOM, relation(MIRA, "child"), relation(MIRA, "rival"), relation(MIRA, "work")))).isEmpty();
    }

    @Test
    @DisplayName("with relations switched off the check reports nothing and the relations stay stored")
    void switchedOff() {
        final ProjectDocument<CharacterContent> mira = character(MIRA, relation(MIRA, "acme_mentor"));
        assertThat(check(cast(false), mira)).isEmpty();
        assertThat(mira.content().values().relations().orElseThrow()).hasSize(1);
    }

    /**
     * Runs the check.
     *
     * @param cast       the cast
     * @param characters the characters
     * @return the problems
     */
    @NotNull
    private static List<Problem> check(@NotNull final CastContent cast,
                                       @NotNull final ProjectDocument<?>... characters) {
        final List<ProjectDocument<?>> documents = new ArrayList<>(List.of(characters));
        documents.add(new ProjectDocument<>(NpcApi.CAST, stable(), "Cast", cast));
        final List<Problem> problems = new ArrayList<>();
        new RelationCheck().check(context(ProjectDocuments.of(documents), problems));
        return problems;
    }

    /**
     * Returns a check context over documents.
     *
     * @param documents the documents
     * @param problems  receives the problems
     * @return the context
     */
    @NotNull
    static CheckContext context(@NotNull final ProjectDocuments documents, @NotNull final List<Problem> problems) {
        return new Collecting(documents, problems);
    }

    /**
     * Returns a cast with a parent and child kind.
     *
     * @param relations whether relations are switched on
     * @return the cast
     */
    @NotNull
    private static CastContent cast(final boolean relations) {
        final List<RelationType> types = new ArrayList<>(CastContent.STARTING_RELATION_TYPES);
        types.add(new RelationType("parent", "Parent", "child"));
        types.add(new RelationType("child", "Child", "parent"));
        return new CastContent(List.of(), List.of(), List.of(), types, FieldSchema.of(), relations, true);
    }

    /**
     * Returns a relation.
     *
     * @param other the other character's id
     * @param kind  the kind
     * @return the relation
     */
    @NotNull
    private static Relation relation(@NotNull final String other, @NotNull final String kind) {
        return new Relation(stable(), ref(other), kind, "");
    }

    /**
     * Returns a fresh stable id, a time-ordered UUID.
     *
     * @return the id
     */
    @NotNull
    private static String stable() {
        final UUID random = UUID.randomUUID();
        return new UUID((random.getMostSignificantBits() & 0xFFFF_FFFF_FFFF_0FFFL) | 0x7000L,
                random.getLeastSignificantBits()).toString();
    }

    /**
     * Returns a character reference.
     *
     * @param id the id
     * @return the reference
     */
    @NotNull
    private static CharacterRef ref(@NotNull final String id) {
        return new CharacterRef(DocumentRef.of(id));
    }

    /**
     * Returns a character with relations.
     *
     * @param id        the id
     * @param relations the relations
     * @return the character
     */
    @NotNull
    static ProjectDocument<CharacterContent> character(@NotNull final String id,
                                                       @NotNull final Relation... relations) {
        final CharacterValues values = new CharacterValues(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(List.of(relations)), Optional.empty(), Optional.empty());
        return new ProjectDocument<>(NpcApi.CHARACTER, id, "c", new CharacterContent("c" + id.substring(0, 4)
                .replace('-', 'x'), List.of(), Optional.empty(), values, List.of(), Map.of(), OptionalInt.empty()));
    }

    /**
     * A check context over fixed documents that collects the problems, without services.
     *
     * @param documents the documents
     * @param problems  receives the problems
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Collecting(@NotNull ProjectDocuments documents, @NotNull List<Problem> problems)
            implements CheckContext {

        /**
         * Returns the project.
         *
         * @return the project
         */
        @NotNull
        @Override
        public String project() {
            return "p";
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
         * Collects a problem.
         *
         * @param problem the problem
         */
        @Override
        public void report(@NotNull final Problem problem) {
            this.problems.add(problem);
        }
    }
}
