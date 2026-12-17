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

package de.splatgames.parison.translation.table.owned;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.document.write.OwnerChange;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The rules of rows another module owns.
 *
 * <p>A row with an {@linkplain TranslationTable.Entry#owner() owner} is the text of a slot of another module's
 * document, such as a character's name. Its key is made once and never changed, since games look the text up by it;
 * its owner is set once; and it is never removed, since removing it would lose its translations: the row of a deleted
 * line or a trashed document is {@linkplain TranslationTable.Owner#aside() set aside} instead. Only Translation adds
 * such rows and sets them aside; {@link #refusal} says what any other write may not do. A row whose document is gone
 * for good is left over: it stays aside until a person deletes it or keeps it as a string of the table's own.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OwnedRows {

    /**
     * Whether a person sees an owned row only if they may read its owner: {@code true}, so a character no one may see
     * does not show through its name in a translation table. {@link #visible} applies it.
     */
    public static final boolean ROWS_FOLLOW_OWNER_VISIBILITY = true;

    /**
     * The key of a row whose owner key has no character a key may hold.
     */
    static final String FALLBACK_KEY = "owned";

    /**
     * The room a key keeps for the suffix that makes it unique, such as {@code _12}.
     */
    private static final int SUFFIX_ROOM = 8;

    /**
     * Not instantiable.
     */
    private OwnedRows() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the row of an owner in a table.
     *
     * @param table the table
     * @param owner the owner
     * @return the first row of the owner, or empty if the table has none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Optional<TranslationTable.Entry> find(@NotNull final TranslationTable table,
                                                        @NotNull final OwnerRef owner) {
        Objects.requireNonNull(owner, "owner");
        return table.entries().stream()
                .filter(entry -> entry.owner().map(TranslationTable.Owner::ref).filter(owner::equals).isPresent())
                .findFirst();
    }

    /**
     * Tells whether a table holds a row of a module.
     *
     * @param table  the table
     * @param module the owner module
     * @return {@code true} if a row of the table is owned by a document of the module
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean holdsRowsOf(@NotNull final TranslationTable table, @NotNull final ModuleId module) {
        Objects.requireNonNull(module, "module");
        return table.entries().stream()
                .anyMatch(entry -> entry.owner().filter(owner -> owner.ref().module().equals(module)).isPresent());
    }

    /**
     * Returns the key of a new row as {@link #uniqueKey(Set, String, String)} does, for a single row.
     *
     * @param table    the table the row goes into
     * @param ownerKey the owner's key
     * @param slot     the slot
     * @return a valid key no row of the table has
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String uniqueKey(@NotNull final TranslationTable table,
                                   @NotNull final String ownerKey,
                                   @NotNull final String slot) {
        final Set<String> taken = new HashSet<>();
        table.entries().forEach(entry -> taken.add(entry.key()));
        return uniqueKey(taken, ownerKey, slot);
    }

    /**
     * Returns the key of a new row: {@code <owner key>.<slot>}, with the characters a key may not hold replaced by
     * {@code _}, made unique in the table by a suffix {@code _2}, {@code _3} and so on.
     *
     * <p>Every row counts, retired ones too, so a key once given is never given again.
     *
     * @param taken    the keys of the table's rows, and of those about to be added to it
     * @param ownerKey the owner's key
     * @param slot     the slot
     * @return a valid key that is not taken
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String uniqueKey(@NotNull final Set<String> taken,
                                   @NotNull final String ownerKey,
                                   @NotNull final String slot) {
        Objects.requireNonNull(taken, "taken");
        final String wanted = sanitized(Objects.requireNonNull(ownerKey, "ownerKey")) + "."
                + sanitized(Objects.requireNonNull(slot, "slot"));
        final String base = wanted.length() > TranslationTable.MAX_KEY_LENGTH - SUFFIX_ROOM
                ? wanted.substring(0, TranslationTable.MAX_KEY_LENGTH - SUFFIX_ROOM) : wanted;
        String key = base;
        int suffix = 2;
        while (taken.contains(key)) {
            key = base + "_" + suffix;
            suffix++;
        }
        return key;
    }

    /**
     * Returns a new row of an owner.
     *
     * @param table the table the row goes into
     * @param owner the owner
     * @param key   the key, unique in the table
     * @param text  the source text, or empty for none
     * @return the row, with a fresh id
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a valid key
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static TranslationTable.Entry newRow(@NotNull final TranslationTable table,
                                                @NotNull final OwnerRef owner,
                                                @NotNull final String key,
                                                @NotNull final Optional<String> text) {
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>();
        text.filter(given -> !given.isEmpty())
                .ifPresent(given -> texts.put(table.sourceLocale(), TranslationTable.Text.of(given)));
        return new TranslationTable.Entry(StableIds.next(), key, texts, Optional.empty(), Optional.empty(),
                OptionalInt.empty(), Map.of(), Map.of(), List.of(),
                Optional.of(new TranslationTable.Owner(owner)));
    }

    /**
     * Returns the source text of a row.
     *
     * @param table the table of the row
     * @param entry the row
     * @return the source text, empty if it has none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String source(@NotNull final TranslationTable table, @NotNull final TranslationTable.Entry entry) {
        final TranslationTable.Text text = entry.texts().get(table.sourceLocale());
        return text == null ? "" : text.text();
    }

    /**
     * Returns a row with another source text, as a person's edit of the source text leaves it.
     *
     * <p>A translation without a known basis is taken as written from the old source text, and the old source text is
     * kept as an earlier source text, so a translation is never lost and always shows what it was written from. An
     * empty text removes the source text.
     *
     * @param table the table of the row
     * @param entry the row
     * @param text  the new source text
     * @return the row with the new source text, or {@code entry} itself if the text is the same
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static TranslationTable.Entry withSource(@NotNull final TranslationTable table,
                                                    @NotNull final TranslationTable.Entry entry,
                                                    @NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final String locale = table.sourceLocale();
        final String old = source(table, entry);
        if (old.equals(text)) {
            return entry;
        }
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>();
        final Map<String, String> earlier = new LinkedHashMap<>(entry.earlierSources());
        final String oldHash = old.isEmpty() ? null : TextHash.of(old);
        boolean oldNeeded = false;
        for (final Map.Entry<String, TranslationTable.Text> each : entry.texts().entrySet()) {
            final TranslationTable.Text current = each.getValue();
            if (each.getKey().equals(locale)) {
                texts.put(locale, current.edited(text, Optional.empty(), false));
                continue;
            }
            if (oldHash != null && current.basis().isEmpty()) {
                texts.put(each.getKey(), new TranslationTable.Text(current.text(), Optional.of(oldHash),
                        current.draft(), current.approved(), current.dismissed(), current.returned(),
                        current.unknownFields()));
                oldNeeded = true;
            } else {
                texts.put(each.getKey(), current);
                oldNeeded |= oldHash != null && current.basis().filter(oldHash::equals).isPresent();
            }
        }
        if (!texts.containsKey(locale)) {
            texts.put(locale, TranslationTable.Text.of(text));
        }
        if (oldNeeded) {
            earlier.putIfAbsent(oldHash, old);
        }
        return entry.withTexts(texts).withEarlierSources(earlier);
    }

    /**
     * Returns a row with one reason for being set aside, or with that reason taken away; other reasons stay.
     *
     * @param entry  an owned row
     * @param reason the reason
     * @param given  whether the row has the reason
     * @return the row, or {@code entry} itself if it already is so
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the row has no owner
     */
    @NotNull
    public static TranslationTable.Entry withAside(@NotNull final TranslationTable.Entry entry,
                                                   @NotNull final AsideReason reason,
                                                   final boolean given) {
        final TranslationTable.Owner owner = entry.owner().orElseThrow(() -> new IllegalArgumentException(
                "The row " + entry.key() + " has no owner"));
        final TranslationTable.Owner changed = owner.with(reason, given);
        return changed.equals(owner) ? entry : entry.withOwner(Optional.of(changed));
    }

    /**
     * Tells whether the document of a row is gone for good, so the row is left over.
     *
     * @param entry the row
     * @return {@code true} for a row with the reason {@link AsideReason#OWNER_REMOVED}
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    public static boolean isLeftOver(@NotNull final TranslationTable.Entry entry) {
        return entry.owner().filter(owner -> owner.aside().contains(AsideReason.OWNER_REMOVED)).isPresent();
    }

    /**
     * Follows the owners of a table's rows through the trash and out of the project, as the platform tells.
     *
     * <p>A row of a trashed owner is set aside for that reason, and a row of a restored owner loses the reason, but no
     * other: a line deleted before stays deleted. A row of an owner that is gone for good is set aside for good: it
     * keeps its key, its texts and its translations, and a person may keep it or delete it. Rows of other owners are
     * kept as they are.
     *
     * @param table  the stored table
     * @param change the documents that changed their lives, and how
     * @return the table with its rows following, or {@code table} itself if no row belongs to the changed documents
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static TranslationTable follow(@NotNull final TranslationTable table, @NotNull final OwnerChange change) {
        Objects.requireNonNull(change, "change");
        boolean changed = false;
        final List<TranslationTable.Entry> entries = new ArrayList<>(table.entries().size());
        for (final TranslationTable.Entry entry : table.entries()) {
            final Optional<TranslationTable.Owner> owner = entry.owner();
            if (owner.isEmpty() || !change.concerns(owner.get().ref().document())) {
                entries.add(entry);
                continue;
            }
            final TranslationTable.Entry followed = switch (change.fate()) {
                case TRASHED -> withAside(entry, AsideReason.OWNER_TRASHED, true);
                case RESTORED -> withAside(entry, AsideReason.OWNER_TRASHED, false);
                case REMOVED -> withAside(entry, AsideReason.OWNER_REMOVED, true);
            };
            changed |= !followed.equals(entry);
            entries.add(followed);
        }
        return changed ? table.withEntries(entries) : table;
    }

    /**
     * Says why a write of a table breaks the rules of owned rows, or nothing if it does not.
     *
     * <p>No write changes the key or the owner of an owned row, none removes one, and none adds a second row for a text
     * that has one. A write other than Translation's action for owned texts also does not make a row owned, does not
     * add an owned row, does not set one aside or bring it back, and does not change its context. Every other change,
     * such as of a text, the note or the review state, is allowed. A row that is {@linkplain #isLeftOver left over}
     * may be deleted, and kept by taking its owner away.
     *
     * @param before          the table before the write
     * @param after           the table after the write
     * @param ownedTextAction whether the write is Translation's action for owned texts
     * @return the sentence to show the person, or {@code null} if the write keeps the rules
     * @throws NullPointerException if {@code before} or {@code after} is {@code null}
     */
    @Nullable
    public static String refusal(@NotNull final TranslationTable before,
                                 @NotNull final TranslationTable after,
                                 final boolean ownedTextAction) {
        final Map<String, TranslationTable.Entry> afterById = new HashMap<>();
        for (final TranslationTable.Entry entry : after.entries()) {
            afterById.put(entry.id(), entry);
        }
        final Map<String, TranslationTable.Entry> beforeById = new HashMap<>();
        for (final TranslationTable.Entry entry : before.entries()) {
            beforeById.put(entry.id(), entry);
            if (entry.owner().isEmpty()) {
                continue;
            }
            final OwnerRef owner = entry.owner().orElseThrow().ref();
            final TranslationTable.Entry kept = afterById.get(entry.id());
            if (isLeftOver(entry) && (kept == null || kept.owner().isEmpty())) {
                continue;
            }
            if (kept == null) {
                return "The string " + entry.key() + " is a text of a document of "
                        + owner.module().value() + "; it is removed only with that document, so its translations are "
                        + "kept. Nothing was changed.";
            }
            if (!kept.key().equals(entry.key())) {
                return "The key " + entry.key() + " belongs to a text of a document of "
                        + owner.module().value() + ", and games already look the text up by it; it cannot become "
                        + kept.key() + ". Nothing was changed.";
            }
            if (kept.owner().isEmpty() || !kept.owner().orElseThrow().ref().equals(owner)) {
                return "The string " + entry.key() + " belongs to a document of "
                        + owner.module().value() + "; who owns it cannot change. Nothing was changed.";
            }
            if (!ownedTextAction && !kept.owner().equals(entry.owner())) {
                return "The string " + entry.key() + " is set aside and comes back together with its "
                        + "text in the document of " + owner.module().value() + ". Nothing was changed.";
            }
            if (!ownedTextAction && !kept.context().equals(entry.context())) {
                return "What the string " + entry.key() + " says about its place comes from its document in "
                        + owner.module().value() + "; write what translators should know into the note. Nothing was "
                        + "changed.";
            }
        }
        if (ownedTextAction) {
            return twice(before, after, beforeById);
        }
        for (final TranslationTable.Entry entry : after.entries()) {
            if (entry.owner().isEmpty()) {
                continue;
            }
            final TranslationTable.Entry earlier = beforeById.get(entry.id());
            if (earlier == null || earlier.owner().isEmpty()) {
                return "The string " + entry.key() + " names an owner in " + entry.owner().orElseThrow().ref()
                        .module().value() + "; only that module makes strings of its own. Nothing was changed.";
            }
        }
        return null;
    }

    /**
     * Says why a write adds a second row for a text that has one, as two people do who write a new line at the same
     * moment.
     *
     * @param before     the table before the write
     * @param after      the table after the write
     * @param beforeById the rows before the write by id
     * @return the sentence with both texts, or {@code null} if no added row is a second one
     */
    @Nullable
    private static String twice(@NotNull final TranslationTable before,
                                @NotNull final TranslationTable after,
                                @NotNull final Map<String, TranslationTable.Entry> beforeById) {
        final List<TranslationTable.Entry> added = after.entries().stream()
                .filter(entry -> entry.owner().isPresent() && !beforeById.containsKey(entry.id())).toList();
        if (added.isEmpty()) {
            return null;
        }
        final Map<OwnerRef, TranslationTable.Entry> held = new HashMap<>();
        for (final TranslationTable.Entry entry : before.entries()) {
            entry.owner().ifPresent(owner -> held.putIfAbsent(owner.ref(), entry));
        }
        for (final TranslationTable.Entry entry : added) {
            final OwnerRef owner = entry.owner().orElseThrow().ref();
            final TranslationTable.Entry first = held.putIfAbsent(owner, entry);
            if (first != null) {
                return "Someone wrote \"" + source(before, first) + "\" here at the same moment,"
                        + " so yours was not stored. Your text: \"" + source(after, entry) + "\"";
            }
        }
        return null;
    }

    /**
     * Returns why a stored write breaks the rules of owned rows, judged by the module that made it.
     *
     * <p>This is the guard of the table type: the platform asks it before every change of a stored table, whoever
     * makes it. Only a change made by Translation itself, its action for owned texts or one of its tools, may retire,
     * restore or add owned rows.
     *
     * @param before the table as it is stored
     * @param after  the table as it would be stored
     * @param source who made the change
     * @return the sentence to show the person, or {@code null} if the write keeps the rules
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static String refusal(@NotNull final TranslationTable before,
                                 @NotNull final TranslationTable after,
                                 @NotNull final EditSource source) {
        return refusal(before, after, source.is(TranslationApi.ID));
    }

    /**
     * Returns why a change or the creation of a table breaks the rules of owned rows.
     *
     * <p>A module's texts stay in one table. When two people write the first texts of a module at the same moment, both
     * are about to make that table; the second creation is refused here with the texts it carried, and the same request
     * asked again finds the first table and adds its rows there.
     *
     * @param edit the change
     * @return the sentence to show the person, or {@code null} if the change keeps the rules
     * @throws NullPointerException if {@code edit} is {@code null}
     */
    @Nullable
    public static String refusal(@NotNull final GuardedEdit<TranslationTable> edit) {
        final String refusal = refusal(edit.before(), edit.after(), edit.source());
        if (refusal != null || !edit.creation()) {
            return refusal;
        }
        final Set<ModuleId> modules = new LinkedHashSet<>();
        edit.after().entries().forEach(entry -> entry.owner().ifPresent(owner -> modules.add(owner.ref().module())));
        if (modules.isEmpty()) {
            return null;
        }
        for (final ProjectDocument<TranslationTable> table : edit.documents().documents(TranslationModule.TABLE)) {
            if (modules.stream().anyMatch(module -> holdsRowsOf(table.content(), module))) {
                return "Someone wrote the first text at the same moment, and the table \"" + table.name() + "\" now "
                        + "holds such texts, so yours was not stored yet; save it again. Your text: "
                        + String.join(", ", edit.after().entries().stream()
                        .map(entry -> "\"" + source(edit.after(), entry) + "\"").toList());
            }
        }
        return null;
    }

    /**
     * Returns the document whose rights let a writer add a row with all it holds: the row's owner.
     *
     * <p>Only Translation's own action adds such rows, which {@link #refusal(GuardedEdit)} makes sure of, so nobody
     * brings a row of their own making into a table by naming an owner.
     *
     * @param table   the table as it is written
     * @param element the place of the added element
     * @return the owner document, or empty for a row without an owner and for anything that is no row
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Optional<DocumentRef> addedBy(@NotNull final TranslationTable table,
                                                @NotNull final DocumentPath element) {
        final List<DocumentPath.Segment> segments = element.segments();
        if (segments.size() != 2 || !segments.get(0).equals(new DocumentPath.Segment("entries", false))
                || !segments.get(1).element()) {
            return Optional.empty();
        }
        return table.row(segments.get(1).name()).filter(entry -> !isLeftOver(entry))
                .flatMap(TranslationTable.Entry::owner).map(owner -> owner.ref().document());
    }

    /**
     * Returns the document whose rights govern a write at a place of a table, when they do instead of the table's.
     *
     * <p>Whoever may change an owner may write the source text and the note of its row, without rights on the table:
     * they are part of the owner as its editor shows it. Every other place of an owned row, such as a translation, is
     * governed by the table, as in any other row, and so is a row that is {@linkplain #isLeftOver left over}.
     *
     * @param table the table as it is written
     * @param place the place a write changes
     * @return the owner document whose rights govern the place, or empty if the table's do
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Optional<DocumentRef> governedBy(@NotNull final TranslationTable table,
                                                   @NotNull final DocumentPath place) {
        final List<DocumentPath.Segment> segments = place.segments();
        if (segments.size() < 3 || !segments.get(0).equals(new DocumentPath.Segment("entries", false))
                || !segments.get(1).element()) {
            return Optional.empty();
        }
        final String id = segments.get(1).name();
        final Optional<TranslationTable.Entry> entry = table.row(id);
        if (entry.isEmpty() || entry.get().owner().isEmpty() || isLeftOver(entry.get())) {
            return Optional.empty();
        }
        final DocumentPath source = DocumentPath.ROOT.property("entries").element(id).property("texts")
                .property(table.sourceLocale());
        final DocumentPath note = DocumentPath.ROOT.property("entries").element(id).property("note");
        if (place.isWithin(source) || place.isWithin(note)) {
            return Optional.of(entry.get().owner().orElseThrow().ref().document());
        }
        return Optional.empty();
    }

    /**
     * Tells whether a person sees a row, by {@link #ROWS_FOLLOW_OWNER_VISIBILITY}.
     *
     * @param entry   the row
     * @param mayRead whether the person may read a document
     * @return {@code true} for a row of the table's own and for an owned row whose owner the person may read; of an
     *         owner that is gone, {@code mayRead} admits only people who administer the project, who can clear the row
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean visible(@NotNull final TranslationTable.Entry entry,
                                  @NotNull final Predicate<DocumentRef> mayRead) {
        Objects.requireNonNull(mayRead, "mayRead");
        if (!ROWS_FOLLOW_OWNER_VISIBILITY || entry.owner().isEmpty()) {
            return true;
        }
        return mayRead.test(entry.owner().orElseThrow().ref().document());
    }

    /**
     * Replaces the characters a key may not hold.
     *
     * @param text the text
     * @return the text with every character a key may not hold replaced by {@code _}, or {@link #FALLBACK_KEY} if
     *         nothing is left
     */
    @NotNull
    private static String sanitized(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        text.codePoints().forEach(c -> result.append(c < 128 && TranslationTable.isValidKey(Character.toString(c))
                ? (char) c : '_'));
        final String stripped = result.toString();
        return stripped.isBlank() ? FALLBACK_KEY : stripped;
    }
}
