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
package de.splatgames.parison.dialog.play;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.NodeKinds;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.effect.WorldOverride;
import de.splatgames.parison.world.api.situation.Situation;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Plays a conversation for the browser, as far as it goes without a pick of the person, and tells it the ways of nodes
 * that other modules added.
 *
 * <p>The conversation comes along as the person sees it while they type, so that the answer never lags behind what is
 * stored. Everything else is read as far as the person may see it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PlayAction {

    /**
     * The action that plays, {@code core.dialog/play@1}.
     */
    @NotNull
    public static final ActionRef<PlayRequest, Played> PLAY = ActionRef.of(DialogApi.ID, "play", 1, PlayRequest.class,
            Played.class);

    /**
     * The action that tells which ways the nodes of other modules have, {@code core.dialog/ways@1}.
     */
    @NotNull
    public static final ActionRef<WaysRequest, Ways> WAYS = ActionRef.of(DialogApi.ID, "ways", 1, WaysRequest.class,
            Ways.class);

    /**
     * How long the work goes on before it looks again whether anybody still waits for it, in nanoseconds.
     */
    private static final long WATCH_NANOS = 250_000_000L;

    /**
     * Not instantiable.
     */
    private PlayAction() {
    }

    /**
     * Adds the actions, and the kinds of nodes it needs to know, to the module.
     *
     * @param module the module
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.service(DialogApi.KINDS, "1.0", call -> {
            final KnownNodes known = KnownNodes.of(call.extensions());
            return () -> List.copyOf(known.all());
        });
        module.action(PLAY, PlayAction::play)
                .title("Play a dialog")
                .intent(ToolIntent.READ)
                .documents(DialogApi.TYPE);
        module.action(WAYS, PlayAction::ways)
                .title("List the ways of a dialog's nodes")
                .intent(ToolIntent.READ)
                .documents(DialogApi.TYPE);
    }

    /**
     * Answers which ways the nodes of other modules have.
     *
     * @param call the call
     * @return the ways by the ids of the nodes
     * @throws ActionFailure if there is no such conversation, what was sent is none, or it is too large
     */
    @NotNull
    private static Ways ways(@NotNull final ActionCall<WaysRequest> call) throws ActionFailure {
        try {
            final WaysRequest request = call.input();
            request.content().map(Sent::json).ifPresent(DialogLimits::checkSent);
            final NodeKinds kinds = call.services().find(DialogApi.KINDS).orElseThrow(() -> new ActionFailure(
                    "Reading the nodes of a dialog needs the Dialogs module in this project"));
            final DialogDocument dialog = dialog(call, request.dialog(), request.content());
            DialogLimits.check(dialog);
            return Ways.of(dialog, KnownNodes.of(kinds));
        } catch (final TooLargeException tooLarge) {
            throw new ActionFailure(tooLarge.getMessage());
        }
    }

    /**
     * Answers how far a conversation goes.
     *
     * @param call the call
     * @return how far it got and what is true there
     * @throws ActionFailure if there is no such conversation, what was sent is none, or it is too large
     */
    @NotNull
    private static Played play(@NotNull final ActionCall<PlayRequest> call) throws ActionFailure {
        try {
            return walk(call);
        } catch (final TooLargeException tooLarge) {
            throw new ActionFailure(tooLarge.getMessage());
        }
    }

    /**
     * Works the answer out.
     *
     * @param call the call
     * @return the answer
     * @throws ActionFailure     if there is no such conversation, or what was sent is none
     * @throws TooLargeException if it is larger than can be played
     */
    @NotNull
    private static Played walk(@NotNull final ActionCall<PlayRequest> call) throws ActionFailure {
        final PlayRequest request = call.input();
        DialogLimits.checkPicks(request.picks().size());
        request.content().map(Sent::json).ifPresent(DialogLimits::checkSent);
        request.world().map(Sent::json).ifPresent(DialogLimits::checkSent);
        final Optional<World> world = call.services().find(WorldApi.WORLD_SERVICE);
        final Optional<NodeKinds> kinds = call.services().find(DialogApi.KINDS);
        if (world.isEmpty() || kinds.isEmpty()) {
            throw new ActionFailure("Playing a dialog needs the Dialogs and the World module in this project");
        }
        final DialogDocument dialog = dialog(call, request.dialog(), request.content());
        DialogLimits.check(dialog);
        final Outline outline = Outline.of(dialog, KnownNodes.of(kinds.get()));
        DialogLimits.checkDepth(outline.order());
        final WorldOverride asIf = request.world().isEmpty() ? WorldOverride.EMPTY
                : read(WorldOverride.CODEC, request.world().get().json(), "What was assumed about the world");
        DialogLimits.check(asIf);
        final Situation first = world.get().start();
        final WorldMoment start = WorldMoment.of(new GameTime(0, first.minute()), first).under(asIf);
        final HiddenWorld hidden = new HiddenWorld(document -> call.rights(document).isPresent());
        call.documents().documents(WorldApi.WORLD).forEach(readable -> hidden.hides(DocumentRef.of(readable.id())));
        asIf.flags().keySet().forEach(hidden::hides);
        asIf.variables().keySet().forEach(hidden::hides);
        final DialogWalk.Walked walked = DialogWalk.of(new Play(outline, world.get(), start, request.from(),
                request.picks(), watch(call), hidden));
        final ToldWorld told = ToldWorld.of(start, walked.moment(), subject -> isSeen(call, subject), hidden);
        final WorldOverride next = NextStart.of(walked.moment(), hidden, subject -> isSeen(call, subject));
        return new Played(mark(dialog, request), walked.used(), walked.steps(), walked.stop(), walked.notes(),
                walked.taken(), walked.sure(), told.now(), told.before(), told.changed(),
                new Sent((ObjectNode) WorldOverride.CODEC.encodeStart(JsonNodeOps.INSTANCE, next).result()
                        .orElseThrow()));
    }

    /**
     * Returns what stops the work once its answer is of no use.
     *
     * <p>A call that took too long is answered for with an error, and whatever it asks for after that is refused. So
     * the work asks for something small now and then, and the refusal ends it.
     *
     * @param call the call
     * @return what to run often; it asks only a few times a second
     */
    @NotNull
    private static Runnable watch(@NotNull final ActionCall<PlayRequest> call) {
        final DocumentRef any = call.input().dialog().flatMap(PlayAction::document)
                .orElseGet(() -> DocumentRef.of("dialog"));
        final long[] asked = {System.nanoTime()};
        return () -> {
            final long now = System.nanoTime();
            if (now - asked[0] >= WATCH_NANOS) {
                asked[0] = now;
                call.rights(any);
            }
        };
    }

    /**
     * Returns the conversation that is asked about.
     *
     * @param call    the call
     * @param stored  the id of a stored one
     * @param content the conversation as it was sent, which counts first
     * @return the conversation as it was sent, or as it is stored when only its id was sent
     * @throws ActionFailure if there is none
     */
    @NotNull
    private static DialogDocument dialog(@NotNull final ActionCall<?> call, @NotNull final Optional<String> stored,
                                         @NotNull final Optional<Sent> content) throws ActionFailure {
        if (content.isPresent()) {
            return read(DialogDocument.CODEC, content.get().json(), "The dialog");
        }
        return stored.flatMap(PlayAction::document).flatMap(id -> call.find(DialogApi.TYPE, id))
                .map(found -> DialogDocuments.of(found.content()))
                .orElseThrow(() -> new ActionFailure("There is no such dialog outside the trash"));
    }

    /**
     * Reads something that was sent.
     *
     * @param <A>   its type
     * @param codec how it is written
     * @param sent  the JSON
     * @param what  what it is, for the message
     * @return the value
     * @throws ActionFailure if it is something else
     */
    @NotNull
    private static <A> A read(@NotNull final Codec<A> codec, @NotNull final JsonNode sent,
                              @NotNull final String what) throws ActionFailure {
        final Optional<A> value = codec.parse(JsonNodeOps.INSTANCE, sent).result();
        return value.orElseThrow(() -> new ActionFailure(what + " cannot be read"));
    }

    /**
     * Tells whether the person may see what a fact is about.
     *
     * @param call    the call
     * @param subject what the fact is about
     * @return whether it names a document the person may read
     */
    private static boolean isSeen(@NotNull final ActionCall<PlayRequest> call, @NotNull final String subject) {
        return document(subject).flatMap(call::rights).isPresent();
    }

    /**
     * Returns the document a text names.
     *
     * @param id the text
     * @return the document, or empty for a text that is no id
     */
    @NotNull
    private static Optional<DocumentRef> document(@NotNull final String id) {
        try {
            return Optional.of(DocumentRef.of(id));
        } catch (final IllegalArgumentException other) {
            return Optional.empty();
        }
    }

    /**
     * Returns what tells a play from another one.
     *
     * @param dialog  the conversation
     * @param request the question
     * @return a short text that is equal exactly where the conversation, its start and the assumptions are; picks do
     *         not change it
     */
    @NotNull
    private static String mark(@NotNull final DialogDocument dialog, @NotNull final PlayRequest request) {
        final ObjectNode all = JsonNodeFactory.instance.objectNode();
        all.set("dialog", DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, dialog).result()
                .orElseThrow(() -> new IllegalStateException("Every dialog can be written")));
        request.from().ifPresent(from -> all.put("from", from));
        request.world().ifPresent(world -> all.set("world", world.json()));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(all.toString().getBytes(StandardCharsets.UTF_8)), 0, 16);
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java has SHA-256", impossible);
        }
    }
}
