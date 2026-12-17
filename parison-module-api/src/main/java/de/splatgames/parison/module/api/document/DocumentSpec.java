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

package de.splatgames.parison.module.api.document;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.comment.CommentAnchor;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.document.write.ContentFollower;
import de.splatgames.parison.module.api.document.write.EditGuard;
import de.splatgames.parison.module.api.document.write.LettingGo;
import de.splatgames.parison.module.api.document.write.OwnerFollower;
import de.splatgames.parison.module.api.document.write.ProjectGuard;
import de.splatgames.parison.module.api.document.write.RowVisibility;
import de.splatgames.parison.module.api.document.write.WriteDelegate;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.view.ExportViewMapper;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.reference.ReferenceFinder;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeResolver;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkQueue;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one document type: how its content is encoded, which data versions it has and how a new
 * document starts.
 *
 * <p>Like {@link ModuleSpec}, the methods record what they get and {@link ModuleDefinition#of(ParisonModule)} reports
 * every problem together; only {@code null} arguments are rejected right away.
 *
 * <h2>Required</h2>
 * <ul>
 *   <li>{@link #data(DataVersion, DataFixerBootstrap)}: every document type has a data version and a datafixer
 *       bootstrap from its first release, so stored documents can always be migrated, even before the first change
 *       needs a fix. The bootstrap of a first release registers its one schema and no fixes.</li>
 *   <li>{@link #initial(Supplier)} or {@link #initial(Function)}: the content of a newly created document, the
 *       second form from the project's languages.</li>
 * </ul>
 *
 * <h2>Optional</h2>
 * {@link #displayName(String)} and {@link #description(String)}: how people see the type, each with translations.
 *
 * <p>{@link #format(DocumentFormat)}: any number of export formats, each with its own name.
 *
 * <p>{@link #progress(Function)}: how far a document is, as {@link ProgressFacet}s; without it, documents of the type
 * report no progress.
 *
 * <p>{@link #queue(WorkQueue)} and {@link #work(Function)}: what is left to do in a document, as named kinds of open
 * work and their counts. Without them, a type that reports progress gets the
 * {@linkplain WorkQueue#defaults() default queues}, and a type that reports none has no work.
 *
 * <p>{@link #comments(CommentAnchor)}: where inside a document a comment may point. Without it, comments on documents
 * of the type are about the whole document.
 *
 * <p>{@link #codec(Codec)}: without it, the codec is derived from the value type with
 * {@link RecordCodecs#derive(Class)}, which needs the value type to be a public record. A module declares a codec when
 * the type is not a record, not public, or needs an encoding the derivation does not produce.
 *
 * <p>Instances are confined to the thread that runs {@code define}; Parison implements the interface, modules do not.
 *
 * @param <T> the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleSpec#document(DocumentType)
 */
@ApiStatus.NonExtendable
public interface DocumentSpec<T> {

    /**
     * Declares the name users see for the document type, for example {@code Quest log}.
     *
     * <p>Documents are listed by their own names; the type name appears where a person needs to know what kind of
     * document something is: the module page, the dialog that creates a document, the export settings. Without a
     * declared name the web interface falls back to the type's name, {@link DocumentType#name()}, which is made for
     * ids and not for people, so a module should declare one. Optional, at most once; not blank, at most 64
     * characters, no line breaks.
     *
     * @param name the name in the module's own language
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     * @see #displayName(String, String)
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> displayName(@NotNull final String name);

    /**
     * Declares the name of the document type in one language.
     *
     * <p>The rules of {@link #displayName(String)} apply; the default name is required when a translation is
     * declared, and a tag is declared at most once:
     * {@snippet lang=java id=declareDocumentNames :
     * module.document(LOG)
     *         .displayName("Quest log")
     *         .displayName("de", "Questbuch")
     *         .description("All quests of the game with their steps");
     * }
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param name        the name in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    DocumentSpec<T> displayName(@NotNull final String languageTag, @NotNull final String name);

    /**
     * Declares a one-line description of the document type, which the web interface shows below its name.
     *
     * <p>Optional and declared at most once; not blank, at most {@value LocalizedText#MAX_LENGTH} characters, no line
     * breaks.
     *
     * @param description the description in the module's own language
     * @return this specification
     * @throws NullPointerException if {@code description} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> description(@NotNull final String description);

    /**
     * Declares the description of the document type in one language.
     *
     * <p>The rules of {@link #description(String)} apply, and the default description is required when a translation
     * is declared. A tag is declared at most once.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param description the description in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    DocumentSpec<T> description(@NotNull final String languageTag, @NotNull final String description);

    /**
     * Names the icon the web interface shows for documents of this type, in the explorer, the tabs and the document's
     * header, in place of the module's icon.
     *
     * <p>Give a type its own icon when the module has several types that people should tell apart at a glance, such
     * as a map module's maps and tilesets. The name is a Lucide icon in lower-case letters and digits with single
     * hyphens between words, from the set the web interface knows, as for {@link ModuleSpec#icon(String)}; a name the
     * interface does not know shows the module's icon. Optional; declare it at most once.
     *
     * @param name the icon's name, such as {@code grid-3x3}
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> icon(@NotNull final String name);

    /**
     * Declares the codec that encodes the document content into the module's stored data and decodes it back.
     *
     * @param codec the codec of the current data version
     * @return this specification
     * @throws NullPointerException if {@code codec} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> codec(@NotNull final Codec<T> codec);

    /**
     * Declares the current data version of the document type and the bootstrap that registers its schemas and fixes.
     *
     * <p>Documents are stored with the data version they were written in. When a document of an older version is
     * read, the fixes the bootstrap registers under the document type's
     * {@linkplain DocumentType#typeReference() type reference} migrate it to {@code current}.
     *
     * @param current   the data version the codec reads and writes; positive, and raised with every change of the
     *                  stored form
     * @param bootstrap registers the schemas up to {@code current}, including a schema for {@code current} itself, and
     *                  the fixes between them
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    DocumentSpec<T> data(@NotNull final DataVersion current, @NotNull final DataFixerBootstrap bootstrap);

    /**
     * Declares the content of a newly created document.
     *
     * @param initial supplies the content; called once per new document, so it may return a fresh value each time,
     *                and it must not return {@code null}
     * @return this specification
     * @throws NullPointerException if {@code initial} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> initial(@NotNull final Supplier<? extends T> initial);

    /**
     * Declares the content of a newly created document as a function of the project's languages.
     *
     * <p>Use this form when the first content already depends on the languages, for example a table that starts with
     * the project's languages as its columns instead of one a person would have to remove. Parison calls the function
     * with the project's {@link ProjectLanguages}, {@link ProjectLanguages#none()} if the project has none, and then
     * lets the type's language function take on the project's languages as usual, so a result that already works in
     * them is left as it is.
     * {@snippet lang=java id=declareInitialInLanguages :
     * module.document(CONVERSATION)
     *         .data(DialogueData.CURRENT, new DialogueData())
     *         .initial(project -> Conversation.empty().voicedIn(project))
     *         .languages(Conversation::voiced, Conversation::voicedIn);
     * }
     *
     * <h4>Contract</h4>
     * <ul>
     *   <li>It must not return {@code null}, and it must also return usable content for
     *       {@link ProjectLanguages#none()}: {@link DocumentDefinition#newContent()} calls it so.</li>
     *   <li>It is a pure function of its argument, called on any thread, once per new document.</li>
     * </ul>
     * A type declares its initial content once, in one of the two forms.
     *
     * @param initial returns the content for the project's languages
     * @return this specification
     * @throws NullPointerException if {@code initial} is {@code null}
     * @see ProjectLanguages
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> initial(@NotNull final Function<? super ProjectLanguages, ? extends T> initial);

    /**
     * Declares an export format of the document type.
     *
     * <p>A document type may have any number of formats, each with a different {@link DocumentFormat#name() name};
     * the user picks one per export. The order of declaration is the order users see them in.
     *
     * @param format the format
     * @return this specification
     * @throws NullPointerException if {@code format} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> format(@NotNull final DocumentFormat<T> format);

    /**
     * Declares how far a document of the type is, as a list of {@link ProgressFacet}s.
     *
     * <p>Parison shows the progress next to the document, for example on the start page, so users see where work is
     * waiting. A quest log reports how many of its quests are finished; a text table could report one
     * {@linkplain ProgressFacet#language(String, int, int) language facet} per language, and a map one facet per
     * layer. Each type reports whatever it counts:
     * {@snippet lang=java id=declareProgress :
     * module.document(LOG)
     *         .data(QuestLogData.CURRENT, new QuestLogData())
     *         .initial(QuestLog::empty)
     *         .progress(log -> List.of(ProgressFacet.of("quests", finished(log), log.quests().size())));
     * }
     *
     * <h4>Contract</h4>
     * <ul>
     *   <li>The function receives the decoded content in the current data version and returns the facets in the
     *       order users see them. An empty list means there is nothing to report.</li>
     *   <li>It must not return {@code null} or a list containing {@code null}, and no two facets may have the same
     *       kind and id.</li>
     *   <li>It is a pure function of the content: no state, no I/O, the same facets for equal content. Parison calls
     *       it on any thread whenever a document is written and stores the result; a document stored without a
     *       result, for example before the module declared progress, gets its result the next time it is
     *       listed. A stored result stays until the document is written or migrated again, also when a newer
     *       version of the module counts differently.</li>
     *   <li>When it throws or breaks a rule, Parison keeps the document change and reports no progress for that
     *       document, so a mistake here never loses a user's work. {@link DocumentDefinition#progressOf(Object)}
     *       applies the same checks and lets a module's tests find the mistake first.</li>
     * </ul>
     * Declaring progress is optional; a type declares it at most once.
     *
     * @param progress computes the facets of a document's content
     * @return this specification
     * @throws NullPointerException if {@code progress} is {@code null}
     * @see ProgressFacet
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> progress(@NotNull final Function<? super T, ? extends List<ProgressFacet>> progress);

    /**
     * Declares a kind of open work in documents of the type, a {@link WorkQueue}.
     *
     * <p>A type may declare any number of queues, each id once; the order of declaration is the order people see
     * them in. The counts come from {@link #work(Function)}, which a type with queues must declare. See
     * {@link WorkQueue} for an example and the rules that {@link ModuleDefinition#of(ParisonModule)} checks.
     *
     * <p>A type that declares progress but no queue gets the {@linkplain WorkQueue#defaults() default queues}, counted
     * from its progress breakdowns; declaring one queue replaces all of them.
     *
     * @param queue the queue
     * @return this specification
     * @throws NullPointerException if {@code queue} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> queue(@NotNull final WorkQueue queue);

    /**
     * Declares how much of each {@linkplain #queue(WorkQueue) queue} is open in a document, as a list of
     * {@link WorkCount}s.
     *
     * <p>The function runs when a document is saved, exactly like {@link #progress(Function)}, and its result is stored
     * next to the progress, so the start page can add up the work of a whole project without opening a document:
     * {@snippet lang=java id=declareWork :
     * module.document(MAP)
     *         .data(TilemapData.CURRENT, new TilemapData())
     *         .initial(TileMap::empty)
     *         .queue(WorkQueue.of("unplaced-spawns", ProgressState.PROBLEM, "Unplaced spawn points"))
     *         .queue(WorkQueue.of("empty-chunks", ProgressState.MISSING, "Chunks to paint"))
     *         .work(map -> List.of(
     *                 WorkCount.of("unplaced-spawns", map.unplacedSpawns()),
     *                 WorkCount.of("empty-chunks", WorkScope.of("Cave"), map.emptyChunks("Cave"))));
     * }
     *
     * <h4>Contract</h4>
     * <ul>
     *   <li>The function receives the decoded content in the current data version and returns the counts in any
     *       order. An empty list means nothing is open.</li>
     *   <li>It must not return {@code null} or a list containing {@code null}. Each queue appears at most once per
     *       scope, and every count names a queue the type declares.</li>
     *   <li>It is a pure function of the content, with the same lifecycle as the progress function: no state, no I/O,
     *       the same counts for equal content; Parison calls it on any thread whenever a document is written, and a
     *       document stored without counts gets them the next time it is listed.</li>
     *   <li>A count that names an undeclared queue or repeats a queue in a scope is dropped and logged with the
     *       document type's id; the other counts are kept. When the function throws, returns {@code null} or a list
     *       containing {@code null}, Parison keeps the document change and stores no work for that document. Neither
     *       ever blocks a save. {@link DocumentDefinition#workOf(Object)} applies the same rules
     *       and throws on the first broken one, so a module's tests find the mistake first.</li>
     * </ul>
     * Declaring work is optional and needs at least one queue; a type declares it at most once.
     *
     * @param work computes the open work of a document's content
     * @return this specification
     * @throws NullPointerException if {@code work} is {@code null}
     * @see WorkCount
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> work(@NotNull final Function<? super T, ? extends List<WorkCount>> work);

    /**
     * Declares that documents of the type work in the project's languages: which languages a document has, and how it
     * takes on the project's {@link ProjectLanguages}.
     *
     * <p>A project keeps the languages its game ships in. When someone adds a language to the project, Parison adds it
     * to every document of every type that declares this, through {@code adopt}; a new document starts with its
     * initial content adopted to the project's languages. What a language means for the document is the module's
     * choice: a dialogue gets the voice lines to record in it, a text table a column, a map the texts on its signs.
     * {@snippet lang=java id=declareLanguages :
     * module.document(CONVERSATION)
     *         .data(DialogueData.CURRENT, new DialogueData())
     *         .initial(Conversation::empty)
     *         .languages(Conversation::voiced, Conversation::voicedIn);
     * }
     *
     * <h4>Contract</h4>
     * <ul>
     *   <li>{@code read} returns the languages the document works in as BCP 47 tags, in any order; an empty
     *       collection for a document that has none yet. It must not return {@code null} or a collection containing
     *       {@code null} or a malformed tag; duplicates count once, compared without regard to case.</li>
     *   <li>{@code adopt} returns the document so that it works in every one of the project's languages and still in
     *       every language it had: it adds, it never removes. Removing a language from the project leaves documents
     *       as they are; a document that differs from the project shows the difference to the people working on it.
     *       It may also follow the project's {@linkplain ProjectLanguages#source() source language}, if the type has
     *       one. It returns its argument, or equal content, when nothing is to be done.</li>
     *   <li>Both are pure functions of their arguments, called on any thread.</li>
     *   <li>When {@code adopt} throws or breaks a rule, Parison leaves that document unchanged and reports it; the
     *       other documents still take on the languages, and a new document is created with its plain initial
     *       content. {@link DocumentDefinition#adoptLanguages(Object, ProjectLanguages)} applies the same checks and
     *       lets a module's tests find the mistake first.</li>
     * </ul>
     * Optional; a type declares it at most once.
     *
     * @param read  returns the languages a document works in
     * @param adopt returns the document with the project's languages taken on
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @see ProjectLanguages
     */
    @NotNull
    @Contract("_, _ -> this")
    DocumentSpec<T> languages(@NotNull final Function<? super T, ? extends Collection<String>> read,
                              @NotNull final BiFunction<? super T, ? super ProjectLanguages,
                                      ? extends T> adopt);

    /**
     * Declares that documents of the type are stored in parts: a head and named parts that are saved, loaded,
     * migrated and recorded in the history one by one.
     *
     * <p>Use it for documents too large to be saved whole every few seconds, such as a tile map: a save then writes
     * only the parts that changed, and an editor loads only the parts it shows. See {@link DocumentParts} for the
     * declaration, its contract and an example.
     *
     * <h4>Contract</h4>
     * <ul>
     *   <li>The type declares no {@link #codec(Codec)}: its codec is the declaration's
     *       {@linkplain DocumentParts#wholeCodec() whole form}, which formats, archives and whole reads use.</li>
     *   <li>The type declares no {@link #progress(Function)}, {@link #queue(WorkQueue)}, {@link #work(Function)} or
     *       {@link #languages(Function, BiFunction)}, since each would need the whole document on every save.</li>
     *   <li>The declaration adds at least one {@link PartKind}.</li>
     *   <li>The bootstrap of {@link #data(DataVersion, DataFixerBootstrap)} registers the fixes of the head under the
     *       document type's type reference and those of each kind under the kind's type reference.</li>
     * </ul>
     * {@link ModuleDefinition#of(ParisonModule)} reports every broken rule. Optional; a type declares it at most once.
     *
     * @param parts the head codec, the part kinds, and how a document value splits into parts and is assembled
     * @return this specification
     * @throws NullPointerException if {@code parts} is {@code null}
     * @see DocumentParts
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> parts(@NotNull final DocumentParts<T, ?> parts);

    /**
     * Declares where inside documents of the type people may pin comments: the anchor a comment carries, such as a
     * region of a map.
     *
     * <p>Every document can carry comments; without an anchor they are about the whole document. With one, a comment
     * may also name a place, stored as the anchor's payload type and checked with its codec when it is created. See
     * {@link CommentAnchor} for the contract and an example.
     *
     * <h4>Contract</h4>
     * <ul>
     *   <li>The anchor's payload type is one the module declares itself with
     *       {@link ModuleSpec#payload ModuleSpec.payload}, so the module's own fixes migrate stored anchors.</li>
     *   <li>Several document types may share one anchor.</li>
     * </ul>
     * {@link ModuleDefinition#of(ParisonModule)} reports every broken rule. Optional; a type declares it at most once.
     *
     * @param anchor the anchor
     * @return this specification
     * @throws NullPointerException if {@code anchor} is {@code null}
     * @see CommentAnchor
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> comments(@NotNull final CommentAnchor<?> anchor);
    /**
     * Declares which scope values a change to a document of the type touches, so a project's rules on the module's
     * scopes hold for every change, a person's or an agent's.
     *
     * <p>See {@link ScopeResolver} for the contract and an example. The scopes the resolver reports are declared by the
     * module with {@link ModuleSpec#scope(ScopeRef)}. Optional; a type declares it at most once.
     *
     * @param resolver tells the touched scope values of a change
     * @return this specification
     * @throws NullPointerException if {@code resolver} is {@code null}
     * @see ScopeResolver
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> scopes(@NotNull final ScopeResolver resolver);

    /**
     * Declares that agents change documents of the type only through the module's own tools.
     *
     * <p>Parison's generic tools change any document's values by path, checked against the module's data model. A
     * module whose documents hold rules a path edit cannot keep, such as values that must change together, turns that
     * off for the type; reading through generic tools and resources stays possible. People's own edits are not
     * affected. Optional and idempotent.
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    DocumentSpec<T> onlyThroughTools();

    /**
     * Declares a check of single documents of the type: module code that looks at one document after it was stored
     * and reports what is wrong in it to the project's problems list.
     *
     * <p>See {@link DocumentCheck} for the contract; a check across all documents of a project is declared with
     * {@link de.splatgames.parison.module.api.ModuleSpec#check(de.splatgames.parison.module.api.check.ProjectCheck,
     * DocumentType[])}. A type may declare several checks; each reports its own problems.
     *
     * @param check the check; never called by {@code define}
     * @return this specification
     * @throws NullPointerException if {@code check} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> check(@NotNull final DocumentCheck<T> check);

    /**
     * Declares an export view of the type in a version: a record every document maps to, for which other modules
     * contribute file formats.
     *
     * <p>The version tells contributed formats which minor of the view they get. Within the reference's major the view
     * only grows: a later minor may add components (usually {@code Optional} ones), enum constants and permitted
     * subtypes, never remove, rename or retype one, so a format written for {@code ^1.0} runs unchanged on 1.1, 1.2
     * and so on. A breaking change is a new major, declared with a new
     * {@link ExportViewRef#of(DocumentType, String, int, Class) reference}.
     * {@link de.splatgames.parison.module.api.format.view.ExportViewShape} writes the shape of a minor down so a test
     * can prove that the view only grew.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The view belongs to this document type.</li>
     *   <li>Each view name is declared once per type.</li>
     *   <li>The version is {@code MAJOR.MINOR} or {@code MAJOR.MINOR.PATCH} in the reference's major, and no
     *       pre-release.</li>
     * </ul>
     *
     * <pre>{@code
     * module.document(CardsApi.CARD).data(new DataVersion(3), new CardData())
     *         .exportView(CardsApi.FACE, "1.1", (document, context) -> new Face(document.content().key(),
     *                 Optional.ofNullable(document.content().title())));
     * }</pre>
     *
     * @param <V>     the view record
     * @param view    the view, of this document type
     * @param version the version the view is offered in, for example {@code "1.1"}
     * @param mapper  maps a document to the view; never called by {@code define}
     * @return this specification
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the version is no version, outside the reference's major or a pre-release
     * @see de.splatgames.parison.module.api.extension.IntegrationSpec#contributeViewFormat(ExportViewRef, String,
     *      de.splatgames.parison.module.api.format.view.ViewFormat)
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _ -> this")
    <V extends Record> DocumentSpec<T> exportView(@NotNull final ExportViewRef<T, V> view,
                                                  @NotNull final String version,
                                                  @NotNull final ExportViewMapper<? super T, ? extends V> mapper);

    /**
     * Declares that a project holds at most one document of the type, such as a project's settings. Creating a
     * second one, by hand, by import or by copy, is refused. Optional and idempotent.
     *
     * <p>Parison creates the document when the module is turned on in a project that has none, neither in its tree
     * nor in its trash, from the type's initial content, under the type name with a capital first letter (a number
     * is added if a document or folder of that name exists already). The person turning the module on is told
     * beforehand, with the name, and picks the folder it goes into. A project that turned the module on another way
     * gets the document the first time its documents are listed, at the top of the project.
     *
     * @return this specification
     * @since 0.1.0
     */
    @NotNull
    @Contract("-> this")
    DocumentSpec<T> onePerProject();

    /**
     * Declares that other modules make documents of the type for themselves and name them after themselves, such as
     * the table of texts a module keeps in another one. Optional and idempotent.
     *
     * <p>A document of such a type whose stored name is the display name of a module, in the module's own language, is
     * shown under that module's name in the person's language, everywhere Parison lists it. The stored name never
     * changes, and a document with any other name keeps it in every language. The module that makes the document
     * gives it exactly the name of {@link de.splatgames.parison.module.api.ModuleSpec#displayName(String)}.
     *
     * <pre>{@code
     * module.document(TABLE)
     *         .displayName("Text table")
     *         .namedAfterModules();
     * }</pre>
     *
     * @return this specification
     * @since 0.1.0
     */
    @NotNull
    @Contract("-> this")
    DocumentSpec<T> namedAfterModules();

    /**
     * Declares keys that must be unique across all documents of the type in a project, such as export keys.
     *
     * <p>A change that would give a second document a key one already holds is refused with a message naming both.
     * See {@link UniqueKey} for the rules of the name and the function.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>Each name is declared once per type.</li>
     * </ul>
     *
     * @param name the key's name within the type, for example {@code export_key}
     * @param keys returns the keys one document holds; never called by {@code define}
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _ -> this")
    DocumentSpec<T> uniqueKeys(@NotNull final String name,
                               @NotNull final Function<? super T, ? extends Collection<String>> keys);

    /**
     * Declares a key that must be unique across the documents of this type and of other types of the module, such
     * as the export key characters and archetypes share, so a game tells every one of them apart by it.
     *
     * <p>It works as {@link #uniqueKeys(String, Function)}, across the whole group: a write whose key a document of
     * any of the types holds, in the project or its trash, is refused with {@code 409} and stores nothing. Every
     * type of the group declares the key under the same name, shared with the others:
     * <pre>{@code
     * module.document(CHARACTER).uniqueKeys("export_key", Character::keys, Set.of(ARCHETYPE));
     * module.document(ARCHETYPE).uniqueKeys("export_key", Character::keys, Set.of(CHARACTER));
     * }</pre>
     * A group a type does not answer in kind, or a type of another module, is a definition problem.
     *
     * @param name       the key's name, as in {@link #uniqueKeys(String, Function)}
     * @param keys       returns the keys a document holds
     * @param sharedWith the other types of the module that share the key; empty for a key of this type alone
     * @return this specification
     * @throws NullPointerException if an argument or a type in {@code sharedWith} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _ -> this")
    DocumentSpec<T> uniqueKeys(@NotNull final String name,
                               @NotNull final Function<? super T, ? extends Collection<String>> keys,
                               @NotNull final Set<? extends DocumentType<?>> sharedWith);

    /**
     * Declares a rule every change of an existing document of the type must keep, such as values only the module's
     * own action may change.
     *
     * <p>Parison asks the guard on every write of a document stored whole, whoever or whatever writes it; a sentence
     * refuses the write with {@code 409} and stores nothing. See {@link EditGuard} for the contract. Optional; declare
     * it once. A type stored in parts cannot declare it.
     *
     * @param guard the guard; never called by {@code define}
     * @return this specification
     * @throws NullPointerException if {@code guard} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> guard(@NotNull final EditGuard<T> guard);

    /**
     * Declares a rule every change of an existing document of the type must keep, judged with the project's other
     * documents at hand, such as a chain of documents that must not loop back to the one being changed.
     *
     * <p>It is the form of {@link #guard(EditGuard)} for rules that span documents: Parison asks it on the same writes
     * and refuses the same way. See {@link ProjectGuard} for the contract. Optional; a type declares one guard, of
     * either form. A type stored in parts cannot declare it.
     *
     * @param guard the guard; never called by {@code define}
     * @return this specification
     * @throws NullPointerException if {@code guard} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> guard(@NotNull final ProjectGuard<T> guard);

    /**
     * Declares places of documents of the type whose right to change belongs to another document, such as the source
     * text of a character's string, written by whoever may change the character.
     *
     * <p>See {@link WriteDelegate} for the contract. Optional; declare it once. A type stored in parts cannot declare
     * it.
     *
     * @param delegate the delegate; never called by {@code define}
     * @return this specification
     * @throws NullPointerException if {@code delegate} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> writesGovernedBy(@NotNull final WriteDelegate<T> delegate);

    /**
     * Declares that rows of documents of the type are seen only by whoever may read the documents they belong to.
     *
     * <p>Parison filters every read and puts the hidden rows back on every write; see {@link RowVisibility} for the
     * contract. Optional; declare it once. A type stored in parts cannot declare it.
     *
     * @param visibility the visibility; never called by {@code define}
     * @return this specification
     * @throws NullPointerException if {@code visibility} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> rowsVisible(@NotNull final RowVisibility<T> visibility);

    /**
     * Declares how documents of the type follow the documents their rows belong to through the trash, back from it
     * and out of the project for good.
     *
     * <p>Parison calls the follower of every document of the type in a project whenever documents of that project are
     * trashed, restored or removed, on every path, and stores what it returns; see {@link OwnerFollower} for the
     * contract. Optional; declare it once. A type stored in parts cannot declare it.
     *
     * @param follower the follower; never called by {@code define}
     * @return this specification
     * @throws NullPointerException if {@code follower} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> followsOwners(@NotNull final OwnerFollower<T> follower);

    /**
     * Declares how documents of the type follow the content of the documents their rows belong to.
     *
     * <p>Parison calls the follower whenever a document of the project is stored, on every path, and stores what it
     * returns together with that document; see {@link ContentFollower} for the contract. Optional; declare it once. A
     * type stored in parts cannot declare it, but may be followed.
     *
     * @param follower the follower; never called by {@code define}
     * @return this specification
     * @throws NullPointerException if {@code follower} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> followsContent(@NotNull final ContentFollower<T, ?> follower);

    /**
     * Declares that documents of the type hold references no codec can mark, since what a value means is decided by
     * what other modules contribute, such as a map's properties by the schemas of the contributed object kinds.
     *
     * <p>Parison indexes what the finder finds beside the marked values, points it at the new ids on an import, and
     * indexes documents again when a contributor to the module's extension points comes, goes or changes its version;
     * see {@link ReferenceFinder} for the contract. Optional; declare it once. A type stored in parts may declare it.
     *
     * @param finder the finder; never called by {@code define}
     * @return this specification
     * @throws NullPointerException if {@code finder} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> findsReferences(@NotNull final ReferenceFinder finder);

    /**
     * Declares the references that hold a document of the type: whoever refers to it with one of them is built on it
     * and would lose something if it were deleted.
     *
     * <p>Parison refuses to delete such a document while a document outside the deletion refers to it or to one of
     * its elements, on every path: the explorer, a selection, a folder, a module action, an agent and an accepted
     * suggestion. The refusal names the documents the person may see. Only a person who has seen the names can go on;
     * each of the named documents then keeps what it was given through its type's {@linkplain #letsGo(LettingGo)
     * rule}, or, without one, shows the reference as missing. Without this declaration a document is deleted whoever
     * refers to it.
     * <pre>{@code
     * spec.heldBy(ItemsApi.ITEM_CLASS_KIND);
     * }</pre>
     *
     * @param kinds the kinds, at least one; calls add up
     * @return this specification
     * @throws NullPointerException if {@code kinds} or a kind is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> heldBy(@NotNull final ReferenceKind... kinds);

    /**
     * Declares how documents of the type go on without others they are built on.
     *
     * <p>Parison asks the rule when a person deletes documents {@linkplain #heldBy(ReferenceKind...) held} by
     * documents of this type and decided that these keep what they were given; see {@link LettingGo} for the
     * contract. Optional; declare it once. A type stored in parts cannot declare it.
     *
     * @param rule the rule; never called by {@code define}
     * @return this specification
     * @throws NullPointerException if {@code rule} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> this")
    DocumentSpec<T> letsGo(@NotNull final LettingGo<T> rule);
}
