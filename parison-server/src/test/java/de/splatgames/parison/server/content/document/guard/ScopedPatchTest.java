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

package de.splatgames.parison.server.content.document.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.lingo.LingoModule;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.LeafKind;
import de.splatgames.parison.server.content.document.patch.LeafOutcome;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.patch.PathEdit;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.history.revert.AgentRevert;
import de.splatgames.parison.server.content.history.revert.RevertPreview;
import de.splatgames.parison.server.content.history.revert.RevertScope;
import de.splatgames.parison.server.content.history.revert.RevertWindow;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A patch or an undo that would change a value outside what its writer may change answers with a refusal instead of
 * throwing: the patch names the refused values as refused leaves, the undo refuses in a plain sentence, and neither
 * stores anything.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScopedPatchTest extends LingoServer {

    /**
     * The document service.
     */
    @Autowired
    private DocumentService documents;

    /**
     * The patches.
     */
    @Autowired
    private DocumentPatches patches;

    /**
     * The undo of an agent's work.
     */
    @Autowired
    private AgentRevert reverts;

    /**
     * Creates the test class.
     */
    ScopedPatchTest() {
        // JUnit instantiates it.
    }

    /**
     * Creates the people and the project, and narrows the translator to Japanese.
     */
    @BeforeEach
    void translatorForJapanese() {
        this.start();
        this.narrow(List.of("ja"));
    }

    @Test
    @DisplayName("a patch that writes German for a translator of Japanese answers refused leaves and stores nothing")
    void patchOutsideScope() {
        final DocumentEntity table = this.table(table("Greetings", Map.of("de", "Hallo", "ja", "")));
        final DocumentPath japanese = DocumentPath.parse("/entries/{e0}/texts/ja");
        final DocumentPath german = DocumentPath.parse("/entries/{e0}/texts/de");

        final PatchResult result = this.patches.apply(Actor.of(this.aiko()), List.of(
                new PathEdit(table.id(), japanese, text(""), text("こんにちは")),
                new PathEdit(table.id(), german, text("Hallo"), text("Servus"))));

        assertThat(result.applied()).isFalse();
        assertThat(result.refusal()).isNotBlank();
        assertThat(result.leaves()).extracting(LeafOutcome::kind).containsExactly(LeafKind.APPLIED,
                LeafKind.REFUSED);
        final LeafOutcome refused = result.leaves().get(1);
        assertThat(refused.path()).isEqualTo(german);
        assertThat(refused.current()).isEqualTo(text("Hallo"));
        assertThat(refused.by()).as("nobody changed it meanwhile").isNull();
        assertThat(result.versions()).containsEntry(table.id(), table.version());
        assertThat(this.documents.read(this.projectId, table.id(), this.olga()).document().version())
                .as("nothing stored, not even the Japanese").isEqualTo(table.version());
    }

    @Test
    @DisplayName("a patch that replaces a whole entry refuses the entry's edit, the Japanese alone is stored")
    void patchAroundScope() {
        final DocumentEntity table = this.table(table("Greetings", Map.of("de", "Hallo", "ja", "")));
        final DocumentPath texts = DocumentPath.parse("/entries/{e0}/texts");
        final ObjectNode before = JsonNodeFactory.instance.objectNode().put("de",
                "Hallo").put("ja", "");
        final ObjectNode after = JsonNodeFactory.instance.objectNode().put("de",
                "Servus").put("ja", "やあ");

        final PatchResult whole = this.patches.apply(Actor.of(this.aiko()), List.of(new PathEdit(table.id(), texts,
                before, after)));
        assertThat(whole.applied()).isFalse();
        assertThat(whole.leaves()).singleElement().satisfies(leaf -> {
            assertThat(leaf.kind()).isEqualTo(LeafKind.REFUSED);
            assertThat(leaf.current()).isEqualTo(before);
        });

        final PatchResult japanese = this.patches.apply(Actor.of(this.aiko()), List.of(new PathEdit(table.id(),
                DocumentPath.parse("/entries/{e0}/texts/ja"), text(""), text("やあ"))));
        assertThat(japanese.applied()).isTrue();
        assertThat(japanese.refusal()).isNull();
    }

    @Test
    @DisplayName("an agent refused by its person's own language rule reads the limit in its terms, without the "
            + "browser's sentence and without the Agents page; people keep the browser's sentence")
    void agentRefusedByPersonsRule() {
        final DocumentEntity table = this.table(table("Greetings", Map.of("de", "Hallo", "ja", "")));
        final Actor agent = this.agent(null);
        final String name = this.aiko().displayName();

        final PatchResult result = ActingAs.call(agent, () -> this.patches.apply(agent, List.of(new PathEdit(
                table.id(), DocumentPath.parse("/entries/{e0}/texts/de"), text("Hallo"), text("Servus")))));

        assertThat(result.applied()).isFalse();
        assertThat(result.refusal()).contains("kept for you to copy or discard");
        assertThat(result.forAgent()).isEqualTo(name + " may change only Japanese (ja) here, and so may this agent; "
                + "this call changes German (de). That limit is " + name + "'s own permission in this project, "
                + "which the project's owners set. Leave these values out and send the others again.");
        final PatchResult person = this.patches.apply(Actor.of(this.aiko()), List.of(new PathEdit(table.id(),
                DocumentPath.parse("/entries/{e0}/texts/de"), text("Hallo"), text("Servus"))));
        assertThat(person.forAgent()).as("a person reads the browser's sentence only").isNull();
    }

    @Test
    @DisplayName("an agent refused by its own grant is told so and where its person widens it; a change of what every "
            + "language shares is said as such")
    void agentRefusedByGrant() {
        this.narrow(null);
        final DocumentEntity table = this.table(table("Greetings", Map.of("de", "Hallo", "ja", "")));
        final Actor agent = this.agent(List.of("ja"));
        final String name = this.aiko().displayName();

        final PatchResult german = ActingAs.call(agent, () -> this.patches.apply(agent, List.of(new PathEdit(
                table.id(), DocumentPath.parse("/entries/{e0}/texts/de"), text("Hallo"), text("Servus")))));
        assertThat(german.forAgent()).isEqualTo("This agent may change only Japanese (ja) here; this call changes "
                + "German (de). " + name + " can widen the agent's language values on the Agents page in Parison. "
                + "Leave these values out and send the others again.");

        final ObjectNode before = JsonNodeFactory.instance.objectNode().put("de", "Hallo").put("ja", "");
        final ObjectNode after = JsonNodeFactory.instance.objectNode().put("de", "Servus").put("ja", "やあ");
        final PatchResult whole = ActingAs.call(agent, () -> this.patches.apply(agent, List.of(new PathEdit(
                table.id(), DocumentPath.parse("/entries/{e0}/texts"), before, after))));
        assertThat(whole.applied()).isFalse();
        assertThat(whole.forAgent()).startsWith("This agent may change only Japanese (ja) here; this call changes ");
    }

    @Test
    @DisplayName("an undo that would put back German the person may no longer change refuses plainly, storing nothing")
    void undoOutsideScope() {
        this.narrow(null);
        final DocumentEntity table = this.table(table("Greetings", Map.of("de", "Hallo", "ja", "")));
        final Actor agent = this.agent(null);
        final PatchResult written = ActingAs.call(agent, () -> this.patches.apply(agent, List.of(new PathEdit(
                table.id(), DocumentPath.parse("/entries/{e0}/texts/de"), text("Hallo"), text("Servus")))));
        assertThat(written.applied()).isTrue();
        final long version = written.versions().get(table.id());
        this.narrow(List.of("ja"));
        final UserEntity aiko = this.aiko();
        final RevertScope scope = new RevertScope(agent.agent().connectionId(), RevertWindow.ALL, null);

        final RevertPreview preview = this.reverts.preview(Actor.of(aiko), scope);
        assertThat(preview.documents()).as("she still changes the table, so the undo plans it").isNotEmpty();
        assertThatThrownBy(() -> this.reverts.run(Actor.of(aiko), scope, preview.token()))
                .as("a refused undo never escapes as the guard's exception")
                .isInstanceOfSatisfying(ApiException.class, refused -> {
                    assertThat(refused.status().value()).isEqualTo(403);
                    assertThat(refused.type()).isEqualTo(ProblemType.WRITE_REFUSED);
                    assertThat(refused.getMessage()).startsWith("Nothing was undone")
                            .contains("/entries/{e0}/texts/de");
                });
        assertThat(this.documents.read(this.projectId, table.id(), this.olga()).document().version())
                .as("the German stays as the agent left it").isEqualTo(version);
    }

    /**
     * Returns a JSON text.
     *
     * @param value the text
     * @return the node
     */
    @NotNull
    private static JsonNode text(@NotNull final String value) {
        return JsonNodeFactory.instance.stringNode(value);
    }

    /**
     * Creates a table as the owner and stores its content.
     *
     * @param table the content
     * @return the stored document
     */
    @NotNull
    private DocumentEntity table(@NotNull final LingoModule.Table table) {
        final UserEntity olga = this.olga();
        final DocumentEntity created = this.documents.create(this.projectId, LingoModule.ID.value(), "table",
                "Table " + UUID.randomUUID().toString().substring(0, 4), olga);
        return this.documents.replace(this.projectId, created.id(), content(table), 1, created.version(), olga)
                .document();
    }
}
