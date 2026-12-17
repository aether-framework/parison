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

package de.splatgames.parison.cutscene.replay;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneSettings;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.StepKinds;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.fold.SceneFold;
import de.splatgames.parison.cutscene.replay.fold.SceneOutline;
import de.splatgames.parison.cutscene.replay.fold.SceneSetting;
import de.splatgames.parison.cutscene.replay.fold.TooLargeException;
import de.splatgames.parison.cutscene.replay.time.MapGround;
import de.splatgames.parison.cutscene.replay.time.ReadingSpeed;
import de.splatgames.parison.cutscene.replay.time.Timeline;
import de.splatgames.parison.cutscene.replay.time.Timelines;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tells the browser when everything in a scene happens, and what is true then.
 *
 * <p>The scene comes along as the person sees it while they type, so that the answer never lags behind what is
 * stored. Everything else is read as far as the person may see it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReplayAction {

    /**
     * The action, {@code core.cutscene/replay@1}.
     */
    @NotNull
    public static final ActionRef<ReplayRequest, Timeline> REPLAY = ActionRef.of(CutsceneApi.ID, "replay", 1,
            ReplayRequest.class, Timeline.class);

    /**
     * How long the work goes on before it looks again whether anybody still waits for it, in nanoseconds.
     */
    private static final long WATCH_NANOS = 250_000_000L;

    /**
     * Not instantiable.
     */
    private ReplayAction() {
    }

    /**
     * Adds the action to the module.
     *
     * @param module the module
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.service(CutsceneApi.KINDS, "1.0", call -> {
            final KnownSteps known = KnownSteps.of(call.extensions());
            return () -> List.copyOf(known.all());
        });
        module.action(REPLAY, ReplayAction::replay)
                .title("Time a scene")
                .intent(ToolIntent.READ)
                .documents(CutsceneApi.SCENE, CutsceneApi.SETTINGS);
    }

    /**
     * Answers when everything in a scene happens.
     *
     * @param call the call
     * @return the timeline
     * @throws ActionFailure if there is no such scene, what was sent is none, or it is too large
     */
    @NotNull
    private static Timeline replay(@NotNull final ActionCall<ReplayRequest> call) throws ActionFailure {
        try {
            return timeline(call);
        } catch (final TooLargeException tooLarge) {
            throw new ActionFailure(tooLarge.getMessage());
        }
    }

    /**
     * Works the answer out.
     *
     * @param call the call
     * @return the timeline
     * @throws ActionFailure     if there is no such scene, or what was sent is none
     * @throws TooLargeException if there is more to it than can be worked out while somebody waits
     */
    @NotNull
    private static Timeline timeline(@NotNull final ActionCall<ReplayRequest> call) throws ActionFailure {
        final ReplayRequest request = call.input();
        ReplayLimits.checkTold(request.answers(), request.places(), request.texts());
        ReplayLimits.checkSent(Stream.of(request.content().stream(), request.world().stream(),
                request.places().values().stream()).flatMap(sent -> sent).map(Sent::json).toList());
        final Optional<World> world = call.services().find(WorldApi.WORLD_SERVICE);
        final Optional<StepKinds> kinds = call.services().find(CutsceneApi.KINDS);
        if (world.isEmpty() || kinds.isEmpty()) {
            throw new ActionFailure("Timing a scene needs the Cutscenes and the World module in this project");
        }
        final Scene scene = scene(call);
        final KnownSteps known = KnownSteps.of(kinds.get());
        ReplayLimits.check(scene, SceneOutline.of(scene, known));
        final Map<String, Spot> places = new LinkedHashMap<>();
        for (final Map.Entry<String, Sent> place : new TreeMap<>(request.places()).entrySet()) {
            places.put(place.getKey(), read(Spot.CODEC, place.getValue().json(), "The place of " + place.getKey()));
        }
        final WorldOverride asIf = request.world().isEmpty() ? WorldOverride.EMPTY
                : read(WorldOverride.CODEC, request.world().get().json(), "What was assumed about the world");
        final Ground ground = call.services().find(MapApi.MAPS).<Ground>map(MapGround::new).orElse(Ground.NONE);
        final SceneFold fold = SceneFold.of(new SceneSetting(scene, known, world.get(), ground,
                call.services(), asIf, places, watch(call)));
        final ReadingSpeed speed = call.documents().documents(CutsceneApi.SETTINGS).stream().findFirst()
                .map(ProjectDocument::content).flatMap(SceneSettings::readingSpeed).map(ReadingSpeed::new)
                .orElse(ReadingSpeed.USUAL);
        final Map<String, Long> reading = new LinkedHashMap<>();
        request.texts().forEach((step, text) -> reading.put(step, speed.millis(text)));
        return Timelines.of(fold, request.answers(), mark(scene, request), reading,
                subject -> isSeen(call, subject));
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
    private static Runnable watch(@NotNull final ActionCall<ReplayRequest> call) {
        final DocumentRef any = call.input().scene().flatMap(ReplayAction::document)
                .orElseGet(() -> DocumentRef.of("scene"));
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
     * Returns the scene to time.
     *
     * @param call the call
     * @return the scene as it was sent, or as it is stored when only its id was sent
     * @throws ActionFailure if there is none
     */
    @NotNull
    private static Scene scene(@NotNull final ActionCall<ReplayRequest> call) throws ActionFailure {
        final ReplayRequest request = call.input();
        if (request.content().isPresent()) {
            return read(Scene.CODEC, request.content().get().json(), "The scene");
        }
        return request.scene().flatMap(ReplayAction::document).flatMap(id -> call.find(CutsceneApi.SCENE, id))
                .orElseThrow(() -> new ActionFailure("There is no such scene outside the trash")).content();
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
    private static boolean isSeen(@NotNull final ActionCall<ReplayRequest> call, @NotNull final String subject) {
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
     * Returns what tells a question from another one.
     *
     * @param scene   the scene
     * @param request the question
     * @return a short text that is equal exactly where the scene, the answers, the assumptions and the texts are
     */
    @NotNull
    private static String mark(@NotNull final Scene scene, @NotNull final ReplayRequest request) {
        final ObjectNode all = JsonNodeFactory.instance.objectNode();
        all.set("scene", Scene.CODEC.encodeStart(JsonNodeOps.INSTANCE, scene).result()
                .orElseThrow(() -> new IllegalStateException("Every scene can be written")));
        new TreeMap<>(request.answers()).forEach(all.putObject("answers")::put);
        request.world().ifPresent(world -> all.set("world", world.json()));
        new TreeMap<>(request.places()).forEach((who, place) -> all.withObject("/places").set(who, place.json()));
        new TreeMap<>(request.texts()).forEach(all.putObject("texts")::put);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(all.toString().getBytes(StandardCharsets.UTF_8)), 0, 16);
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java has SHA-256", impossible);
        }
    }

    /**
     * What to time.
     *
     * @param scene   the id of the scene, to time it as it is stored
     * @param content the scene as the person sees it, which counts instead of the stored one
     * @param answers the answers of the player, by the steps that ask
     * @param world   what to assume about the world when the scene starts
     * @param places  where to assume the cast, by their ids in the scene
     * @param texts   what is said, by the steps that say it, to guess how long people read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReplayRequest(@NotNull @ToolField("The id of the stored scene") Optional<String> scene,
                                @NotNull @ToolField("The scene as it is on the screen") Optional<Sent> content,
                                @NotNull @ToolField("The answers by step") Map<String, String> answers,
                                @NotNull @ToolField("What to assume about the world") Optional<Sent> world,
                                @NotNull @ToolField("Where to assume the cast") Map<String, Sent> places,
                                @NotNull @ToolField("What is said, by step") Map<String, String> texts) {

        /**
         * Copies the maps.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ReplayRequest {
            Objects.requireNonNull(scene, "scene");
            Objects.requireNonNull(content, "content");
            answers = Collections.unmodifiableMap(new LinkedHashMap<>(answers));
            Objects.requireNonNull(world, "world");
            places = Collections.unmodifiableMap(new LinkedHashMap<>(places));
            texts = Collections.unmodifiableMap(new LinkedHashMap<>(texts));
        }
    }

    /**
     * Something in the form it is stored in.
     *
     * @param json the JSON
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sent(@NotNull ObjectNode json) {

        /**
         * Takes the JSON as it is.
         */
        @NotNull
        public static final Codec<Sent> CODEC = new SentCodec();

        /**
         * The JSON schema: any object. What it is made of is checked when it is read.
         */
        @NotNull
        public static final JsonNode SCHEMA = JsonNodeFactory.instance.objectNode().put("type", "object");

        /**
         * Checks the component.
         *
         * @throws NullPointerException if {@code json} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Sent {
            Objects.requireNonNull(json, "json");
        }
    }

    /**
     * Writes and reads what was sent without looking into it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SentCodec implements Codec<Sent> {

        /**
         * Creates the codec.
         */
        private SentCodec() {
        }

        /**
         * Writes the JSON.
         *
         * @param <T>    the data representation
         * @param input  what was sent
         * @param ops    the operations
         * @param prefix ignored, because the JSON is a whole value
         * @return the JSON
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Sent input, @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            return DataResult.success(ops.convertTo(JsonNodeOps.INSTANCE, input.json()));
        }

        /**
         * Reads the JSON.
         *
         * @param <T>   the data representation
         * @param ops   the operations
         * @param input the data
         * @return what was sent, or an error when it is no object
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Sent, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            return JsonNodeOps.INSTANCE.convertTo(ops, input) instanceof final ObjectNode json
                    ? DataResult.success(Pair.of(new Sent(json), ops.empty()))
                    : DataResult.error("Only a JSON object can be sent here");
        }
    }
}
