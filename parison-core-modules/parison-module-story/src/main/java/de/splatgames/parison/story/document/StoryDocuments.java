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

package de.splatgames.parison.story.document;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.format.StoryFormat;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the story, point and arc documents of the module and the kinds of references to them.
 *
 * <p>The story's head exists once per project. Points and arcs are documents of their own, so two people who write in
 * different ones never touch the same document. The story keeps the threads points still move, see
 * {@link StoryThreads}. An arc keeps its character unique in the project, trashed arcs included, so what was written
 * about a character is brought back and not begun a second time. An arc begins only through the cast's own action,
 * which checks its character, so agents neither make nor change arcs through the generic document tools.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StoryDocuments {

    /**
     * The name of the unique key of arcs: the id of the character.
     */
    @NotNull
    public static final String CHARACTER = "character";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private StoryDocuments() {
    }

    /**
     * Declares the reference kinds and the three document types.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.referenceKind(StoryApi.POINT_KIND);
        module.referenceKind(StoryApi.ARC_KIND);
        module.referenceKind(StoryApi.THREAD_KIND);
        module.document(StoryApi.STORY)
                .displayName("Story")
                .displayName("de", "Story")
                .displayName("ja", "ストーリー")
                .description("What the story is about: first answers, shape and threads")
                .description("de", "Worum es in der Story geht: erste Antworten, Form und Handlungsstränge")
                .description("ja", "物語の概要：最初の答え、構成、筋")
                .icon("book-open")
                .codec(StoryContent.CODEC)
                .data(StoryData.CURRENT, new StoryData())
                .initial(() -> StoryContent.EMPTY)
                .onePerProject()
                .guard(StoryThreads::refusal)
                .format(StoryFormat.BIBLE)
                .format(StoryFormat.PITCH)
                .format(StoryFormat.STATUS)
                .format(StoryFormat.ALL);
        module.document(StoryApi.POINT)
                .displayName("Story point")
                .displayName("de", "Storypunkt")
                .displayName("ja", "ストーリーポイント")
                .description("One thing that happens: who is there, which thread it moves, what it changes")
                .description("de", "Etwas, das passiert: wer dabei ist, welchen Strang es bewegt, was es ändert")
                .description("ja", "一つの出来事：誰がいて、どの筋が進み、何が変わるか")
                .icon("bookmark")
                .codec(PointContent.CODEC)
                .data(StoryData.CURRENT, new StoryData())
                .initial(() -> PointContent.EMPTY)
                .findsReferences(StoryThreads::find)
                .guard(StoryThreads::pointRefusal)
                .heldBy(StoryApi.POINT_KIND);
        module.document(StoryApi.ARC)
                .displayName("Character arc")
                .displayName("de", "Figurenbogen")
                .displayName("ja", "キャラクターアーク")
                .description("What one character wants, lacks and becomes in the story")
                .description("de", "Was eine Figur in der Story will, was ihr fehlt und was aus ihr wird")
                .description("ja", "物語の中で一人のキャラクターが望むもの、欠けているもの、変化")
                .icon("user")
                .codec(ArcContent.CODEC)
                .data(StoryData.CURRENT, new StoryData())
                .initial(() -> ArcContent.EMPTY)
                .uniqueKeys(CHARACTER, StoryDocuments::characters)
                // An arc begins for a visible character through the cast's own action, which a path edit would skip.
                .onlyThroughTools()
                .heldBy(StoryApi.ARC_KIND);
    }

    /**
     * Returns the unique keys of an arc.
     *
     * @param arc the arc
     * @return the id of its character, or nothing while none is chosen
     */
    @NotNull
    static List<String> characters(@NotNull final ArcContent arc) {
        return arc.character().map(CharacterRef::target).stream().toList();
    }
}
