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

package de.splatgames.parison.server.platform.mcp.tool.edit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.patch.ChangedBy;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.LeafKind;
import de.splatgames.parison.server.content.document.patch.LeafOutcome;
import de.splatgames.parison.server.content.document.patch.LeafRefusal;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.live.agent.AgentLive;
import de.splatgames.parison.server.content.live.agent.SubmittedOp;
import de.splatgames.parison.server.content.live.service.LiveRefused;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import de.splatgames.parison.server.testing.AgentAccess;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.testing.CountingTransactions;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link ToolEditRouter}: every refusal leaves no write, the write paths get exactly the edits routed to them in
 * one transaction, a refusal in any stage rolls the whole call back, and a call that lost a race is stored again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ToolEditRouterTest {

    /**
     * Reads JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The module of the tool.
     */
    @NotNull
    private static final String SHELF = "acme.shelf";

    /**
     * The project.
     */
    @NotNull
    private static final UUID PROJECT = UUID.fromString("019a0000-0000-7000-8000-0000000000a1");

    /**
     * A whole document of the module.
     */
    @NotNull
    private static final UUID NOTES = UUID.fromString("019a0000-0000-7000-8000-0000000000b1");

    /**
     * A parted document of the module.
     */
    @NotNull
    private static final UUID BOARD = UUID.fromString("019a0000-0000-7000-8000-0000000000b2");

    /**
     * A document of another module.
     */
    @NotNull
    private static final UUID FOREIGN = UUID.fromString("019a0000-0000-7000-8000-0000000000b3");

    /**
     * The agent.
     */
    @NotNull
    private static final Actor AGENT = AgentFixtures.actor(AgentFixtures.person("aiko"),
            AgentFixtures.agent("Claude"));

    /**
     * Where documents lie.
     */
    private ToolQueries queries;

    /**
     * The patches.
     */
    private DocumentPatches patches;

    /**
     * The live channel.
     */
    private AgentLive live;

    /**
     * The suggestions.
     */
    private Suggestions suggestions;

    /**
     * The document service.
     */
    private DocumentService documents;

    /**
     * The access, changing and adding in the module.
     */
    private AgentAccess access;

    /**
     * The transactions a call is stored in.
     */
    private CountingTransactions transactions;

    /**
     * The live operations the call stored, in order.
     */
    private List<SubmittedOp> staged;

    /**
     * Answers each live operation stored through the call's staging: an echo, or a refusal thrown.
     */
    private Function<SubmittedOp, JsonNode> staging;

    /**
     * Sets up the collaborators.
     */
    @BeforeEach
    void setUp() {
        this.queries = mock(ToolQueries.class);
        when(this.queries.places(eq(PROJECT), any())).thenReturn(Map.of(
                NOTES, new DocumentPlace(PROJECT, NOTES, SHELF, "notes", null),
                BOARD, new DocumentPlace(PROJECT, BOARD, SHELF, "boards", null),
                FOREIGN, new DocumentPlace(PROJECT, FOREIGN, "acme.other", "notes", null)));
        this.patches = mock(DocumentPatches.class);
        this.live = mock(AgentLive.class);
        this.suggestions = mock(Suggestions.class);
        this.documents = mock(DocumentService.class);
        this.access = new AgentAccess().module(SHELF, ModuleAccess.CHANGE).module("acme.other", ModuleAccess.CHANGE)
                .allow(Action.ADD, Action.CHANGE);
        this.transactions = new CountingTransactions();
        this.staged = new ArrayList<>();
        this.staging = op -> null;
        when(this.live.together(eq(AGENT), any(), any())).thenAnswer(call -> {
            final Function<AgentLive.Staging, Object> work = call.getArgument(2);
            return work.apply((documentId, op) -> {
                this.staged.add(op);
                return this.staging.apply(op);
            });
        });
    }

    @Test
    @DisplayName("path edits go to the patch as one unit and the call reports them stored")
    void storesPaths() {
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));

        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.PathEdit(ref(NOTES), DocumentPath.parse("/lines/0"), null,
                        JSON.readTree("\"x\""))), false, () -> false);

        assertThat(applied.complete()).isTrue();
        assertThat(applied.edits()).isEqualTo(new EditCount(2, 0, 0));
        final ArgumentCaptor<List<de.splatgames.parison.server.content.document.patch.PathEdit>> sent =
                pathCaptor();
        verify(this.patches).apply(eq(AGENT), sent.capture());
        assertThat(sent.getValue()).hasSize(2).allSatisfy(edit -> assertThat(edit.documentId()).isEqualTo(NOTES));
        assertThat(sent.getValue().getFirst().base()).isEqualTo(JSON.readTree("\"Old\""));
        verifyNoInteractions(this.live, this.suggestions, this.documents);
    }

    @Test
    @DisplayName("a document the agent cannot see is reported missing, without writing anything")
    void missingDocument() {
        final UUID unknown = UUID.fromString("019a0000-0000-7000-8000-0000000000ff");
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.PathEdit(ref(unknown), DocumentPath.parse("/title"), null,
                        JSON.readTree("\"x\""))), false, () -> false);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 2));
        assertThat(applied.sentence()).contains("no document " + unknown).contains("nothing was changed");
        verifyNoInteractions(this.patches, this.live, this.suggestions, this.documents);

        final EditApplication notAnId = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                new Edit.PathEdit(DocumentRef.of("../etc"), DocumentPath.parse("/title"), null,
                        JSON.readTree("\"x\""))), false, () -> false);
        assertThat(notAnId.sentence()).contains("no document ../etc");
    }

    @Test
    @DisplayName("a document of a module the agent may not read is as missing as one that does not exist")
    void unreadableIsMissing() {
        final AgentAccess blind = new AgentAccess().module(SHELF, ModuleAccess.NONE);
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, blind, SHELF, List.of(
                title("Old", "New")), false, () -> false);

        assertThat(applied.sentence()).contains("no document " + NOTES);
        verifyNoInteractions(this.patches);
    }

    @Test
    @DisplayName("a module tool's edit of another module's document is the module's fault and writes nothing")
    void otherModule() {
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.PathEdit(ref(FOREIGN), DocumentPath.parse("/title"),
                        JSON.readTree("\"a\""), JSON.readTree("\"b\""))), false, () -> false);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.sentence()).contains("module acme.other").contains("fault of the module acme.shelf");
        verifyNoInteractions(this.patches);
    }

    @Test
    @DisplayName("a module that may read another module's documents still changes none: cells, objects and a "
            + "document's own edits of it are refused alike and write nothing")
    void readableIsNotChangeable() {
        for (final Edit edit : List.of(new Edit.CellEdit(ref(FOREIGN), "tiles", "ground", 0, 0, 0, 1),
                new Edit.DocumentEdit(Edit.DocumentAction.RENAME, ref(FOREIGN), 1, null, null, "Renamed", null),
                new Edit.DocumentEdit(Edit.DocumentAction.DELETE, ref(FOREIGN), 1, null, null, null, null))) {
            final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(edit),
                    false, () -> false);

            assertThat(applied.complete()).as(edit.toString()).isFalse();
            assertThat(applied.sentence()).as(edit.toString()).contains("module acme.other")
                    .contains("fault of the module acme.shelf");
        }
        verifyNoInteractions(this.patches, this.live, this.suggestions);
    }

    @Test
    @DisplayName("one edit outside the grant refuses the whole call with a sentence naming what to widen")
    void outsideGrant() {
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.PathEdit(ref(NOTES), DocumentPath.parse("/lines/0"),
                        JSON.readTree("\"x\""), null)), false, () -> false);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 2));
        assertThat(applied.sentence()).contains("may not delete from documents of the type notes")
                .contains("Agents page");
        verifyNoInteractions(this.patches);
    }

    @Test
    @DisplayName("edits that must wait are proposed as suggestions after the stored ones landed")
    void suggests() {
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
        this.access.suggest(Action.CHANGE);
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.PathEdit(ref(NOTES), DocumentPath.parse("/lines/0"), null,
                        JSON.readTree("\"x\""))), false, () -> false);

        assertThat(applied.complete()).isTrue();
        assertThat(applied.edits()).isEqualTo(new EditCount(1, 1, 0));
        final ArgumentCaptor<SuggestionDraft> draft = ArgumentCaptor.forClass(SuggestionDraft.class);
        verify(this.suggestions).propose(eq(AGENT), draft.capture());
        assertThat(draft.getValue().target()).as("the suggestion names the module whose tool made it")
                .isEqualTo(JSON.readTree("{\"path\":\"/title\",\"module\":\"acme.shelf\"}"));
    }

    @Test
    @DisplayName("the call's reason reaches every suggestion it makes, and a suggested object carries its name")
    void reasonAndObjectName() {
        when(this.queries.objectNames(eq(BOARD), eq("props"), eq("deco"), any())).thenReturn(Map.of("o2", "House B"));
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.ObjectEdit(ref(BOARD), "props", "deco", "o2", Edit.ObjectAction.MOVE,
                        JSON.readTree("{\"x\":5,\"y\":6}"), JSON.readTree("{\"x\":1,\"y\":2}"))), true,
                "Fixes the typo in the title", () -> false);

        assertThat(applied.edits()).isEqualTo(new EditCount(0, 2, 0));
        final ArgumentCaptor<SuggestionDraft> draft = ArgumentCaptor.forClass(SuggestionDraft.class);
        verify(this.suggestions, times(2)).propose(eq(AGENT), draft.capture());
        assertThat(draft.getAllValues()).allSatisfy(each -> assertThat(each.reason())
                .isEqualTo("Fixes the typo in the title"));
        assertThat(draft.getAllValues().get(1).target().path("name").asString()).isEqualTo("House B");
    }

    @Test
    @DisplayName("a tool that asks to suggest gets suggestions even where the mode would store")
    void asksToSuggest() {
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New")), true, () -> false);

        assertThat(applied.edits()).isEqualTo(new EditCount(0, 1, 0));
        verify(this.suggestions).propose(eq(AGENT), any());
        verifyNoInteractions(this.patches);
    }

    @Test
    @DisplayName("without a suggestion store, a call with an edit that must wait writes nothing at all")
    void noSuggestionStore() {
        this.access.suggest(Action.CHANGE);
        final EditApplication applied = this.router(10, false).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.PathEdit(ref(NOTES), DocumentPath.parse("/lines/0"), null,
                        JSON.readTree("\"x\""))), false, () -> false);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.sentence()).contains("cannot hold suggestions");
        verifyNoInteractions(this.patches);
    }

    @Test
    @DisplayName("an exceeded hourly budget refuses the call before anything is written, and counts nothing")
    void budget() {
        final ToolEditRouter router = this.router(2);
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
        final List<Edit> three = List.of(title("a", "b"), title("b", "c"), title("c", "d"));

        final EditApplication refused = router.apply(AGENT, PROJECT, this.access, SHELF, three, false, () -> false);

        assertThat(refused.complete()).isFalse();
        assertThat(refused.sentence()).contains("3 changes").contains("2 it may make an hour");
        verifyNoInteractions(this.patches);
        assertThat(router.apply(AGENT, PROJECT, this.access, SHELF, three.subList(0, 2), false, () -> false)
                .complete()).isTrue();
    }

    @Test
    @DisplayName("a call cancelled before writing writes nothing")
    void cancelled() {
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New")), false, () -> true);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.sentence()).contains("cancelled");
        verifyNoInteractions(this.patches, this.live, this.suggestions, this.documents);
    }

    @Test
    @DisplayName("a refused patch names who changed each value meanwhile and stores nothing else")
    void patchRefused() {
        final ChangedBy jonas = new ChangedBy(UUID.randomUUID(), "Jonas", AgentFixtures.agent("Lektor"),
                Instant.parse("2026-12-05T09:00:00Z"));
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(false, List.of(
                new LeafOutcome(NOTES, DocumentPath.parse("/title"), LeafKind.REFUSED, JSON.readTree("\"Klinge\""),
                        jonas)), Map.of()));
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Schwert", "Sword"), new Edit.ObjectEdit(ref(BOARD), "props", "deco", "o1",
                        Edit.ObjectAction.CREATE, JSON.readTree("{\"x\":0,\"y\":0}"), null)), false, () -> false);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 2));
        assertThat(applied.sentence()).contains("Nothing was changed").contains("changed meanwhile by Jonas")
                .contains("through the agent Lektor").contains("\"Klinge\"");
        assertThat(this.staged).as("no live operation is stored once the values are refused").isEmpty();
        verify(this.live, never()).submit(any(), any(), anyList());
    }

    @Test
    @DisplayName("a value refused for another reason than a change names nobody as having changed it meanwhile")
    void patchRefusedWithoutConflict() {
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(false, List.of(
                new LeafOutcome(NOTES, DocumentPath.parse("/title"), LeafKind.REFUSED, JSON.readTree("\"Klinge\""),
                        null, LeafRefusal.NOT_WRITABLE_HERE)), Map.of()));
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Schwert", "Sword")), false, () -> false);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.sentence()).contains("Nothing was changed").contains("lies in a part of the document")
                .doesNotContain("meanwhile");
    }

    @Test
    @DisplayName("a live operation refused after another of the same call was stored leaves neither stored: the "
            + "transaction rolls back and nothing reaches the browsers")
    void partialLive() {
        final int[] stored = {0};
        this.staging = op -> {
            if (stored[0]++ == 1) {
                throw new LiveRefused("conflict");
            }
            return null;
        };
        final List<Edit> edits = new ArrayList<>();
        edits.add(new Edit.ObjectEdit(ref(BOARD), "props", "deco", "o1", Edit.ObjectAction.CREATE,
                JSON.readTree("{\"x\":0,\"y\":0}"), null));
        edits.add(new Edit.ObjectEdit(ref(BOARD), "props", "deco", "o2", Edit.ObjectAction.UPDATE,
                JSON.readTree("{\"k\":1}"), JSON.readTree("{\"k\":0}")));
        edits.add(new Edit.CellEdit(ref(BOARD), "tiles", "ground", 0, 0, 0, 1));

        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, edits, false,
                () -> false);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 3));
        assertThat(applied.sentence()).startsWith("Nothing was changed").contains("conflict")
                .doesNotContain("Only part");
        assertThat(this.staged).as("the third operation is never stored").hasSize(2);
        assertThat(this.transactions.committed()).isZero();
        assertThat(this.transactions.rolledBack()).isEqualTo(1);
        verify(this.live, never()).submit(any(), any(), anyList());
    }

    @Test
    @DisplayName("a call that lands stores its values, objects and cells in one committed transaction")
    void storesInOneTransaction() {
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.CellEdit(ref(BOARD), "tiles", "ground", 0, 0, 0, 1),
                new Edit.CellEdit(ref(BOARD), "tiles", "ground", 1, 0, 0, 1)), false, () -> false);

        assertThat(applied.complete()).isTrue();
        assertThat(applied.edits()).isEqualTo(new EditCount(3, 0, 0));
        assertThat(this.staged).as("the cells of one layer travel as one operation").hasSize(1);
        assertThat(this.transactions.committed()).isEqualTo(1);
        assertThat(this.transactions.rolledBack()).isZero();
    }

    @Test
    @DisplayName("a call that lost a race with another writer is stored again from the start")
    void raceIsRetried() {
        when(this.patches.apply(eq(AGENT), anyList())).thenThrow(ApiException.conflict(ProblemType.VERSION_CONFLICT,
                "The documents kept changing")).thenReturn(new PatchResult(true, List.of(), Map.of()));
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New")), false, () -> false);

        assertThat(applied.complete()).isTrue();
        assertThat(applied.edits()).isEqualTo(new EditCount(1, 0, 0));
        assertThat(this.transactions.rolledBack()).isEqualTo(1);
        assertThat(this.transactions.committed()).isEqualTo(1);
    }

    @Test
    @DisplayName("a call that keeps losing races is refused whole after a few attempts")
    void racesExhausted() {
        when(this.patches.apply(eq(AGENT), anyList())).thenThrow(ApiException.conflict(ProblemType.VERSION_CONFLICT,
                "The documents kept changing"));
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New")), false, () -> false);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 1));
        assertThat(applied.sentence()).startsWith("Nothing was changed").contains("kept changing");
        assertThat(this.transactions.committed()).isZero();
        verify(this.patches, times(5)).apply(eq(AGENT), anyList());
    }

    @Test
    @DisplayName("an object edit refused after the path edits passed leaves the path edits unwritten and broadcasts "
            + "nothing")
    void laterLiveRefusalWritesNothing() {
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
        this.staging = op -> {
            throw new LiveRefused("conflict");
        };
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.ObjectEdit(ref(BOARD), "props", "deco", "o2", Edit.ObjectAction.UPDATE,
                        JSON.readTree("{\"k\":1}"), JSON.readTree("{\"k\":0}"))), false, () -> false);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 2));
        assertThat(applied.sentence()).startsWith("Nothing was changed").contains("conflict")
                .doesNotContain("Only part");
        assertThat(this.transactions.committed()).isZero();
        assertThat(this.transactions.rolledBack()).isEqualTo(1);
        verify(this.live, never()).submit(any(), any(), anyList());
        verifyNoInteractions(this.documents, this.suggestions);
    }

    @Test
    @DisplayName("an operation refused because the agent's live budget is spent tells it to wait and send the call "
            + "again, not to read again, and writes nothing")
    void busyAsksToWait() {
        this.staging = op -> {
            throw new LiveRefused("busy");
        };
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                new Edit.CellEdit(ref(BOARD), "tiles", "ground", 0, 0, 0, 1)), false, () -> false);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 1));
        assertThat(applied.sentence()).startsWith("Nothing was changed").contains("Wait a few seconds")
                .contains("send the same call again").doesNotContain("Read the documents again");
        assertThat(this.transactions.committed()).isZero();
        verify(this.live, never()).submit(any(), any(), anyList());
    }

    @Test
    @DisplayName("cells that no longer hold their base refuse the whole call before anything is written")
    void keptCellsWriteNothing() {
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
        this.staging = op -> JSON.readTree("{\"kept\":[1,0]}");
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.CellEdit(ref(BOARD), "tiles", "ground", 0, 0, 0, 1),
                new Edit.CellEdit(ref(BOARD), "tiles", "ground", 1, 0, 0, 1)), false, () -> false);

        assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 3));
        assertThat(applied.sentence()).startsWith("Nothing was changed").contains("1,0");
        assertThat(this.transactions.committed()).isZero();
        verify(this.live, never()).submit(any(), any(), anyList());
    }

    @Test
    @DisplayName("a document edit on a stale version refuses the whole call, the values and cells before it included")
    void staleDocumentVersionWritesNothing() {
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
        when(this.documents.rename(eq(PROJECT), eq(NOTES), eq("Renamed"), eq(3L), any())).thenThrow(
                ApiException.conflict(ProblemType.VERSION_CONFLICT, "Someone else changed the document"));
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.CellEdit(ref(BOARD), "tiles", "ground", 0, 0, 0, 1),
                new Edit.DocumentEdit(Edit.DocumentAction.RENAME, ref(NOTES), 3L, null, null, "Renamed", null)),
                false, () -> false);

        assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 3));
        assertThat(applied.sentence()).startsWith("Nothing was changed").contains("change of a document")
                .contains("Someone else changed the document");
        assertThat(this.transactions.committed()).isZero();
        verify(this.live, never()).submit(any(), any(), anyList());
    }

    @Test
    @DisplayName("a refused creation, change or deletion reads as a sentence and says once that nothing was changed")
    void refusedDocumentEditReads() {
        assertThat(ToolEditRouter.refusedWhole(Action.ADD, "The export key mira stays with this document. Nothing "
                + "was changed.")).isEqualTo("Nothing was changed, because the creation of a document was refused: "
                + "The export key mira stays with this document. Read the documents again before writing.");
        assertThat(ToolEditRouter.refusedWhole(Action.DELETE, null))
                .isEqualTo("Nothing was changed, because the deletion of a document was refused. Read the documents "
                        + "again before writing.");
        for (final Action action : Action.values()) {
            assertThat(ToolEditRouter.refusedWhole(action, "Taken."))
                    .doesNotContain(" to of ", " from of ", " on of ", "..").containsOnlyOnce("Nothing was changed");
        }
    }

    @Test
    @DisplayName("a suggestion the store refuses refuses the stored edits of the same call as well")
    void refusedSuggestionWritesNothing() {
        when(this.patches.apply(eq(AGENT), anyList())).thenReturn(new PatchResult(true, List.of(), Map.of()));
        when(this.suggestions.propose(eq(AGENT), any())).thenThrow(new IllegalArgumentException(
                "the suggestion does not have its kind's shape"));
        this.access.suggest(Action.ADD);
        final EditApplication applied = this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(
                title("Old", "New"), new Edit.PathEdit(ref(NOTES), DocumentPath.parse("/lines/0"), null,
                        JSON.readTree("\"x\""))), false, () -> false);

        assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 2));
        assertThat(applied.sentence()).startsWith("Nothing was changed").contains("shape");
        assertThat(this.transactions.committed()).isZero();
        verify(this.patches, times(1)).apply(eq(AGENT), anyList());
    }

    @Test
    @DisplayName("without the live channel, object edits are refused before the patch runs")
    void noLive() {
        final ToolEditRouter router = new ToolEditRouter(this.queries, empty(), provided(DocumentPatches.class,
                this.patches), empty(), provided(Suggestions.class, this.suggestions), this.documents, budgets(10),
                empty(), this.transactions);
        final EditApplication applied = router.apply(AGENT, PROJECT, this.access, SHELF, List.of(title("a", "b"),
                new Edit.CellEdit(ref(BOARD), "tiles", "ground", 0, 0, 0, 1)), false, () -> false);

        assertThat(applied.sentence()).contains("objects and cells");
        verify(this.patches, never()).apply(any(), anyList());
    }

    @Test
    @DisplayName("only agents are routed, and nulls are refused")
    void contracts() {
        final Actor person = Actor.of(AgentFixtures.person("aiko"));
        assertThatThrownBy(() -> this.router(10).apply(person, PROJECT, this.access, SHELF, List.of(), false,
                () -> false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(), false, null))
                .isInstanceOf(NullPointerException.class);
        assertThat(this.router(10).apply(AGENT, PROJECT, this.access, SHELF, List.of(), false, () -> true))
                .isEqualTo(EditApplication.none());
    }

    /**
     * Builds the router with every write path installed.
     *
     * @param writesPerHour the hourly budget
     * @return the router
     */
    @NotNull
    private ToolEditRouter router(final int writesPerHour) {
        return this.router(writesPerHour, true);
    }

    /**
     * Builds the router.
     *
     * @param writesPerHour the hourly budget
     * @param suggesting    whether a suggestion store is installed
     * @return the router
     */
    @NotNull
    private ToolEditRouter router(final int writesPerHour, final boolean suggesting) {
        return new ToolEditRouter(this.queries, empty(), provided(DocumentPatches.class, this.patches),
                provided(AgentLive.class, this.live), suggesting ? provided(Suggestions.class, this.suggestions)
                : empty(), this.documents, budgets(writesPerHour), empty(), this.transactions);
    }

    /**
     * Returns budgets with an hourly limit.
     *
     * @param writesPerHour the limit
     * @return the budgets
     */
    @NotNull
    private static CallBudgets budgets(final int writesPerHour) {
        return new CallBudgets(Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC),
                () -> new AgentSettings(true, true, true, List.of(), 100, writesPerHour, 100_000,
                        Duration.ofDays(1), Duration.ofDays(1)));
    }

    /**
     * Returns a provider of one bean.
     *
     * @param <T>  the bean's type
     * @param type the bean's type
     * @param bean the bean
     * @return the provider
     */
    @NotNull
    private static <T> ObjectProvider<T> provided(@NotNull final Class<T> type,
                                                                                   @NotNull final T bean) {
        final StaticListableBeanFactory factory = new StaticListableBeanFactory();
        factory.addBean(type.getSimpleName(), bean);
        return factory.getBeanProvider(type);
    }

    /**
     * Returns a provider that never has a bean.
     *
     * @param <T> the bean's type
     * @return the provider
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> empty() {
        return (ObjectProvider<T>) new StaticListableBeanFactory().getBeanProvider(Void.class);
    }

    /**
     * Sets the notes' title.
     *
     * @param from the title read
     * @param to   the new title
     * @return the edit
     */
    @NotNull
    private static Edit title(@NotNull final String from, @NotNull final String to) {
        return new Edit.PathEdit(ref(NOTES), DocumentPath.parse("/title"), JSON.readTree("\"" + from + "\""),
                JSON.readTree("\"" + to + "\""));
    }

    /**
     * Returns a reference.
     *
     * @param id the document
     * @return the reference
     */
    @NotNull
    private static DocumentRef ref(@NotNull final UUID id) {
        return DocumentRef.of(id.toString());
    }

    /**
     * Returns a captor of path lists.
     *
     * @return the captor
     */
    @NotNull
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<List<de.splatgames.parison.server.content.document.patch.PathEdit>> pathCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    }
}
