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
package de.splatgames.parison.module.api.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how a format says why it cannot write a document: the refusal's rules, and how the module tester reads a
 * refusal before writing and one thrown while writing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatRefusalTest {

    /**
     * The test module's id.
     */
    @NotNull
    private static final ModuleId ID = ModuleId.of("acme.notes");

    /**
     * The test module's document type.
     */
    @NotNull
    private static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    @Test
    @DisplayName("a refusal carries a reason in words and may name a format to choose instead")
    void refusalRules() {
        final FormatRefusal refusal = FormatRefusal.of("Too long.", Map.of("de", "Zu lang."));

        assertThat(refusal.instead()).isEmpty();
        assertThat(refusal.reason().in("de")).isEqualTo("Zu lang.");
        assertThat(refusal.instead("plain-text").instead()).contains("plain-text");
        assertThat(refusal.instead("plain-text").reason()).isEqualTo(refusal.reason());
        assertThatThrownBy(() -> refusal.instead("Plain Text")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no format name");
        assertThatThrownBy(() -> FormatRefusal.of(" ", Map.of())).isInstanceOf(IllegalArgumentException.class);
        assertThat(new FormatRefusedException(refusal)).hasMessage("Too long.")
                .satisfies(exception -> assertThat(exception.refusal()).isEqualTo(refusal));
    }

    @Test
    @DisplayName("the tester reads a refusal before writing and one thrown while writing, and nothing for a document "
            + "the format writes")
    void testerReadsRefusals() {
        final ModuleTester tester = ModuleTester.of(Refusing.class);
        final Notes empty = new Notes(List.of(""));
        final Notes late = new Notes(List.of("late"));
        final Notes fine = new Notes(List.of("fine"));

        assertThat(tester.refusal(NOTES, "picky", empty)).hasValueSatisfying(refusal -> {
            assertThat(refusal.reason().text()).isEqualTo("An empty note has no line in this format.");
            assertThat(refusal.instead()).contains("plain");
        });
        assertThat(tester.refusal(NOTES, "picky", late)).hasValueSatisfying(refusal -> assertThat(refusal.reason()
                .text()).isEqualTo("This note is written too late."));
        assertThat(tester.refusal(NOTES, "picky", fine)).isEmpty();
        assertThat(tester.export(NOTES, "picky", fine).text("notes.txt")).isEqualTo("fine\n");
        assertThatThrownBy(() -> tester.export(NOTES, "picky", empty)).isInstanceOf(AssertionError.class)
                .hasMessage("The format picky of acme.notes:notes refuses the document: An empty note has no line in "
                        + "this format.; an export never writes it, check the refusal with refusal(...)");
        assertThatThrownBy(() -> tester.export(NOTES, "picky", late)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("refused the document while it wrote: This note is written too late.");
    }

    @Test
    @DisplayName("the tester fails a refusal that names a format the type does not have, or the format itself")
    void insteadNamesAnotherFormat() {
        final ModuleTester tester = ModuleTester.of(Refusing.class);
        final Notes empty = new Notes(List.of(""));

        assertThatThrownBy(() -> tester.refusal(NOTES, "lost", empty)).isInstanceOf(AssertionError.class)
                .hasMessage("The format lost of acme.notes:notes refuses a document and names nowhere instead, which "
                        + "the type does not have; name another format of the type, or none");
        assertThatThrownBy(() -> tester.refusal(NOTES, "self", empty)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("names self instead, which is the format itself");
    }

    /**
     * The content of the test documents.
     *
     * @param lines the notes, one per line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Notes(@NotNull @Unmodifiable List<String> lines) {

        /**
         * Copies the lines.
         *
         * @throws NullPointerException if {@code lines} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Notes {
            lines = List.copyOf(lines);
        }
    }

    /**
     * A module whose formats refuse some notes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Refusing implements ParisonModule {

        /**
         * Creates the module.
         */
        public Refusing() {
        }

        /**
         * Declares a plain format and three that refuse.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(() -> new Notes(List.of("new")))
                    .format(new Picky("plain", null))
                    .format(new Picky("picky", "plain"))
                    .format(new Picky("lost", "nowhere"))
                    .format(new Picky("self", "self"));
        }
    }

    /**
     * A format that writes the notes into {@code notes.txt}, refuses an empty note before writing and a note
     * {@code late} while writing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Picky implements DocumentFormat<Notes> {

        /**
         * The name.
         */
        @NotNull
        private final String name;

        /**
         * The format a refusal names instead, or {@code null} for a format that refuses nothing.
         */
        @Nullable
        private final String instead;

        /**
         * Creates the format.
         *
         * @param name    the name
         * @param instead the format a refusal names, or {@code null} for one that refuses nothing
         */
        Picky(@NotNull final String name, @Nullable final String instead) {
            this.name = name;
            this.instead = instead;
        }

        /**
         * Returns the name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String name() {
            return this.name;
        }

        /**
         * Returns the display name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String displayName() {
            return this.name;
        }

        /**
         * Refuses an empty note.
         *
         * @param content the notes
         * @return the refusal, or empty
         */
        @NotNull
        @Override
        public Optional<FormatRefusal> refusal(@NotNull final Notes content) {
            if (this.instead == null || !content.lines().contains("")) {
                return Optional.empty();
            }
            return Optional.of(FormatRefusal.of(LocalizedText.of("An empty note has no line in this format."))
                    .instead(this.instead));
        }

        /**
         * Writes the notes, refusing a note {@code late}.
         *
         * @param content the notes
         * @return {@code notes.txt}
         * @throws FormatRefusedException for a note {@code late}
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Notes content) {
            if (this.instead != null && content.lines().contains("late")) {
                throw new FormatRefusedException(FormatRefusal.of(LocalizedText.of("This note is written too late.")));
            }
            return FileSet.builder().text("notes.txt", String.join("\n", content.lines()) + "\n").build();
        }
    }
}
