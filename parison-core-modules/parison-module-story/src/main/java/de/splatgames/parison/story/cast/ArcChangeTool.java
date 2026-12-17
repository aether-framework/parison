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

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.agent.ReadVersions;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.agent.ChangeArc;
import de.splatgames.parison.story.api.agent.ChangedArc;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.arc.StoryRole;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * Begins or changes a character's arc, {@code core.story.arc_change}. A character without an arc gets one, as the
 * cast's begin makes it: one arc per character, named after the character, with the role and fields given, and never
 * while an arc of the character lies in the trash, in a folder the caller may not open, or was stored meanwhile. A
 * character with an arc has the fields given written over what they say, but only while the arc is still the version
 * the agent read: an arc somebody changed since refuses the whole change, so nobody's newer words are overwritten.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArcChangeTool implements ToolProvider<ChangeArc, ChangedArc> {

    /**
     * Creates the tool.
     */
    ArcChangeTool() {
        // Nothing to set up.
    }

    /**
     * Begins or changes the arc.
     *
     * @param call the call
     * @return the arc, whether it was begun, and how many fields changed
     * @throws ToolFailure if the character is not one the caller may see, the role is unknown, the arc changed since
     *                     the version given, an arc is given that the caller cannot find, the character has an arc
     *                     somewhere the caller cannot begin a new one, or the arc cannot be stored like this; nothing
     *                     is written then
     */
    @NotNull
    @Override
    public ToolResult<ChangedArc> call(@NotNull final ToolCall<ChangeArc> call) throws ToolFailure {
        final ChangeArc input = call.input();
        final ProjectDocument<CharacterContent> character = character(call, input.character())
                .orElseThrow(() -> new ToolFailure("Nothing was written: there is no character " + input.character()
                        + " you may see; the NPC tools list them"));
        if (input.role().isPresent() && StoryRole.KNOWN.stream().noneMatch(known -> known.key()
                .equals(input.role().get()))) {
            throw new ToolFailure("Nothing was written: the role is one of " + StoryRole.KNOWN.stream()
                    .map(StoryRole::key).collect(Collectors.joining(", ")) + ", not \"" + input.role().get()
                    + "\"; a role cannot be cleared, other is the role of a character with none of the three");
        }
        final Map<String, Optional<String>> wanted = new LinkedHashMap<>();
        wanted.put("role", input.role());
        wanted.put("want", input.want());
        wanted.put("lack", input.lack());
        wanted.put("flaw", input.flaw());
        wanted.put("matters", input.matters());
        wanted.put("voice", input.voice());
        wanted.put("change", input.change());
        final Optional<ProjectDocument<ArcContent>> arc = call.documents().documents(StoryApi.ARC).stream()
                .filter(one -> one.content().character().filter(ref -> ref.target().equals(input.character()))
                        .isPresent()).findFirst();
        if (arc.isPresent()) {
            final String version = ReadVersions.arc(arc.get().content());
            if (input.version().isEmpty()) {
                throw new ToolFailure("Nothing was written: " + input.character() + " has an arc, so the change needs"
                        + " the version of the arc you read; read it with story_read and give its version");
            }
            if (!input.version().get().equals(version)) {
                throw new ToolFailure("Nothing was written: the arc changed since you read it (you read version "
                        + input.version().get() + ", it is " + version + " now); read it again with story_read and"
                        + " make the change on what it says now");
            }
            final String next = ReadVersions.arc(written(arc.get().content(), wanted));
            final Map<String, String> now = fields(arc.get().content());
            int changed = 0;
            for (final Map.Entry<String, Optional<String>> field : wanted.entrySet()) {
                if (field.getValue().isPresent() && !field.getValue().get().equals(now.get(field.getKey()))) {
                    call.edits().setText(DocumentRef.of(arc.get().id()), DocumentPath.ROOT.property(field.getKey()),
                            now.get(field.getKey()), field.getValue().get());
                    changed++;
                }
            }
            return ToolResult.of(new ChangedArc(arc.get().id(), false, changed, next), call.edits());
        }
        refuseElsewhere(call, input);
        final String name = character.name().strip();
        final ArcContent empty = ArcContent.EMPTY;
        final ArcContent content;
        try {
            content = new ArcContent(Optional.of(CharacterRef.of(input.character())),
                    input.role().map(StoryRole::new).orElse(empty.role()), input.want().orElse(empty.want()),
                    input.lack().orElse(empty.lack()), input.flaw().orElse(empty.flaw()),
                    input.matters().orElse(empty.matters()), input.voice().orElse(empty.voice()),
                    input.change().orElse(empty.change()), empty.kept());
        } catch (final IllegalArgumentException invalid) {
            throw new ToolFailure("Nothing was written: the arc cannot be stored like this (" + invalid.getMessage()
                    + ")");
        }
        final String id = StableIds.next();
        call.edits().createDocumentOnce(DocumentRef.of(id), StoryApi.ARC, null, name.isEmpty() ? "Arc" : name,
                ArcContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content).getOrThrow(IllegalStateException::new));
        final int changed = (int) wanted.entrySet().stream().filter(field -> field.getValue().isPresent()
                && !field.getValue().get().equals(fields(empty).get(field.getKey()))).count();
        return ToolResult.of(new ChangedArc(id, true, changed, ReadVersions.arc(content)), call.edits());
    }

    /**
     * Refuses to begin an arc where the project already holds one for the character that the call did not find: the
     * same checks the cast's begin makes, so a character never gets a second arc.
     *
     * @param call  the call
     * @param input the arguments
     * @throws ToolFailure if a version was given for an arc the call cannot find, or the character's arc lies in the
     *                     trash, where the caller may not read, or was stored meanwhile
     */
    private static void refuseElsewhere(@NotNull final ToolCall<ChangeArc> call, @NotNull final ChangeArc input)
            throws ToolFailure {
        switch (call.elsewhere(StoryApi.ARC, one -> one.character()
                .filter(ref -> ref.target().equals(input.character())).isPresent())) {
            case TRASHED -> throw new ToolFailure("Nothing was written: the arc of " + input.character() + " is in"
                    + " the trash; a person restores it from the trash to go on with it, a second arc is never made");
            case HIDDEN -> throw new ToolFailure("Nothing was written: an arc cannot be begun for " + input.character()
                    + " by you; ask a person of the project about this character's arc");
            case SEEN -> throw new ToolFailure("Nothing was written: somebody began the arc of " + input.character()
                    + " meanwhile; read it with story_read and make the change on what it says");
            case NOWHERE -> {
                if (input.version().isPresent()) {
                    throw new ToolFailure("Nothing was written: " + input.character() + " has no arc you may read"
                            + " anymore; read the story again with story_read");
                }
            }
        }
    }

    /**
     * Returns an arc with the fields given written over it, as the change stores it.
     *
     * @param arc    the arc as it is
     * @param wanted the fields to write, by their stored names
     * @return the arc once changed
     * @throws ToolFailure if the arc cannot be stored like this
     */
    @NotNull
    private static ArcContent written(@NotNull final ArcContent arc,
                                      @NotNull final Map<String, Optional<String>> wanted) throws ToolFailure {
        try {
            return new ArcContent(arc.character(), wanted.get("role").map(StoryRole::new).orElse(arc.role()),
                    wanted.get("want").orElse(arc.want()), wanted.get("lack").orElse(arc.lack()),
                    wanted.get("flaw").orElse(arc.flaw()), wanted.get("matters").orElse(arc.matters()),
                    wanted.get("voice").orElse(arc.voice()), wanted.get("change").orElse(arc.change()), arc.kept());
        } catch (final IllegalArgumentException invalid) {
            throw new ToolFailure("Nothing was written: the arc cannot be stored like this (" + invalid.getMessage()
                    + ")");
        }
    }

    /**
     * Returns what an arc's fields say now, as stored.
     *
     * @param arc the arc
     * @return the fields by their stored names
     */
    @NotNull
    private static Map<String, String> fields(@NotNull final ArcContent arc) {
        return Map.of("role", arc.role().key(), "want", arc.want(), "lack", arc.lack(), "flaw", arc.flaw(),
                "matters", arc.matters(), "voice", arc.voice(), "change", arc.change());
    }

    /**
     * Finds a character the caller may see.
     *
     * @param call      the call
     * @param character the id of the character
     * @return the character, or empty if there is none or the id is malformed
     */
    @NotNull
    private static Optional<ProjectDocument<CharacterContent>> character(@NotNull final ToolCall<ChangeArc> call,
                                                                         @NotNull final String character) {
        try {
            return call.find(NpcApi.CHARACTER, DocumentRef.of(character));
        } catch (final IllegalArgumentException none) {
            return Optional.empty();
        }
    }
}
