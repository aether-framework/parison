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

package de.splatgames.parison.examples.parts;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.examples.quest.QuestModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartedContent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Runs the examples of documents stored in parts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PartsExamplesTest {

    @Test
    @DisplayName("the declaration example stores the board in parts and round-trips it through the whole form")
    void declaresParts() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            module.id(QuestModule.ID).version("1.0.0").requiresHost("^0.1").displayName("Quests");
            PartsExamples.declareParts(module);
        });
        final DocumentDefinition<Board> board = definition.document(BoardParts.BOARD).orElseThrow();
        final Board harbor = new Board("Harbor", Map.of("0,0", new Tiles(List.of(1, 2)), "1,0",
                new Tiles(List.of(3))));

        final JsonNode whole = board.codec().encodeStart(JsonNodeOps.INSTANCE, harbor).result().orElseThrow();

        assertThat(board.storedInParts()).isTrue();
        assertThat(whole.toString()).isEqualTo("{\"head\":{\"title\":\"Harbor\"},\"parts\":{"
                + "\"tiles/0,0\":{\"cells\":[1,2]},\"tiles/1,0\":{\"cells\":[3]}}}");
        assertThat(board.codec().parse(JsonNodeOps.INSTANCE, whole).result()).contains(harbor);
    }

    @Test
    @DisplayName("the content example holds a head and two tile chunks")
    void buildsContent() {
        final PartedContent<BoardHead> content = PartsExamples.partedContent();

        assertThat(content.head()).isEqualTo(new BoardHead("Harbor"));
        assertThat(content.keys()).containsExactly(PartKey.of("tiles/0,0"), PartKey.of("tiles/1,0"));
        assertThat(content.part(BoardParts.TILES, PartKey.of("tiles/1,0"))).contains(new Tiles(List.of(3)));
    }
}
