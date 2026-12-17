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

package de.splatgames.parison.examples.dialog;

import de.splatgames.parison.dialog.api.NodeKind;
import de.splatgames.parison.dialog.api.NodeType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.BooleanNode;

/**
 * A node of a conversation: everybody who takes part sings a song.
 *
 * @param title    the name of the song
 * @param together whether the player joins in
 * @author Erik Pförtner
 * @since 0.1.0
 */
// @start region="songNode"
public record Song(@NotNull String title, boolean together) {

    /**
     * How the node is stored.
     */
    @NotNull
    public static final NodeType<Song> TYPE =
            NodeType.of(PayloadType.of(SongsModule.ID, "song"), 1, Song.class);

    /**
     * Returns what Parison shows and knows about the node.
     *
     * @return the kind of node
     */
    @NotNull
    public static NodeKind kind() {
        return NodeKind.of(TYPE, LocalizedText.of("Sing a song", Map.of("de", "Lied singen")))
                .sentence(LocalizedText.of("They sing {title}", Map.of("de", "Sie singen {title}")))
                .fields(FieldSchema.of(
                        Field.of("title", LocalizedText.of("Song"), FieldType.TEXT).asMandatory(),
                        Field.of("together", LocalizedText.of("The player joins in"), FieldType.BOOL)
                                .withDefault(BooleanNode.FALSE)))
                .changes(song -> List.of(Effect.fact(sung(song.title()), Effect.Change.ADD,
                        new VariableValue.IntegerValue(1))));
    }

    /**
     * Returns the fact "how often a song was sung", which conditions can ask for.
     *
     * @param title the name of the song
     * @return the fact
     */
    @NotNull
    public static FactKey sung(@NotNull final String title) {
        return FactKey.count(SongsModule.ID + ":sung", title);
    }
}
// @end
