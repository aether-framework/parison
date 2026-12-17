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
package de.splatgames.parison.npc.action;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.extension.AspectActions;
import de.splatgames.parison.npc.api.extension.AspectSet;
import de.splatgames.parison.npc.api.extension.SetAspect;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Sets one module's own aspect on a character or archetype, for the module's tools and actions.
 *
 * <p>Only the module that owns the aspect's payload type may change it, and only from its own code: the module that
 * ran the action, not the input, decides. The change is a compare-and-set twice over: the action refuses when the
 * character's own aspect is not the one the module read, and it writes the whole aspect list with the list it read as
 * the base, so a change another person or module made to any aspect in the meantime makes the host refuse the call
 * instead of overwriting it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SetAspectAction {

    /**
     * The place of the aspect list in a character's document.
     */
    @NotNull
    static final DocumentPath ASPECTS = DocumentPath.ROOT.property("aspects");

    /**
     * Not instantiable.
     */
    private SetAspectAction() {
    }

    /**
     * Declares the action.
     *
     * @param module the module's declaration
     * @throws NullPointerException if {@code module} is {@code null}
     */
    public static void define(@NotNull final ModuleSpec module) {
        Objects.requireNonNull(module, "module").action(AspectActions.SET, SetAspectAction::set)
                .title("Change a module's aspect of a character")
                .intent(ToolIntent.CHANGE)
                .documents(NpcApi.CHARACTER, NpcApi.ARCHETYPE);
    }

    /**
     * Sets the aspect.
     *
     * @param call the call
     * @return whether the aspect changed
     * @throws ActionFailure if a module may not change the aspect, the character is not there, or its aspect is no
     *                       longer the one the module read
     */
    @NotNull
    static AspectSet set(@NotNull final ActionCall<SetAspect> call) throws ActionFailure {
        final SetAspect input = call.input();
        final PayloadType type = input.aspect().or(input::replaces).orElseThrow().type();
        final Optional<ModuleId> calling = call.callingModule();
        if (calling.isEmpty()) {
            throw new ActionFailure("Aspects are changed by the module that keeps them, from its own tools and "
                    + "actions; nothing was changed.");
        }
        if (!type.module().equals(calling.get())) {
            throw new ActionFailure("The module " + calling.get() + " may change only its own aspects, and "
                    + type.id() + " belongs to " + type.module() + "; nothing was changed.");
        }
        final DocumentRef ref = DocumentRef.of(input.character());
        final Optional<ProjectDocument<CharacterContent>> found = call.find(NpcApi.CHARACTER, ref)
                .or(() -> call.find(NpcApi.ARCHETYPE, ref));
        if (found.isEmpty()) {
            throw new ActionFailure("There is no character or archetype " + input.character() + " outside the "
                    + "trash, so its aspect " + type.id() + " was not changed.");
        }
        final List<ContributedPayload> before = found.get().content().aspects();
        final Optional<ContributedPayload> own = ContributedPayload.find(before, type);
        if (!own.equals(input.replaces())) {
            throw new ActionFailure("The aspect " + type.id() + " of " + found.get().name() + " changed since it "
                    + "was read; read it again and repeat the change. Nothing was changed.");
        }
        if (own.equals(input.aspect())) {
            return new AspectSet(false);
        }
        final List<ContributedPayload> after = replace(before, type, input.aspect());
        call.edits().set(ref, ASPECTS, encode(before), encode(after));
        return new AspectSet(true);
    }

    /**
     * Returns an aspect list with the aspect of one type replaced in place, added at the end, or removed.
     *
     * @param aspects the list
     * @param type    the payload type
     * @param aspect  the new aspect, or empty to remove it
     * @return the new list
     */
    @NotNull
    static List<ContributedPayload> replace(@NotNull final List<ContributedPayload> aspects,
                                            @NotNull final PayloadType type,
                                            @NotNull final Optional<ContributedPayload> aspect) {
        final List<ContributedPayload> after = new ArrayList<>();
        boolean placed = false;
        for (final ContributedPayload existing : aspects) {
            if (!existing.type().equals(type)) {
                after.add(existing);
            } else if (aspect.isPresent()) {
                after.add(aspect.get());
                placed = true;
            }
        }
        if (!placed && aspect.isPresent()) {
            after.add(aspect.get());
        }
        return List.copyOf(after);
    }

    /**
     * Encodes an aspect list as a character document stores it.
     *
     * @param aspects the list
     * @return the JSON array
     */
    @NotNull
    static JsonNode encode(@NotNull final List<ContributedPayload> aspects) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final ContributedPayload aspect : aspects) {
            array.add(ContributedPayload.CODEC.encodeStart(JsonNodeOps.INSTANCE, aspect)
                    .getOrThrow(IllegalStateException::new));
        }
        return array;
    }
}
