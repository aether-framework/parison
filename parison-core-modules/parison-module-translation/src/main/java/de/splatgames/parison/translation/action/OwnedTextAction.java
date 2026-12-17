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

package de.splatgames.parison.translation.action;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionProvider;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.OwnedRows;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Translation's action {@link OwnedText#ACTION}: keeps the texts other modules own in translation tables.
 *
 * <p>Every request is checked whole before anything is written: a request that fails writes nothing, and its message
 * quotes each text the person typed, so no typed text is lost to a refusal. A request that changes nothing writes
 * nothing.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OwnedTextAction implements ActionProvider<OwnedText, OwnedTextResult> {

    /**
     * Creates the action.
     */
    public OwnedTextAction() {
        // Stateless.
    }

    /**
     * Runs one request.
     *
     * @param call the call
     * @return the rows of the request
     * @throws ActionFailure if the request cannot be done or the caller may not ask for it; nothing is written then
     */
    @NotNull
    @Override
    public OwnedTextResult run(@NotNull final ActionCall<OwnedText> call) throws ActionFailure {
        final OwnedText request = call.input();
        admit(call, request);
        final List<ProjectDocument<TranslationTable>> tables = call.documents().documents(TranslationModule.TABLE);
        return switch (request.operation()) {
            case ENSURE -> ensure(call, request, tables);
            case WRITE -> write(call, request, tables);
            case RETIRE -> mark(call, request, tables, true);
            case RESTORE -> mark(call, request, tables, false);
        };
    }

    /**
     * Refuses a caller that may not keep the texts of the owner it names.
     *
     * <p>The rows of an owner belong to the module that owns the owner document, and only that module keeps them: the
     * calling module must be the one the request names, the owner must be a document of that module the person can
     * see, and adding, retiring or restoring rows needs the right to change the owner. Writing a text that has a row
     * needs no more: the write rules of the table decide whether the person may change the row's source text.
     *
     * @param call    the call
     * @param request the request
     * @throws ActionFailure if the caller may not ask for the request
     */
    private static void admit(@NotNull final ActionCall<OwnedText> call, @NotNull final OwnedText request)
            throws ActionFailure {
        final String nothing = " Nothing was stored" + typed(request.slots()) + ".";
        final Optional<ModuleId> caller = call.callingModule();
        if (caller.isEmpty()) {
            throw new ActionFailure("Only the module that owns a document keeps its texts, from inside its own "
                    + "actions and tools." + nothing);
        }
        if (!caller.get().equals(request.moduleId())) {
            throw new ActionFailure("The module " + caller.get() + " may keep texts only for its own documents, "
                    + "not for those of " + request.module() + "." + nothing);
        }
        final Optional<DocumentRights> rights = call.rights(request.documentRef());
        if (rights.isEmpty() || !rights.get().module().equals(caller.get())) {
            throw new ActionFailure("There is no such document of " + caller.get() + " that you may read, so it "
                    + "has no texts to keep." + nothing);
        }
        if (request.operation() != OwnedText.Operation.WRITE && !rights.get().mayChange()) {
            throw new ActionFailure("You may read this document but not change it, so its texts stay as they "
                    + "are." + nothing);
        }
    }

    /**
     * Finds the rows of the slots or adds them.
     *
     * @param call    the call
     * @param request the request
     * @param tables  the project's tables
     * @return the rows
     * @throws ActionFailure if the module's table is being made by the same action
     */
    @NotNull
    private static OwnedTextResult ensure(@NotNull final ActionCall<OwnedText> call,
                                          @NotNull final OwnedText request,
                                          @NotNull final List<ProjectDocument<TranslationTable>> tables)
            throws ActionFailure {
        final Map<String, Row> held = held(request, tables);
        final List<Row> rows = new ArrayList<>();
        final List<OwnedText.Slot> missing = new ArrayList<>();
        for (final OwnedText.Slot slot : request.slots()) {
            final Row row = held.get(slot.name());
            if (row == null) {
                missing.add(slot);
            }
            rows.add(row);
        }
        if (missing.isEmpty()) {
            return result(request, rows);
        }
        return result(request, add(call, request, tables, rows, missing));
    }

    /**
     * Adds the missing rows of a request, to the table that holds the module's texts or to a new one, unless a table
     * the person does not see or one in the trash already has one of them.
     *
     * @param call    the call
     * @param request the request, with an owner key
     * @param tables  the project's tables
     * @param rows    the rows of the slots in order, {@code null} where missing
     * @param missing the slots without a row, in order
     * @return the rows, complete
     * @throws ActionFailure if the module's table is being made by the same action, or a row of the slots is in a table
     *                       outside {@code tables}
     */
    @NotNull
    private static List<Row> add(@NotNull final ActionCall<OwnedText> call,
                                 @NotNull final OwnedText request,
                                 @NotNull final List<ProjectDocument<TranslationTable>> tables,
                                 @NotNull final List<Row> rows,
                                 @NotNull final List<OwnedText.Slot> missing) throws ActionFailure {
        if (call.rights(request.documentRef()).filter(DocumentRights::mayChange).isEmpty()) {
            throw new ActionFailure("You may read this document but not change it, so it gets no new text. Nothing was "
                    + "stored" + typed(missing) + ".");
        }
        final ProjectDocument<TranslationTable> target = target(request, tables, rows);
        requireNoOther(call, request, missing);
        final Set<String> heldKeys = keysHeld(call);
        if (target == null) {
            if (pendingTable(call, request)) {
                throw new ActionFailure("The table for the texts of " + request.module() + " is still being "
                        + "made by this change; ask for every text of a document in one request. Nothing was "
                        + "stored" + typed(missing) + ".");
            }
            final TranslationTable empty = SlotLanguages.withLanguagesOf(tables.isEmpty()
                    ? TranslationTable.empty() : new TranslationTable(tables.getFirst().content().sourceLocale(),
                    tables.getFirst().content().locales(), List.of()), missing);
            final List<TranslationTable.Entry> added = newRows(request, tables, empty, missing, heldKeys);
            final TranslationTable table = empty.withEntries(added);
            final DocumentRef created = call.edits().createDocumentAs(TranslationModule.TABLE, null,
                    request.tableName().filter(name -> !name.isBlank()).orElse(request.module()),
                    TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, table)
                            .getOrThrow(IllegalStateException::new));
            return fill(rows, added, created.id(), table);
        }
        final List<TranslationTable.Entry> added = newRows(request, tables, target.content(), missing, heldKeys);
        final List<TranslationTable.Entry> entries = new ArrayList<>(target.content().entries());
        entries.addAll(added);
        final DocumentRef document = DocumentRef.of(target.id());
        for (final TranslationTable.Entry entry : added) {
            EntryChanges.add(call.edits(), document, entry);
        }
        return fill(rows, added, target.id(), target.content().withEntries(entries));
    }

    /**
     * Returns the key of every row of every table of the project as it is stored, also of tables the person does not
     * see and those in the trash, and of rows they do not see.
     *
     * <p>The keys are used only to pick a free one; nothing of them reaches the person.
     *
     * @param call the call
     * @return the keys
     */
    @NotNull
    private static Set<String> keysHeld(@NotNull final ActionCall<OwnedText> call) {
        final Set<String> keys = new HashSet<>();
        call.elsewhere(TranslationModule.TABLE, table -> {
            table.entries().forEach(entry -> keys.add(entry.key()));
            return false;
        });
        return keys;
    }

    /**
     * Refuses to add rows whose slots already have one in a table the person does not see or in one that is in the
     * trash: the slot would have two texts as soon as both tables are there.
     *
     * <p>A person who may not read the table learns only whom to ask, never that there is one.
     *
     * @param call    the call
     * @param request the request
     * @param missing the slots without a row in the tables the person reads
     * @throws ActionFailure if there is such a row; it quotes every text of the request
     */
    private static void requireNoOther(@NotNull final ActionCall<OwnedText> call,
                                       @NotNull final OwnedText request,
                                       @NotNull final List<OwnedText.Slot> missing) throws ActionFailure {
        final Set<OwnerRef> slots = new HashSet<>();
        missing.forEach(slot -> slots.add(request.owner(slot.name())));
        final HeldElsewhere held = call.elsewhere(TranslationModule.TABLE, table -> table.entries().stream()
                .flatMap(entry -> entry.owner().stream()).anyMatch(owner -> slots.contains(owner.ref())));
        final String typed = typed(request.slots());
        switch (held) {
            case NOWHERE -> {
                // The slots have no row yet, so this request may add them.
            }
            case HIDDEN -> throw new ActionFailure("You cannot write this text here, so nothing was stored" + typed
                    + ". Ask someone who administers this project to write it for you or to let you work on its "
                    + "translations.");
            case TRASHED -> throw new ActionFailure("The translation table with this text was deleted, so nothing was "
                    + "stored" + typed + ". Whoever deleted it, or someone who administers this project, can restore "
                    + "it within a day of the deletion; then type the text again.");
            case SEEN -> throw new ActionFailure("Someone changed the translations at the same moment, so nothing was "
                    + "stored" + typed + ". Save once more.");
        }
    }

    /**
     * Returns a new row for each slot, with the translations of the string its text was pasted from.
     *
     * @param request the request, with an owner key
     * @param tables  the project's tables
     * @param table   the table the rows go into, as it is without them
     * @param missing the slots
     * @param heldKeys the keys of every row of every table of the project that the person may not see or that is in
     *                 the trash as well; a new key avoids them, so it stays free when the table comes back or the
     *                 person is allowed to see it
     * @return the rows in the order of the slots, their keys free in the table and among each other
     */
    @NotNull
    private static List<TranslationTable.Entry> newRows(@NotNull final OwnedText request,
                                                        @NotNull final List<ProjectDocument<TranslationTable>> tables,
                                                        @NotNull final TranslationTable table,
                                                        @NotNull final List<OwnedText.Slot> missing,
                                                        @NotNull final Set<String> heldKeys) {
        final Set<String> taken = new HashSet<>(heldKeys);
        table.entries().forEach(entry -> taken.add(entry.key()));
        final List<TranslationTable.Entry> added = new ArrayList<>();
        for (final OwnedText.Slot slot : missing) {
            final String key = OwnedRows.uniqueKey(taken, request.ownerKey().orElseThrow(), slot.name());
            taken.add(key);
            final TranslationTable.Entry row = PastedTexts.into(table, OwnedRows.newRow(table,
                    request.owner(slot.name()), key, SlotLanguages.source(table, slot)), slot.copy(), tables);
            added.add(SlotLanguages.translated(table, row, slot));
        }
        return added;
    }

    /**
     * Writes the source texts of the slots.
     *
     * <p>With an owner key, a row that is missing is added and one that is set aside is filled, and the rows are
     * brought in step with the document when the change is stored, so a person's text is stored whatever became of
     * its line meanwhile. An agent reads the rows themselves, so for an agent a missing row holds no text and a slot's
     * base is compared with the empty text: an agent that read a text there, which is gone since, is told and nothing
     * is stored.
     *
     * @param call    the call
     * @param request the request
     * @param tables  the project's tables
     * @return the rows
     * @throws ActionFailure if a row holds another text than the person saw, a slot an agent read a text in has no
     *                       row any more, or, without an owner key, if a slot has no row or its row is set aside
     */
    @NotNull
    private static OwnedTextResult write(@NotNull final ActionCall<OwnedText> call,
                                         @NotNull final OwnedText request,
                                         @NotNull final List<ProjectDocument<TranslationTable>> tables)
            throws ActionFailure {
        final boolean follows = request.ownerKey().isPresent();
        // An agent's base is the row's text as it read it; a person's editor may show a text whose row is gone.
        final boolean agent = call.caller().agent() != null;
        final Map<String, Row> held = held(request, tables);
        final List<Row> before = new ArrayList<>();
        final List<Row> after = new ArrayList<>();
        final List<OwnedText.Slot> missing = new ArrayList<>();
        for (final OwnedText.Slot slot : request.slots()) {
            final String typed = slot.text().orElseThrow();
            final Row row = held.get(slot.name());
            if (row == null && follows) {
                if (agent && !typed.isEmpty() && slot.base().filter(base -> !base.isEmpty()).isPresent()) {
                    throw new ActionFailure(changedMeanwhile(slot.base().get(), "")
                            + " while you were typing, so yours was not stored. Your text: \"" + typed + "\"");
                }
                if (!typed.isEmpty()) {
                    missing.add(slot);
                    before.add(null);
                    after.add(null);
                }
                continue;
            }
            if (row == null) {
                throw new ActionFailure("This text has no row in Translation yet, so it was not stored. Your "
                        + "text: \"" + typed + "\"");
            }
            if (!follows && row.entry().owner().orElseThrow().retired()) {
                throw new ActionFailure("This text is set aside with its document, so it was not stored; "
                        + "restore the document first. Your text: \"" + typed + "\"");
            }
            final TranslationTable table = row.table().content();
            final String source = SlotLanguages.source(table, slot).orElse(typed);
            final String current = OwnedRows.source(table, row.entry());
            if (slot.base().isPresent() && !slot.base().get().equals(current) && !current.equals(source)) {
                throw new ActionFailure(changedMeanwhile(slot.base().get(), current)
                        + " while you were typing, so yours was not stored. Your text: \"" + source + "\"");
            }
            final TranslationTable.Entry written = PastedTexts.into(table,
                    OwnedRows.withSource(table, row.entry(), source), slot.copy(), tables);
            final TranslationTable.Entry translated = SlotLanguages.translated(table, written, slot);
            if (!translated.equals(written) && call.rights(DocumentRef.of(row.table().id()))
                    .filter(DocumentRights::mayChange).isEmpty()) {
                throw new ActionFailure("Only someone who may change the translations writes this text in other "
                        + "languages, so it was not stored. Your text: \"" + source + "\"");
            }
            before.add(row);
            after.add(new Row(row.table(), translated, slot.name()));
        }
        for (int i = 0; i < before.size(); i++) {
            if (before.get(i) != null && !before.get(i).entry().equals(after.get(i).entry())) {
                EntryChanges.record(call.edits(), DocumentRef.of(before.get(i).table().id()),
                        before.get(i).entry(), after.get(i).entry());
            }
        }
        final List<Row> written = missing.isEmpty() ? after : add(call, request, tables, after, missing);
        if (follows) {
            call.edits().follow(request.documentRef());
        }
        return result(request, written);
    }

    /**
     * Retires or restores every row of the document, which sets and takes away the reason that it is in the trash.
     *
     * @param call    the call
     * @param request the request
     * @param tables  the project's tables
     * @param retired whether the rows are to be retired
     * @return the rows
     */
    @NotNull
    private static OwnedTextResult mark(@NotNull final ActionCall<OwnedText> call,
                                        @NotNull final OwnedText request,
                                        @NotNull final List<ProjectDocument<TranslationTable>> tables,
                                        final boolean retired) {
        final List<OwnedTextResult.OwnedString> strings = new ArrayList<>();
        for (final ProjectDocument<TranslationTable> table : tables) {
            for (final TranslationTable.Entry entry : table.content().entries()) {
                final Optional<TranslationTable.Owner> owner = entry.owner();
                if (owner.isEmpty() || !owner.get().ref().document().equals(request.documentRef())
                        || !owner.get().ref().module().equals(request.moduleId())) {
                    continue;
                }
                final TranslationTable.Entry marked = OwnedRows.withAside(entry, AsideReason.OWNER_TRASHED,
                        retired);
                if (!marked.equals(entry)) {
                    EntryChanges.record(call.edits(), DocumentRef.of(table.id()), entry, marked);
                }
                strings.add(string(new Row(table, marked, owner.get().ref().slot())));
            }
        }
        return new OwnedTextResult(strings);
    }

    /**
     * Returns the table new rows of the request go into.
     *
     * @param request the request
     * @param tables  the project's tables
     * @param rows    the rows the request's slots already have, {@code null} where missing
     * @return the table of a row of the document, else the first table holding rows of the module, else {@code null}
     */
    @Nullable
    private static ProjectDocument<TranslationTable> target(@NotNull final OwnedText request,
                                                            @NotNull final List<ProjectDocument<TranslationTable>>
                                                                    tables,
                                                            @NotNull final List<Row> rows) {
        for (final Row row : rows) {
            if (row != null) {
                return row.table();
            }
        }
        return tables.stream().filter(table -> OwnedRows.holdsRowsOf(table.content(), request.moduleId()))
                .findFirst().orElse(null);
    }

    /**
     * Tells whether an earlier request of the same action makes a table for the module's texts.
     *
     * @param call    the call
     * @param request the request
     * @return {@code true} if the edits of the call create such a table
     */
    private static boolean pendingTable(@NotNull final ActionCall<OwnedText> call, @NotNull final OwnedText request) {
        for (final Edit edit : call.edits().edits()) {
            if (edit instanceof final Edit.DocumentEdit document && document.action() == Edit.DocumentAction.CREATE
                    && TranslationModule.TABLE.equals(document.type()) && document.content() != null) {
                final Optional<TranslationTable> table = TranslationTable.CODEC
                        .parse(JsonNodeOps.INSTANCE, document.content()).result();
                if (table.isPresent() && OwnedRows.holdsRowsOf(table.get(), request.moduleId())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns the rows the document of a request has.
     *
     * @param request the request
     * @param tables  the project's tables
     * @return the rows by their slot, the first one where two tables hold the same slot
     */
    @NotNull
    private static Map<String, Row> held(@NotNull final OwnedText request,
                                         @NotNull final List<ProjectDocument<TranslationTable>> tables) {
        final Map<String, Row> held = new HashMap<>();
        for (final ProjectDocument<TranslationTable> table : tables) {
            for (final TranslationTable.Entry entry : table.content().entries()) {
                entry.owner().map(TranslationTable.Owner::ref)
                        .filter(owner -> owner.equals(request.owner(owner.slot())))
                        .ifPresent(owner -> held.putIfAbsent(owner.slot(), new Row(table, entry, owner.slot())));
            }
        }
        return held;
    }

    /**
     * Fills the missing rows with the added ones, in order.
     *
     * @param rows    the rows, {@code null} where missing
     * @param added   the added rows, one per missing row
     * @param table   the id of the table the rows were added to
     * @param content the table with the added rows
     * @return the rows as references
     */
    @NotNull
    private static List<Row> fill(@NotNull final List<Row> rows,
                                  @NotNull final List<TranslationTable.Entry> added,
                                  @NotNull final String table,
                                  @NotNull final TranslationTable content) {
        final List<Row> result = new ArrayList<>();
        int next = 0;
        for (final Row row : rows) {
            if (row != null) {
                result.add(row);
            } else {
                final TranslationTable.Entry entry = added.get(next++);
                result.add(new Row(new ProjectDocument<>(TranslationModule.TABLE, table, table, content), entry,
                        entry.owner().orElseThrow().ref().slot()));
            }
        }
        return result;
    }

    /**
     * Returns the answer for rows.
     *
     * @param request the request
     * @param rows    the rows
     * @return the answer
     */
    @NotNull
    private static OwnedTextResult result(@NotNull final OwnedText request, @NotNull final List<Row> rows) {
        Objects.requireNonNull(request, "request");
        return new OwnedTextResult(rows.stream().map(OwnedTextAction::string).toList());
    }

    /**
     * Returns the answer for one row.
     *
     * @param row the row
     * @return the answer
     */
    @NotNull
    private static OwnedTextResult.OwnedString string(@NotNull final Row row) {
        final TranslationTable.Text source = row.entry().texts().get(row.table().content().sourceLocale());
        return new OwnedTextResult.OwnedString(row.slot(), StringRef.of(row.table().id(), row.entry().id()),
                row.entry().key(), source == null ? "" : source.text(),
                row.entry().owner().map(TranslationTable.Owner::aside).orElse(Set.of()));
    }

    /**
     * Says what somebody else did to a text, in the words of the text itself: the person knows a line by what it says,
     * not by the name of its slot.
     *
     * @param before the text the person saw before typing
     * @param now    the text that is stored
     * @return the start of a sentence
     */
    @NotNull
    private static String changedMeanwhile(@NotNull final String before, @NotNull final String now) {
        if (before.isEmpty()) {
            return "Someone wrote \"" + now + "\" here";
        }
        return now.isEmpty() ? "Someone cleared \"" + before + "\"" : "Someone changed \"" + before + "\" to \""
                + now + "\"";
    }

    /**
     * Quotes the texts the person typed for slots.
     *
     * @param slots the slots
     * @return {@code "; your texts: ..."} or an empty text if none was typed
     */
    @NotNull
    private static String typed(@NotNull final List<OwnedText.Slot> slots) {
        final List<String> texts = slots.stream().filter(slot -> slot.text().isPresent())
                .map(slot -> "\"" + slot.text().orElseThrow() + "\"").toList();
        return texts.isEmpty() ? "" : "; your texts: " + String.join(", ", texts);
    }

    /**
     * A row of an owner with its table.
     *
     * @param table the table
     * @param entry the row
     * @param slot  the owner's slot
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(@NotNull ProjectDocument<TranslationTable> table,
                       @NotNull TranslationTable.Entry entry,
                       @NotNull String slot) {
    }
}
