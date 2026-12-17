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

package de.splatgames.parison.story.cast;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.agent.StoryAgents;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.arc.StoryRole;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The action of the cast: begin the arc of a character.
 *
 * <p>It runs as the person who asks, with their rights. A character has one arc, so a person who begins one that a
 * colleague has begun meanwhile gets the colleague's and writes on in it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CastActions {

    /**
     * Begins an arc, {@code core.story.arc_begin}.
     */
    @NotNull
    public static final ActionRef<Begin, Arc> BEGIN = ActionRef.of(StoryApi.ID, "arc_begin", 1,
            Begin.class, Arc.class);

    /**
     * Not instantiated: the actions are functions.
     */
    private CastActions() {
    }

    /**
     * Declares the action, and the tool agents write arcs with.
     *
     * @param module the module specification
     * @throws NullPointerException if {@code module} is {@code null}
     */
    public static void declare(@NotNull final ModuleSpec module) {
        Objects.requireNonNull(module, "module");
        module.action(BEGIN, CastActions::begin)
                .title("Begin the arc of a character")
                .intent(ToolIntent.ADD)
                .documents(StoryApi.ARC);
        module.tool(StoryAgents.ARC_CHANGE, new ArcChangeTool())
                .title("Write a character's arc")
                .description("Writes what a character's arc says: the role in the story (lead, opposition, ally or "
                        + "other), what the character wants, lacks, the flaw in the way, who matters to the "
                        + "character, the voice and the change over the story. A field left out stays as it is; an "
                        + "empty text clears a text field, while the role always names one of the four. A character "
                        + "with an arc needs the arc's version from story_read: if the arc changed since, nothing is "
                        + "written. A character without an arc gets one, named after the character, unless its arc "
                        + "lies in the trash or where you cannot read; the answer says whether it was begun and "
                        + "gives the arc's new version.")
                .intent(ToolIntent.CHANGE)
                .documents(StoryApi.ARC);
    }

    /**
     * Makes the arc of a character, or finds the one it has.
     *
     * <p>An arc of the character that the person does not see, because it is in the trash or in a folder closed to
     * them, makes the action refuse the new one: the project keeps one arc per character, and a begin repeated after
     * its arc went to the trash must not answer the trashed arc.
     *
     * <p>Once the trash no longer keeps an arc, nothing tells of it: a begin repeated with that arc's id then answers
     * the id though nothing is stored under it, since the host stores a document under an id it once knew at most
     * once and the action cannot tell such an id from a new one. The id belongs to one request and its repeats, so a
     * new begin takes a new id, as the browser makes one for each.
     *
     * @param call the call
     * @return the arc the character has now
     * @throws ActionFailure if the id is none or another arc's, the person does not see the character, the character
     *                       has an arc in the trash, out of the person's sight or stored meanwhile, or the character
     *                       or the role cannot be stored
     */
    @NotNull
    static Arc begin(@NotNull final ActionCall<Begin> call) throws ActionFailure {
        final Begin input = call.input();
        for (final ProjectDocument<ArcContent> arc : call.documents().documents(StoryApi.ARC)) {
            if (arc.content().character().filter(one -> one.target().equals(input.character())).isPresent()) {
                return new Arc(arc.id());
            }
        }
        if (!StableIds.isValid(input.id())) {
            throw new ActionFailure("An arc needs an id of its own, so nothing was made.");
        }
        if (call.documents().documents(StoryApi.ARC).stream().anyMatch(arc -> arc.id().equals(input.id()))) {
            throw new ActionFailure("That id belongs to the arc of another character, so nothing was made.");
        }
        final String name = character(call, input.character())
                .map(ProjectDocument::name).map(String::strip).filter(found -> !found.isEmpty())
                .orElseThrow(() -> new ActionFailure("The character cannot be seen, so nothing was made."));
        // A repeated begin with an id the project knew would store nothing and answer an arc nobody can open.
        switch (call.elsewhere(StoryApi.ARC, arc -> arc.character()
                .filter(one -> one.target().equals(input.character())).isPresent())) {
            case TRASHED -> throw new ActionFailure("The arc of this character is in the trash, so nothing was made;"
                    + " restore it from the trash to go on with it.");
            case HIDDEN -> throw new ActionFailure("This character already has an arc you cannot see, so nothing"
                    + " was made.");
            case SEEN -> throw new ActionFailure("Somebody made the arc of this character meanwhile, so nothing was"
                    + " made; try again to open it.");
            case NOWHERE -> {
                // The character has no arc anywhere: this call makes it.
            }
        }
        call.edits().createDocumentOnce(DocumentRef.of(input.id()), StoryApi.ARC, null, name,
                ArcContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, empty(input))
                        .getOrThrow(IllegalStateException::new));
        return new Arc(input.id());
    }

    /**
     * Finds a character the person sees.
     *
     * @param call      the call
     * @param character the character's document id as asked for
     * @return the character, empty if the id is none or the person does not see such a character
     */
    @NotNull
    private static Optional<ProjectDocument<CharacterContent>> character(@NotNull final ActionCall<Begin> call,
                                                                         @NotNull final String character) {
        try {
            return call.find(NpcApi.CHARACTER, DocumentRef.of(character));
        } catch (final IllegalArgumentException none) {
            return Optional.empty();
        }
    }

    /**
     * Makes an arc without answers.
     *
     * @param input whose arc it is
     * @return the arc
     * @throws ActionFailure if the character or the role cannot be stored
     */
    @NotNull
    private static ArcContent empty(@NotNull final Begin input) throws ActionFailure {
        final ArcContent empty = ArcContent.EMPTY;
        try {
            return new ArcContent(Optional.of(CharacterRef.of(input.character())),
                    input.role().map(StoryRole::new).orElse(empty.role()), empty.want(), empty.lack(), empty.flaw(),
                    empty.matters(), empty.voice(), empty.change(), empty.kept());
        } catch (final IllegalArgumentException invalid) {
            throw new ActionFailure("The arc cannot be stored like this (" + invalid.getMessage()
                    + "), so nothing was made.");
        }
    }

    /**
     * The arc to begin.
     *
     * @param id        the document id the arc gets, a version 7 UUID the browser chose; the same whenever it asks
     *                  again because an answer got lost
     * @param character the document id of the character
     * @param name      what the browser showed for the character; the arc's document takes the name of the
     *                  character's own document instead
     * @param role      the key of what the character is to the story; empty for a part of another kind
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Begin(@NotNull String id, @NotNull String character, @NotNull String name,
                        @NotNull Optional<String> role) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Begin {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(character, "character");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(role, "role");
        }
    }

    /**
     * The arc a character has.
     *
     * @param id its document id: the one asked for, or that of the arc somebody had begun before
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Arc(@NotNull String id) {

        /**
         * Checks the component.
         *
         * @throws NullPointerException if {@code id} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Arc {
            Objects.requireNonNull(id, "id");
        }
    }
}
