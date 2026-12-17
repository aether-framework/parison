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

package de.splatgames.parison.dialog.document;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.FoundReference;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks that references are found where the codec keeps a part of a conversation without understanding it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DialogReferencesTest {

    private static final String MIRA = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e01";

    private static final String WORLD = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e02";

    private static final String SCENE = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e03";

    private static final String VOICE = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e04";

    private static final String MET = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e05";

    private static final String FLAG = "{\"world\":{\"document\":\"" + WORLD + "\"},\"flag\":\"" + MET + "\"}";

    @Test
    @DisplayName("a call that does not say whether it waits still names its scene")
    void callWithoutWaits() {
        assertThat(find("{\"nodes\":[{\"id\":\"a\",\"kind\":\"call\",\"scene\":{\"document\":\"" + SCENE + "\"}}]}"))
                .containsExactly(new FoundReference("document", SCENE, null, "/nodes/0/scene"));
    }

    @Test
    @DisplayName("a newer kind of node names its files, its documents and what lies inside a document")
    void newerKind() {
        assertThat(find("{\"nodes\":[{\"id\":\"a\",\"kind\":\"sing\",\"a/b~c\":[7,{\"asset\":\"" + VOICE
                + "\",\"revision\":4}],\"flag\":" + FLAG + ",\"by\":{\"character\":{\"document\":\"" + MIRA
                + "\"}}}]}"))
                .containsExactlyInAnyOrder(
                        new FoundReference("asset", VOICE, 4, "/nodes/0/a~1b~0c/1"),
                        new FoundReference("core.world/flag", WORLD + "#" + MET, null, "/nodes/0/flag"),
                        new FoundReference("core.npc/character", MIRA, null, "/nodes/0/by"));
    }

    @Test
    @DisplayName("a choice with one malformed answer id names the references of every answer")
    void malformedAnswer() {
        assertThat(find("{\"nodes\":[{\"id\":\"a\",\"kind\":\"choice\",\"choice\":{\"answers\":[{\"id\":\"A b\","
                + "\"effects\":[{\"set\":\"flag\",\"flag\":" + FLAG + ",\"value\":true}]},{\"id\":\"b\",\"when\":"
                + "{\"term\":\"core.world/flag\",\"params\":{\"flag\":" + FLAG + "}}}]}}]}"))
                .containsExactlyInAnyOrder(
                        new FoundReference("core.world/flag", WORLD + "#" + MET, null,
                                "/nodes/0/choice/answers/0/effects/0/flag"),
                        new FoundReference("core.world/flag", WORLD + "#" + MET, null,
                                "/nodes/0/choice/answers/1/when/params/flag"));
    }

    @Test
    @DisplayName("a participant that cannot be read still names its character")
    void unreadableParticipant() {
        assertThat(find("{\"cast\":[{\"id\":\"a\",\"who\":{\"player\":true}},{\"id\":\"b\",\"who\":{\"player\":true,"
                + "\"character\":{\"document\":\"" + MIRA + "\"}}}]}"))
                .containsExactly(new FoundReference("core.npc/character", MIRA, null, "/cast/1/who"));
    }

    @Test
    @DisplayName("fields this version does not know are searched at every place they are kept")
    void unknownFields() {
        final String scene = "{\"document\":\"" + SCENE + "\"}";
        assertThat(find("{\"later\":" + scene + ",\"cast\":[{\"id\":\"a\",\"later\":" + scene
                + ",\"who\":{\"player\":true,\"later\":" + scene + "}}],\"nodes\":["
                + "{\"id\":\"a\",\"kind\":\"end\",\"later\":" + scene + ",\"in\":{\"node\":\"b\",\"outcome\":\"x\","
                + "\"later\":" + scene + "}},"
                + "{\"id\":\"b\",\"kind\":\"line\",\"line\":{\"later\":" + scene + "}},"
                + "{\"id\":\"c\",\"kind\":\"choice\",\"choice\":{\"later\":" + scene
                + ",\"answers\":[{\"id\":\"x\",\"later\":" + scene + "}]}}]}"))
                .extracting(FoundReference::path)
                .containsExactlyInAnyOrder("/later", "/cast/0/later", "/cast/0/who/later", "/nodes/0/later",
                        "/nodes/0/in/later", "/nodes/1/line/later", "/nodes/2/choice/later",
                        "/nodes/2/choice/answers/0/later");
    }

    @Test
    @DisplayName("what the codec understands is left to the codec, and the data of another module to that module")
    void understoodParts() {
        assertThat(find("{\"cast\":[{\"id\":\"a\",\"who\":{\"character\":{\"document\":\"" + MIRA + "\"}}}],\"nodes\":["
                + "{\"id\":\"a\",\"kind\":\"call\",\"waits\":true,\"scene\":{\"document\":\"" + SCENE + "\"}},"
                + "{\"id\":\"b\",\"kind\":\"contributed\",\"payload\":{\"$payload\":\"acme.songs:song\",\"version\":1,"
                + "\"data\":{\"scene\":{\"document\":\"" + SCENE + "\"}}}}]}"))
                .isEmpty();
    }

    @Test
    @DisplayName("a text that looks like an id, an empty target and other shapes are no references")
    void otherShapes() {
        assertThat(find("{\"nodes\":[{\"id\":\"a\",\"kind\":\"sing\",\"title\":\"" + SCENE + "\",\"b\":{\"document\":"
                + "\" \"},\"c\":{\"document\":5},\"d\":{\"asset\":\"no-uuid\"},\"e\":{\"asset\":\"" + VOICE
                + "\",\"revision\":\"x\"},\"f\":{\"document\":\"" + SCENE + "\",\"more\":1}}]}"))
                .isEmpty();
    }

    @Test
    @DisplayName("content that is no conversation at all is searched as a whole")
    void noConversation() {
        assertThat(find("{\"nodes\":{\"x\":{\"document\":\"" + SCENE + "\"}}}"))
                .containsExactly(new FoundReference("document", SCENE, null, "/nodes/x"));
    }

    @NotNull
    private static List<FoundReference> find(@NotNull final String dialog) {
        return DialogReferences.find(Optional.empty(), JsonMapper.builder().build().readTree(dialog),
                Extensions.none());
    }
}
