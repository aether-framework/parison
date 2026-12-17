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

package de.splatgames.parison.server.content.history.revert.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.splatgames.parison.server.common.actor.dto.AgentView;
import de.splatgames.parison.server.content.document.patch.ChangedBy;
import de.splatgames.parison.server.content.history.revert.DocumentRevert;
import de.splatgames.parison.server.content.history.revert.DocumentStep;
import de.splatgames.parison.server.content.history.revert.LeftAlone;
import de.splatgames.parison.server.content.history.revert.RevertPreview;
import de.splatgames.parison.server.content.history.revert.RevertResult;
import de.splatgames.parison.server.content.history.revert.RevertWindow;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The JSON bodies of the API that undoes an agent's work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.history.revert.web.v1.AgentRevertController
 */
public final class RevertViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private RevertViews() {
    }

    /**
     * What to preview.
     *
     * @param window   how far back
     * @param document one document, or {@code null} for everything the agent did
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AgentRevertRequest", description = "What an undo of an agent's work covers.")
    public record PreviewRequest(
            @Schema(description = "How far back: LAST_RUN (the agent's newest calls back to the first pause of more "
                    + "than ten minutes), TODAY (since midnight in the server's time zone) or ALL (everything since "
                    + "the agent was connected).", example = "LAST_RUN") @Nullable RevertWindow window,
            @Schema(description = "Only this document; absent for every document the agent changed.",
                    nullable = true) @Nullable UUID document) {
    }

    /**
     * What to run.
     *
     * @param window   how far back, as previewed
     * @param document one document, or {@code null}, as previewed
     * @param token    the preview's token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AgentRevertRun", description = "An undo of an agent's work as a preview showed it.")
    public record RunRequest(
            @Schema(description = "How far back, as previewed.", example = "LAST_RUN") @Nullable RevertWindow window,
            @Schema(description = "Only this document, as previewed; absent for every document.", nullable = true)
            @Nullable UUID document,
            @Schema(description = "The token of the preview the person confirmed.") @Nullable String token) {
    }

    /**
     * Who changed something since the agent.
     *
     * @param person the person's account id; the nil id when the record names nobody
     * @param name   the person's name as shown
     * @param agent  the agent that made the change for the person, or {@code null}
     * @param at     when the change was stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AgentRevertWriter", description = "Who changed a place after the agent.")
    public record WriterView(
            @Schema(description = "The person's account id; the nil id when the history names nobody.")
            @NotNull UUID person,
            @Schema(description = "The person's name as shown.", example = "Jonas") @NotNull String name,
            @Schema(description = "The agent that made the change for the person; absent when the person made it.",
                    nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable AgentView agent,
            @Schema(description = "When the change was stored.") @NotNull Instant at) {

        /**
         * Converts who changed something.
         *
         * @param by who changed it
         * @return the view
         * @throws NullPointerException if {@code by} is {@code null}
         */
        @NotNull
        public static WriterView of(@NotNull final ChangedBy by) {
            final AgentView agent = by.agent() == null ? null : new AgentView(by.agent().connectionId(),
                    by.agent().name(), by.agent().ownParticipant(), by.personId(), by.displayName());
            return new WriterView(by.personId(), by.displayName(), agent, by.at());
        }
    }

    /**
     * A change of the agent the undo leaves.
     *
     * @param part   the part the place is in, or {@code null} for a whole document or a head
     * @param path   the place
     * @param reason why it stays
     * @param by     who changed it since, or who deleted the document it refers to
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AgentRevertLeft", description = "A change of the agent the undo leaves, with the reason.")
    public record LeftView(
            @Schema(description = "The part the place is in, such as tiles/ground/0,0; absent for a value of a whole "
                    + "document or of a map's head.", nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable String part,
            @Schema(description = "The place: a path in the document's content, or in the part (/cells/x,y for a "
                    + "cell at map coordinates x and y, /<id> for an object).",
                    example = "/entries/{019a}/texts/ja/text") @NotNull String path,
            @Schema(description = "Why it stays: CHANGED_SINCE (someone changed the place since), DOCUMENT_DELETED "
                    + "(nobody changed it, but undoing it would refer to a document that was deleted since).",
                    example = "CHANGED_SINCE") @NotNull LeftAlone.Reason reason,
            @Schema(description = "For CHANGED_SINCE who changed it since; for DOCUMENT_DELETED who deleted that "
                    + "document, which can be the agent itself.") @NotNull WriterView by) {

        /**
         * Converts a change left alone.
         *
         * @param left the change
         * @return the view
         * @throws NullPointerException if {@code left} is {@code null}
         */
        @NotNull
        public static LeftView of(@NotNull final LeftAlone left) {
            return new LeftView(left.part() == null ? null : left.part().value(), left.path().toString(),
                    left.reason(), WriterView.of(left.by()));
        }
    }

    /**
     * One thing the agent did to a document as a whole, and what the undo does with it.
     *
     * @param kind   what the agent did
     * @param undone whether the undo takes it back
     * @param name   for a rename, the name the document gets back
     * @param folder for a move, the folder it goes back to as a path of names, empty for the top
     * @param reason why it stays, when it stays
     * @param by     who changed the document since, for the reasons that name someone
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AgentRevertStep", description = "One thing the agent did to a document as a whole, and what the "
            + "undo does with it.")
    public record StepView(
            @Schema(description = "What the agent did: CREATED (undone: the document goes to the trash), DELETED "
                    + "(undone: it comes back from the trash), RENAMED (undone: its name goes back), MOVED (undone: "
                    + "it goes back to its folder).", example = "CREATED") @NotNull DocumentStep.Kind kind,
            @Schema(description = "Whether the undo takes it back; false when it stays.") boolean undone,
            @Schema(description = "For RENAMED, the name the document gets back.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable String name,
            @Schema(description = "For MOVED, the folder it goes back to as its path of names joined by /; empty for "
                    + "the top of the project.", nullable = true, example = "Act 1/Quests")
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable String folder,
            @Schema(description = "Why it stays: CHANGED_SINCE (someone else wrote to the created document), "
                    + "RENAMED_SINCE, MOVED_SINCE (someone else renamed or moved it after the agent), TRASH_EMPTIED "
                    + "(the trash keeps a deletion for a day), NAME_TAKEN (another entry of the folder has the old "
                    + "name), FOLDER_GONE (the old folder is gone), NOT_ALLOWED (the person may not do it there), "
                    + "REFUSED (the document is left alone as a whole); absent when undone.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable DocumentStep.Reason reason,
            @Schema(description = "Who changed the document since, for CHANGED_SINCE, RENAMED_SINCE and MOVED_SINCE.",
                    nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable WriterView by) {

        /**
         * Shows a step.
         *
         * @param step the step
         * @return the view
         */
        @NotNull
        public static StepView of(@NotNull final DocumentStep step) {
            return new StepView(step.kind(), step.undone(), step.name(), step.folder(), step.reason(),
                    step.by() == null ? null : WriterView.of(step.by()));
        }
    }

    /**
     * What an undo does in one document.
     *
     * @param document the document's id
     * @param project  the document's project, or {@code null} if it is gone
     * @param name     the document's name
     * @param undone   how many values, cells and objects it undoes
     * @param left     what it leaves
     * @param steps    what the agent did to the document as a whole and what the undo does with it
     * @param refused  why the document is left alone as a whole, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AgentRevertDocument", description = "What an undo does in one document.")
    public record DocumentView(
            @Schema(description = "The document's id.") @NotNull UUID document,
            @Schema(description = "The document's project.", nullable = true) @Nullable UUID project,
            @Schema(description = "The document's name.", example = "Items") @NotNull String name,
            @Schema(description = "How many values, cells and objects are undone.", example = "200") int undone,
            @Schema(description = "What is left because someone changed it since.") @NotNull List<LeftView> left,
            @Schema(description = "What the agent did to the document as a whole (created, deleted, renamed, "
                    + "moved) and what the undo does with it.") @NotNull List<StepView> steps,
            @Schema(description = "Why the document is left alone as a whole: the server or its module refused a "
                    + "change the undo planned in it, so nothing in it is undone and its steps stay; absent "
                    + "otherwise. The rest of the undo still runs.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable String refused) {

        /**
         * Converts one document's part of an undo.
         *
         * @param revert   the document's part
         * @param projects the project of each document
         * @return the view
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        public static DocumentView of(@NotNull final DocumentRevert revert, @NotNull final Map<UUID, UUID> projects) {
            return new DocumentView(revert.documentId(), projects.get(revert.documentId()), revert.name(),
                    revert.undone(), revert.left().stream().map(LeftView::of).toList(),
                    revert.steps().stream().map(StepView::of).toList(), revert.refused());
        }
    }

    /**
     * What an undo would do.
     *
     * @param token               the token to confirm it with
     * @param documents           what it does per document
     * @param undone              how many values, cells and objects it undoes in all
     * @param left                how many it leaves in all
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AgentRevertPreview", description = "What an undo of an agent's work would do.")
    public record PreviewView(
            @Schema(description = "The token to send when the person confirms; it works only for this person, this "
                    + "scope and exactly what the preview shows.") @NotNull String token,
            @Schema(description = "What the undo does per document.") @NotNull List<DocumentView> documents,
            @Schema(description = "How many values, cells and objects are undone in all.") int undone,
            @Schema(description = "How many are left in all.") int left) {

        /**
         * Converts a preview.
         *
         * @param preview  the preview
         * @param projects the project of each document
         * @return the view
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        public static PreviewView of(@NotNull final RevertPreview preview, @NotNull final Map<UUID, UUID> projects) {
            Objects.requireNonNull(projects, "projects");
            final List<DocumentView> documents = preview.documents().stream().map(revert ->
                    DocumentView.of(revert, projects)).toList();
            return new PreviewView(preview.token(), documents,
                    preview.documents().stream().mapToInt(DocumentRevert::undone).sum(),
                    preview.documents().stream().mapToInt(revert -> revert.left().size()).sum());
        }
    }

    /**
     * What an undo did.
     *
     * @param ran                 whether it ran
     * @param documents           what it did per document; empty if it did not run
     * @param fresh               the fresh preview when it did not run, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AgentRevertResult", description = "What an undo of an agent's work did.")
    public record ResultView(
            @Schema(description = "Whether the undo ran. false when anything it would undo or leave changed since "
                    + "the preview; nothing was stored then, and 'fresh' shows what it would do now.") boolean ran,
            @Schema(description = "What the undo did per document.") @NotNull List<DocumentView> documents,
            @Schema(description = "The fresh preview when the undo did not run.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable PreviewView fresh) {

        /**
         * Converts a result.
         *
         * @param result   the result
         * @param projects the project of each document
         * @return the view
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        public static ResultView of(@NotNull final RevertResult result, @NotNull final Map<UUID, UUID> projects) {
            return new ResultView(result.ran(), result.documents().stream().map(revert ->
                    DocumentView.of(revert, projects)).toList(),
                    result.fresh() == null ? null : PreviewView.of(result.fresh(), projects));
        }
    }
}
