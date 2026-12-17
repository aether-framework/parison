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

package de.splatgames.parison.npc.appearance;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.rig.RigContent;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Makes an empty rig from a character's look, {@code core.npc.rig_create}: a project without a rig cannot start a look,
 * so the look offers to make one, and the person goes on in the rig editor.
 *
 * <p>The rig starts as every new rig does, with square frames of 48 pixels and nothing in them; the document is named
 * as given.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RigCreation {

    /**
     * Makes an empty rig, {@code core.npc.rig_create}.
     */
    @NotNull
    public static final ActionRef<Create, Created> CREATE = ActionRef.of(NpcApi.ID, "rig_create", 1, Create.class,
            Created.class);

    /**
     * Not instantiated: the action is a function.
     */
    private RigCreation() {
    }

    /**
     * Declares the action.
     *
     * @param module the module specification
     * @throws NullPointerException if {@code module} is {@code null}
     */
    public static void declare(@NotNull final ModuleSpec module) {
        Objects.requireNonNull(module, "module");
        module.action(CREATE, RigCreation::create)
                .title("Make an empty rig with a name")
                .intent(ToolIntent.ADD)
                .documents(NpcApi.RIG)
                .creates(NpcApi.RIG, wanted -> new Create(wanted.name(), wanted.folder()));
    }

    /**
     * Makes the rig.
     *
     * @param call the call
     * @return the new rig's id
     * @throws ActionFailure if the name is blank
     */
    @NotNull
    static Created create(@NotNull final ActionCall<Create> call) throws ActionFailure {
        final Create input = call.input();
        final String name = input.name().strip();
        if (name.isEmpty()) {
            throw new ActionFailure("A rig needs a name, so nothing was made.");
        }
        final JsonNode json = RigContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, RigDocuments.fresh())
                .getOrThrow(IllegalStateException::new);
        final DocumentRef created = call.edits().createDocumentAs(NpcApi.RIG, input.folder().orElse(null), name, json);
        return new Created(created.id());
    }

    /**
     * What to make.
     *
     * @param name   the name, as typed; it becomes the document's name
     * @param folder the folder to put it in, or empty for the top of the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Create(@NotNull String name, @NotNull Optional<String> folder) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Create {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(folder, "folder");
        }
    }

    /**
     * What was made.
     *
     * @param id the new rig's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Created(@NotNull String id) {

        /**
         * Checks the component.
         *
         * @throws NullPointerException if {@code id} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Created {
            Objects.requireNonNull(id, "id");
        }
    }
}
