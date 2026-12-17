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


package de.splatgames.parison.npc.inherit;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.character.CharacterContent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Finds the own values of a character or archetype that no longer fit the cast, and discards one when the person
 * decides so.
 *
 * <p>Only own values are judged: an inherited value that does not fit is the archetype's own value and is found
 * there. A value is never changed or dropped here unless {@link #discard(CharacterContent, Misfit)} is called.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Misfits {

    /**
     * The path of the values.
     */
    @NotNull
    private static final DocumentPath VALUES = DocumentPath.ROOT.property("values");

    /**
     * Not instantiable.
     */
    private Misfits() {
    }

    /**
     * Finds the own values that no longer fit: the role, then the portraits in their order, then the team fields in
     * their order.
     *
     * @param content    the content
     * @param vocabulary what the cast has
     * @return the misfits, empty if every own value fits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static List<Misfit> of(@NotNull final CharacterContent content, @NotNull final Vocabulary vocabulary) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(vocabulary, "vocabulary");
        final List<Misfit> misfits = new ArrayList<>();
        content.values().role().filter(role -> !vocabulary.roles().contains(role)).ifPresent(role ->
                misfits.add(new Misfit(Misfit.Kind.ROLE, VALUES.property(Slot.ROLE.key()), role)));
        content.values().portraits().ifPresent(portraits -> portraits.keySet().stream()
                .filter(expression -> !vocabulary.expressions().contains(expression))
                .forEach(expression -> misfits.add(new Misfit(Misfit.Kind.PORTRAIT,
                        VALUES.property(Slot.PORTRAITS.key()).property(expression), expression))));
        content.fields().keySet().stream().filter(field -> !vocabulary.fields().contains(field)).forEach(field ->
                misfits.add(new Misfit(Misfit.Kind.FIELD, DocumentPath.ROOT.property("fields").property(field),
                        field)));
        return List.copyOf(misfits);
    }

    /**
     * Discards one own value that no longer fits, as the person decided. A discarded role is inherited again; a
     * discarded portrait leaves the other own portraits as they are; a discarded team field is inherited again.
     *
     * @param content the content
     * @param misfit  the value to discard
     * @return the content without the value; the same content if it no longer holds it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static CharacterContent discard(@NotNull final CharacterContent content, @NotNull final Misfit misfit) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(misfit, "misfit");
        return switch (misfit.kind()) {
            case ROLE -> content.values().role().filter(misfit.value()::equals).isPresent()
                    ? Inheritance.reset(content, Slot.ROLE) : content;
            case PORTRAIT -> {
                final Optional<Map<String, AssetRef>> portraits = content.values().portraits();
                if (portraits.isEmpty() || !portraits.get().containsKey(misfit.value())) {
                    yield content;
                }
                final Map<String, AssetRef> kept = new LinkedHashMap<>(portraits.get());
                kept.remove(misfit.value());
                yield Inheritance.withValues(content, Slot.PORTRAITS.with(content.values(), Optional.of(kept)));
            }
            case FIELD -> {
                if (!content.fields().containsKey(misfit.value())) {
                    yield content;
                }
                final Map<String, JsonNode> kept = new LinkedHashMap<>(content.fields());
                kept.remove(misfit.value());
                yield new CharacterContent(content.key(), content.formerKeys(), content.inherits(), content.values(),
                        content.aspects(), kept, content.instanceLimit());
            }
        };
    }
}
