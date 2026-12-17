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

package de.splatgames.parison.server.content.problem.fixture;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * The ledger module: shelves with items and notes that refer to them. A shelf holding the item {@code bad} has the
 * problem {@code bad-item}; a shelf holding {@code boom} makes its check throw; a shelf holding {@code noted} has the
 * problem {@code unnoted} from its own check while no note refers to it; a shelf holding {@code fragile} makes its
 * check throw while a note refers to it; a shelf holding {@code echo} has the problem {@code no-echo} while no note
 * carries its name; a shelf holding {@code twin} has the problem {@code twin} while another shelf carries its name; a
 * shelf holding {@code hushed} has the problem {@code hushed} while a note refers to it, its check going on as if there
 * were no notes when reading them fails; a shelf no note refers to has the problem {@code lonely-shelf}. A note
 * referring to a shelf holding {@code secret} has the problem {@code keeps-secret}, which names the shelf through a
 * mention; one referring to a shelf holding {@code rival} has {@code rival-shelf}, withheld from readers who may not
 * read the shelf.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LedgerModule implements ParisonModule {

    /**
     * The module's id.
     */
    public static final ModuleId ID = ModuleId.of("acme.ledger");

    /**
     * The shelf type.
     */
    public static final DocumentType<Shelf> SHELF = DocumentType.of(ID, "shelf", Shelf.class);

    /**
     * The note type.
     */
    public static final DocumentType<Note> NOTE = DocumentType.of(ID, "note", Note.class);

    /**
     * The kind of a reference to an item on a shelf.
     */
    public static final ReferenceKind ITEM = ReferenceKind.of(ID, "item", LocalizedText.of("Item")).targets(SHELF)
            .elements(SHELF, Shelf::items);

    /**
     * Creates the module.
     */
    public LedgerModule() {
    }

    /**
     * Declares the module.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Ledger");
        module.referenceKind(ITEM);
        module.document(SHELF).data(LedgerData.CURRENT, new LedgerData()).initial(Shelf::empty)
                .check(LedgerModule::checkShelf);
        module.document(NOTE).data(LedgerData.CURRENT, new LedgerData()).initial(Note::empty);
        module.check(LedgerModule::lonely, SHELF, NOTE);
        module.check(LedgerModule::told, SHELF, NOTE);
    }

    /**
     * Reports each bad item of a shelf, throws for a shelf holding {@code boom}, and reports a shelf holding
     * {@code noted} that no note refers to, which makes the check depend on the notes. A shelf holding {@code fragile}
     * makes it throw while a note refers to it, one holding {@code echo} is reported while no note carries its name,
     * and one holding {@code twin} while another shelf carries its name, which makes the check depend on the shelves.
     * One holding {@code hushed} is reported while a note refers to it; when reading the notes fails, the check carries
     * on as if there were none, as a check does that catches a failing service.
     *
     * @param shelf   the shelf
     * @param context the check's context
     */
    private static void checkShelf(@NotNull final ProjectDocument<Shelf> shelf, @NotNull final CheckContext context) {
        if (shelf.content().items().contains("boom")) {
            throw new IllegalStateException("The shelf check fails on purpose");
        }
        for (final String item : shelf.content().items()) {
            if (item.equals("bad")) {
                context.report(Problem.error("bad-item", Place.of(shelf, DocumentPath.ROOT.property("items")),
                        "This shelf holds a bad item."));
            }
        }
        if (shelf.content().items().contains("noted") && context.documents().documents(NOTE).stream()
                .noneMatch(note -> note.content().documents().stream().anyMatch(ref -> ref.id().equals(shelf.id())))) {
            context.report(Problem.warning("unnoted", Place.of(shelf, DocumentPath.ROOT.property("items")),
                    "No note refers to this shelf, though it should be noted."));
        }
        if (shelf.content().items().contains("fragile") && context.documents().documents(NOTE).stream()
                .anyMatch(note -> note.content().documents().stream().anyMatch(ref -> ref.id().equals(shelf.id())))) {
            throw new IllegalStateException("The shelf check fails on purpose while a note refers to a fragile shelf");
        }
        if (shelf.content().items().contains("echo") && context.documents().documents(NOTE).stream()
                .noneMatch(note -> note.name().equals(shelf.name()))) {
            context.report(Problem.info("no-echo", Place.of(shelf, DocumentPath.ROOT.property("items")),
                    "No note carries the name of this shelf."));
        }
        if (shelf.content().items().contains("twin") && context.documents().documents(SHELF).stream()
                .anyMatch(other -> !other.id().equals(shelf.id()) && other.name().equals(shelf.name()))) {
            context.report(Problem.info("twin", Place.of(shelf, DocumentPath.ROOT.property("items")),
                    "Another shelf carries the name of this shelf."));
        }
        if (shelf.content().items().contains("hushed")) {
            List<ProjectDocument<Note>> notes;
            try {
                notes = context.documents().documents(NOTE);
            } catch (final RuntimeException failed) {
                notes = List.of();
            }
            if (notes.stream().anyMatch(note -> note.content().documents().stream()
                    .anyMatch(ref -> ref.id().equals(shelf.id())))) {
                context.report(Problem.info("hushed", Place.of(shelf, DocumentPath.ROOT.property("items")),
                        "A note refers to this hushed shelf."));
            }
        }
    }

    /**
     * Reports each shelf no note refers to.
     *
     * @param context the check's context
     */
    private static void lonely(@NotNull final CheckContext context) {
        final Set<String> referred = new HashSet<>();
        for (final ProjectDocument<Note> note : context.documents().documents(NOTE)) {
            note.content().documents().forEach(ref -> referred.add(ref.id()));
        }
        for (final ProjectDocument<Shelf> shelf : context.documents().documents(SHELF)) {
            if (!referred.contains(shelf.id())) {
                context.report(Problem.warning("lonely-shelf", Place.of(DocumentRef.of(shelf.id())),
                        "No note refers to this shelf."));
            }
        }
    }

    /**
     * Reports each note that refers to a shelf holding {@code secret} or {@code rival}, naming the shelf through a
     * mention.
     *
     * @param context the check's context
     */
    private static void told(@NotNull final CheckContext context) {
        for (final ProjectDocument<Note> note : context.documents().documents(NOTE)) {
            for (final DocumentRef ref : note.content().documents()) {
                for (final ProjectDocument<Shelf> shelf : context.documents().documents(SHELF)) {
                    if (!shelf.id().equals(ref.id())) {
                        continue;
                    }
                    if (shelf.content().items().contains("secret")) {
                        context.report(Problem.warning("keeps-secret", Place.of(note, DocumentPath.ROOT),
                                "Refers to {shelf}, which keeps a secret.")
                                .translated("de", "Verweist auf {shelf}, das ein Geheimnis hütet.")
                                .mentioning(Mention.of("shelf", shelf, "a shelf")));
                    }
                    if (shelf.content().items().contains("rival")) {
                        context.report(Problem.info("rival-shelf", Place.of(note, DocumentPath.ROOT),
                                "{shelf} is a rival of this note.")
                                .translated("de", "{shelf} ist ein Rivale dieser Notiz.")
                                .mentioning(Mention.withheld("shelf", ref, shelf.name())));
                    }
                }
            }
        }
    }
}
