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

package de.splatgames.parison.server.content.document.write.ledger;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.document.write.RowVisibility;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.work.ProgressFacet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A module with people and a ledger whose rows may belong to a person.
 *
 * <p>A row with an owner follows the owner's visibility, its text is governed by the owner, and only this module may
 * remove it or give it another owner.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LedgerModule implements ParisonModule {

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.ledger");

    /**
     * A person.
     */
    @NotNull
    public static final DocumentType<Person> PEOPLE = DocumentType.of(ID, "person", Person.class);

    /**
     * A ledger.
     */
    @NotNull
    public static final DocumentType<Ledger> LEDGERS = DocumentType.of(ID, "ledger", Ledger.class);

    /**
     * The guard's sentence.
     */
    @NotNull
    public static final String REFUSAL = "A person's row stays with its person. Nothing was changed.";

    /**
     * The sentence of the people's guard, which reads the other people.
     */
    @NotNull
    public static final String NAME_TAKEN = "Another person you see has this name. Nothing was changed.";

    /**
     * Creates the module.
     */
    public LedgerModule() {
        // Nothing to initialize.
    }

    /**
     * Defines the module.
     *
     * @param module the module specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Ledger");
        module.document(PEOPLE).data(new DataVersion(1), new Data()).initial(() -> new Person(""))
                .guard(LedgerModule::nameTaken);
        module.document(LEDGERS).data(new DataVersion(1), new Data()).initial(() -> new Ledger(List.of()))
                .guard(LedgerModule::refusal).writesGovernedBy(LedgerModule::governedBy)
                .rowsVisible(new Visibility())
                .progress(ledger -> List.of(ProgressFacet.of("written", (int) ledger.rows().stream()
                        .filter(row -> !row.text().isEmpty()).count(), ledger.rows().size())));
    }

    /**
     * Refuses renaming a person to the name of another person the writer sees.
     *
     * @param edit the change, with the people the writer sees
     * @return the refusal, or {@code null}
     */
    @Nullable
    public static String nameTaken(@NotNull final GuardedEdit<Person> edit) {
        if (edit.after().name().equals(edit.before().name())) {
            return null;
        }
        return edit.documents().documents(PEOPLE).stream()
                .anyMatch(other -> !other.id().equals(edit.document().id())
                        && other.content().name().equals(edit.after().name())) ? NAME_TAKEN : null;
    }

    /**
     * Refuses a change that removes an owned row or gives it another owner, unless this module makes it.
     *
     * @param before the stored ledger
     * @param after  the ledger to store
     * @param source who makes the change
     * @return the refusal, or {@code null}
     */
    @Nullable
    public static String refusal(@NotNull final Ledger before,
                                 @NotNull final Ledger after,
                                 @NotNull final EditSource source) {
        if (source.is(ID)) {
            return null;
        }
        final Map<String, Row> written = after.rows().stream().collect(Collectors.toMap(Row::id,
                Function.identity(), (first, second) -> first));
        for (final Row row : before.rows()) {
            final Row now = written.get(row.id());
            if (!row.owner().isEmpty() && (now == null || !now.owner().equals(row.owner()))) {
                return REFUSAL;
            }
        }
        return null;
    }

    /**
     * Returns the person that governs a place: the owner of the row whose text it is.
     *
     * @param ledger the ledger
     * @param place  the place
     * @return the owner
     */
    @NotNull
    public static Optional<DocumentRef> governedBy(@NotNull final Ledger ledger, @NotNull final DocumentPath place) {
        final Optional<DocumentRef> owner = ownerAt(ledger, place);
        final List<DocumentPath.Segment> segments = place.segments();
        return segments.size() == 3 && "text".equals(segments.get(2).name()) ? owner : Optional.empty();
    }

    /**
     * Returns the owner of the row a place lies in.
     *
     * @param ledger the ledger
     * @param place  the place
     * @return the owner
     */
    @NotNull
    static Optional<DocumentRef> ownerAt(@NotNull final Ledger ledger, @NotNull final DocumentPath place) {
        final List<DocumentPath.Segment> segments = place.segments();
        if (segments.size() < 2 || !"rows".equals(segments.get(0).name()) || !segments.get(1).element()) {
            return Optional.empty();
        }
        return ledger.rows().stream().filter(row -> row.id().equals(segments.get(1).name())).findFirst()
                .filter(row -> !row.owner().isEmpty()).map(row -> DocumentRef.of(row.owner()));
    }

    /**
     * A person.
     *
     * @param name the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Person(@NotNull String name) {
    }

    /**
     * A ledger.
     *
     * @param rows the rows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ledger(@NotNull List<Row> rows) {
    }

    /**
     * A row.
     *
     * @param id    the id
     * @param owner the id of the person it belongs to, or an empty text
     * @param text  the text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Row(@NotNull String id, @NotNull String owner, @NotNull String text) {
    }

    /**
     * Rows follow the visibility of their person.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Visibility implements RowVisibility<Ledger> {

        /**
         * Creates the rules.
         */
        Visibility() {
            // Nothing to initialize.
        }

        /**
         * Returns the person a place's row follows.
         *
         * @param content the ledger
         * @param place   the place
         * @return the owner
         */
        @NotNull
        @Override
        public Optional<DocumentRef> governedBy(@NotNull final Ledger content, @NotNull final DocumentPath place) {
            return ownerAt(content, place);
        }

        /**
         * Returns the rows a reader sees.
         *
         * @param content the ledger
         * @param mayRead whether the reader may read a person
         * @return the ledger without hidden rows
         */
        @NotNull
        @Override
        public Ledger shown(@NotNull final Ledger content, @NotNull final Predicate<DocumentRef> mayRead) {
            return new Ledger(content.rows().stream().filter(row -> visible(row, mayRead)).toList());
        }

        /**
         * Puts the hidden rows back after the stored row before them.
         *
         * @param stored  the stored ledger
         * @param written the written ledger
         * @param mayRead whether the writer may read a person
         * @return the ledger to store
         */
        @NotNull
        @Override
        public Ledger kept(@NotNull final Ledger stored,
                           @NotNull final Ledger written,
                           @NotNull final Predicate<DocumentRef> mayRead) {
            final Set<String> hidden = new HashSet<>();
            for (final Row row : stored.rows()) {
                if (!visible(row, mayRead)) {
                    hidden.add(row.id());
                }
            }
            final List<Row> result = new ArrayList<>();
            for (final Row row : written.rows()) {
                if (!hidden.contains(row.id())) {
                    result.add(row);
                }
            }
            for (int index = 0; index < stored.rows().size(); index++) {
                final Row row = stored.rows().get(index);
                if (!hidden.contains(row.id())) {
                    continue;
                }
                int at = 0;
                for (int earlier = index - 1; earlier >= 0; earlier--) {
                    final String id = stored.rows().get(earlier).id();
                    final int found = indexOf(result, id);
                    if (found >= 0) {
                        at = found + 1;
                        break;
                    }
                }
                result.add(at, row);
            }
            return new Ledger(List.copyOf(result));
        }

        /**
         * Finds a row by id.
         *
         * @param rows the rows
         * @param id   the id
         * @return its index, or {@code -1}
         */
        private static int indexOf(@NotNull final List<Row> rows, @NotNull final String id) {
            for (int index = 0; index < rows.size(); index++) {
                if (rows.get(index).id().equals(id)) {
                    return index;
                }
            }
            return -1;
        }

        /**
         * Tells whether a reader sees a row.
         *
         * @param row     the row
         * @param mayRead whether the reader may read a person
         * @return {@code true} if the row has no owner or the reader may read it
         */
        private static boolean visible(@NotNull final Row row, @NotNull final Predicate<DocumentRef> mayRead) {
            return row.owner().isEmpty() || mayRead.test(DocumentRef.of(row.owner()));
        }
    }

    /**
     * The data versions of the module: one, with nothing to fix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Data implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        Data() {
            // Nothing to initialize.
        }

        /**
         * Registers the one schema.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        }

        /**
         * Registers no fix.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // One version, nothing to fix.
        }
    }
}
