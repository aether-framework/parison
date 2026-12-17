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
package de.splatgames.parison.story;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.UniqueKey;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.agent.StoryAgents;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.arc.StoryRole;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of the Story module's declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StoryModuleTest {

    /**
     * The module's definition.
     */
    @NotNull
    private static final ModuleDefinition DEFINITION = ModuleTester.of(StoryModule.class).definition();

    @Test
    @DisplayName("the module declares itself and says in three languages why it needs Characters and World")
    void declaresItself() {
        assertThat(DEFINITION.id()).isEqualTo(StoryApi.ID).isEqualTo(StoryModule.ID);
        assertThat(DEFINITION.legal().orElseThrow().license()).contains("Apache-2.0");
        assertThat(DEFINITION.dependencies()).filteredOn(dependency -> !dependency.optional())
                .extracting(dependency -> dependency.module().value())
                .containsExactlyInAnyOrder("core.npc", "core.world");
        assertThat(DEFINITION.dependencies())
                .allSatisfy(dependency -> assertThat(DEFINITION.dependencyReason(dependency.module()))
                        .hasValueSatisfying(reason -> assertThat(reason.translations()).containsOnlyKeys("de", "ja")));
    }

    @Test
    @DisplayName("one story per project, any number of points and arcs, each starting empty in data version 1")
    void declaresDocuments() {
        assertThat(DEFINITION.documents()).hasSize(3);
        for (final DocumentType<?> type : List.of(StoryApi.STORY, StoryApi.POINT, StoryApi.ARC)) {
            final DocumentDefinition<?> definition = DEFINITION.document(type).orElseThrow();
            assertThat(definition.currentVersion().getVersion()).isEqualTo(1);
            assertThat(definition.onePerProject()).isEqualTo(type.equals(StoryApi.STORY));
            assertStored(definition);
        }
    }

    @Test
    @DisplayName("an arc is unique by its character and claims nothing while none is chosen")
    void oneArcPerCharacter() {
        final DocumentDefinition<ArcContent> arcs = DEFINITION.document(StoryApi.ARC).orElseThrow();
        final UniqueKey<ArcContent> key = arcs.uniqueKeys().getFirst();
        assertThat(key.name()).isEqualTo("character");
        assertThat(key.keys().apply(ArcContent.EMPTY)).isEmpty();
        assertThat(key.keys().apply(new ArcContent(Optional.of(CharacterRef.of("mira")), StoryRole.LEAD, "", "", "",
                "", "", "", KeptFields.NONE))).isEqualTo(List.of("mira"));
    }

    @Test
    @DisplayName("agents make and change arcs only through the cast's own action, never by a generic path edit")
    void arcsOnlyThroughTools() {
        assertThat(DEFINITION.document(StoryApi.ARC).orElseThrow().onlyThroughTools()).isTrue();
        assertThat(DEFINITION.document(StoryApi.POINT).orElseThrow().onlyThroughTools()).isFalse();
    }

    @Test
    @DisplayName("the module publishes its service, one check, two reading tools and three writing tools")
    void declaresReading() {
        assertThat(DEFINITION.services().getFirst().ref().equals(StoryApi.STORY_SERVICE)).isTrue();
        assertThat(DEFINITION.services()).hasSize(1);
        assertThat(DEFINITION.checks()).hasSize(1);
        assertThat(DEFINITION.tools()).hasSize(5);
        assertThat(DEFINITION.tool(StoryAgents.STORY_READ).orElseThrow().intent()).isEqualTo(ToolIntent.READ);
        assertThat(DEFINITION.tool(StoryAgents.POINTS_READ).orElseThrow().intent()).isEqualTo(ToolIntent.READ);
        assertThat(DEFINITION.tool(StoryAgents.POINTS_ADD).orElseThrow().intent()).isEqualTo(ToolIntent.CHANGE);
        assertThat(DEFINITION.tool(StoryAgents.POINTS_MOVE).orElseThrow().intent()).isEqualTo(ToolIntent.CHANGE);
        assertThat(DEFINITION.tool(StoryAgents.ARC_CHANGE).orElseThrow().intent()).isEqualTo(ToolIntent.CHANGE);
    }

    /**
     * Checks that a new document can be stored and loaded.
     *
     * @param <T>        the content type
     * @param definition the document type's definition
     */
    private static <T> void assertStored(@NotNull final DocumentDefinition<T> definition) {
        final T initial = definition.initial().get();
        assertThat(definition.codec().encodeStart(JsonNodeOps.INSTANCE, initial)
                .flatMap(stored -> definition.codec().parse(JsonNodeOps.INSTANCE, stored)).result())
                .isEqualTo(Optional.of(initial));
    }
}
