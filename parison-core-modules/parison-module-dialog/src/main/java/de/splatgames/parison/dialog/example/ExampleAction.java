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

package de.splatgames.parison.dialog.example;

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.translation.api.owned.OwnedText;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The action that copies an example into a conversation, with its words.
 *
 * <p>The steps and the words are stored together or not at all: when Translation cannot keep the words, nothing is
 * copied. The words are written as the source texts, in the language the person asks for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExampleAction {

    /**
     * Copies an example into a conversation.
     */
    @NotNull
    public static final ActionRef<CopyExample, CopiedExample> COPY = ActionRef.of(DialogApi.ID, "copy_example", 1,
            CopyExample.class, CopiedExample.class);

    /**
     * The translation table the texts of conversations are kept in, if this copy makes it.
     */
    @NotNull
    private static final String TABLE = "Dialogs";

    /**
     * Not instantiable.
     */
    private ExampleAction() {
    }

    /**
     * Declares the action.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.action(COPY, ExampleAction::copy)
                .title("Copy an example into a conversation")
                .intent(ToolIntent.CHANGE)
                .documents(DialogApi.TYPE);
    }

    /**
     * Copies the example.
     *
     * @param call the call
     * @return the ids of the copied steps
     * @throws ActionFailure if the conversation or the example does not exist, the conversation is full, or the
     *                       words cannot be kept; nothing is copied then
     */
    @NotNull
    private static CopiedExample copy(@NotNull final ActionCall<CopyExample> call) throws ActionFailure {
        final CopyExample input = call.input();
        final DocumentRef ref;
        final DialogExample example;
        try {
            ref = DocumentRef.of(input.dialog());
            example = DialogExample.valueOf(input.example().toUpperCase(Locale.ROOT));
        } catch (final IllegalArgumentException invalid) {
            throw new ActionFailure("There is no such conversation or example, so nothing was copied.");
        }
        final Optional<ProjectDocument<Dialog>> found = call.find(DialogApi.TYPE, ref);
        if (found.isEmpty()) {
            throw new ActionFailure("There is no such conversation outside the trash, so nothing was copied.");
        }
        final DialogDocument target = DialogDocuments.of(found.get().content());
        final ExampleCopy copy;
        try {
            copy = ExampleCopy.into(target, example, input.language(),
                    ExampleCopy.randomTails(new SecureRandom()));
        } catch (final IllegalStateException full) {
            throw new ActionFailure("This conversation has too many steps to take the example, so nothing was "
                    + "copied.");
        }
        final JsonNode before = json(target);
        final JsonNode after = json(copy.dialog());
        for (final String field : List.of("cast", "nodes")) {
            add(call, ref, field, before.get(field), after.get(field));
        }
        final String key = target.key();
        call.actions().run(OwnedText.ACTION, new OwnedText(OwnedText.Operation.WRITE, ref.id(), DialogApi.ID.value(),
                copy.texts().entrySet().stream().sorted(Map.Entry.comparingByKey())
                        .map(text -> new OwnedText.Slot(text.getKey(), text.getValue(), null)).toList(),
                Optional.of("dialog." + (key.isBlank() ? found.get().name() : key)), Optional.of(TABLE)));
        return new CopiedExample(copy.added());
    }

    /**
     * Adds the new elements of one list of a conversation, each on its own, so that a change somebody makes to the
     * existing steps at the same time stays theirs; a list the conversation does not have yet is set as a whole.
     *
     * @param call  the running call
     * @param ref   the conversation
     * @param field the list's name
     * @param was   the list as read, or {@code null} if there is none
     * @param now   the list with the copy, or {@code null} if there is none
     */
    private static void add(@NotNull final ActionCall<CopyExample> call, @NotNull final DocumentRef ref,
                            @NotNull final String field, @Nullable final JsonNode was, @Nullable final JsonNode now) {
        if (Objects.equals(was, now) || now == null) {
            return;
        }
        if (was == null || was.isEmpty()) {
            call.edits().set(ref, DocumentPath.ROOT.property(field), was, now);
            return;
        }
        for (int index = was.size(); index < now.size(); index++) {
            final JsonNode element = now.get(index);
            call.edits().set(ref, DocumentPath.ROOT.property(field).element(element.get("id").asString()), null,
                    element);
        }
    }

    /**
     * Writes a conversation as stored.
     *
     * @param dialog the conversation
     * @return its JSON
     */
    @NotNull
    private static JsonNode json(@NotNull final DialogDocument dialog) {
        return DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, dialog).getOrThrow(IllegalStateException::new);
    }

    /**
     * What to copy where.
     *
     * @param dialog   the id of the conversation
     * @param example  the example: {@code greeting}, {@code quest} or {@code hub}
     * @param language the language tag of the words
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CopyExample(@NotNull @ToolField("The id of the conversation") String dialog,
                              @NotNull @ToolField("The example: greeting, quest or hub") String example,
                              @NotNull @ToolField("The language tag of the words") String language) {

        /**
         * Checks the request.
         *
         * @throws NullPointerException if a field is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CopyExample {
            Objects.requireNonNull(dialog, "dialog");
            Objects.requireNonNull(example, "example");
            Objects.requireNonNull(language, "language");
        }
    }

    /**
     * What was copied.
     *
     * @param nodes the ids of the copied steps, in stored order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CopiedExample(@NotNull @ToolField("The ids of the copied steps") List<String> nodes) {

        /**
         * Copies the ids.
         *
         * @throws NullPointerException if {@code nodes} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CopiedExample {
            nodes = List.copyOf(nodes);
        }
    }
}
