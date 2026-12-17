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

package de.splatgames.parison.translation.api;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.translation.api.owned.TextOwner;
import de.splatgames.parison.translation.api.speaker.SpeakerSource;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The id, the extension points and the services of the Translation module, for modules that contribute to it or read
 * its strings.
 *
 * <h2>Usage</h2>
 * A contributing module declares Translation as an optional dependency and an integration with it. It names
 * Translation by its id text, not by {@link #ID}, and creates the integration with a lambda, so its module class never
 * touches this class and still loads when Translation is not installed:
 * {@snippet lang=java id=declareTranslationIntegration :
 * final ModuleId translation = ModuleId.of("core.translation");
 * module.optionalDependency(translation, "^0.2.3")
 *         .integration(translation, () -> new VoicesTranslation());
 * }
 * The integration, which runs only when Translation loaded, contributes to the points of this class:
 * {@snippet lang=java id=contributeExportColumn :
 * spec.contribute(TranslationApi.EXPORT_COLUMNS, new VoiceFileColumn());
 * }
 * The points exist from Translation 0.2.3 on, so the range of the dependency starts there.
 *
 * <h2>Contract</h2>
 * The constants are the points Translation declares; a contribution to them is checked against the declared point and
 * its type when the server loads the modules. A point keeps its major as long as every existing contribution still
 * fits; anything else is a new constant with the next major, see {@link ExtensionPoint}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExportColumn
 */
public final class TranslationApi {

    /**
     * The id of the Translation module, {@code core.translation}.
     *
     * <p>Only code that runs when Translation is present may read it, such as an integration. A module's
     * {@code define} names Translation as {@code ModuleId.of("core.translation")} instead, because reading this
     * constant loads this class, which is missing when Translation is not installed.
     */
    public static final ModuleId ID = ModuleId.of("core.translation");

    /**
     * Columns other modules add to the CSV export of translation tables, {@code core.translation/export-columns@1}.
     *
     * <p>The CSV export writes one column per contribution of a module enabled in the project, after its own
     * columns; see {@link ExportColumn} for what the export asks of a column and what happens when one fails.
     */
    public static final ExtensionPoint<ExportColumn> EXPORT_COLUMNS =
            ExtensionPoint.of(ID, "export-columns", 1, ExportColumn.class);

    /**
     * Documents of other modules that can speak the strings of a table, {@code core.translation/speakers@1}, such as
     * characters.
     *
     * <p>An entry names such a speaker by a {@link SpeakerRef} beside the name it keeps as text; a contribution tells
     * Translation which types can speak and shows a referenced speaker's current name and portrait. See
     * {@link SpeakerSource} for the contract.
     */
    public static final ExtensionPoint<SpeakerSource> SPEAKERS =
            ExtensionPoint.of(ID, "speakers", 1, SpeakerSource.class);

    /**
     * Document types of other modules whose documents have texts in a table, {@code core.translation/text-owners@1},
     * such as the lines of a scene.
     *
     * <p>A contribution lists the texts of a document, and Translation keeps their rows in step with it, whoever
     * changes it. See {@link TextOwner} for the contract.
     */
    public static final ExtensionPoint<TextOwner> TEXT_OWNERS =
            ExtensionPoint.of(ID, "text-owners", 1, TextOwner.class);

    /**
     * The strings of the project's translation tables, {@code core.translation/strings@1}: a key's source text and the
     * state of its translations, as the caller's person may see them.
     *
     * <p>Translation publishes it in version {@code 1.0} from module version 0.2.3 on; a caller asks for it with the
     * range {@code ^1.0}. See {@link TranslationStrings} for what it answers.
     */
    public static final ServiceRef<TranslationStrings> STRINGS =
            ServiceRef.of(ID, "strings", 1, TranslationStrings.class);

    /**
     * References to one string of a translation table, {@code core.translation/string}; see {@link StringRef}. The
     * target id is {@code <table document id>#<entry's stable id>}.
     */
    @NotNull
    public static final ReferenceKind STRING_KIND = ReferenceKind.of(ID, "string",
            LocalizedText.of("Text", Map.of("de", "Text", "ja", "テキスト")));

    /**
     * References from a string to who says it, {@code core.translation/speaker}: a speaker that is a document of
     * another module, such as a character, rather than a name typed in; see {@link SpeakerRef}. The target id is the
     * speaker document's id.
     */
    @NotNull
    public static final ReferenceKind SPEAKER_KIND = ReferenceKind.of(ID, "speaker",
            LocalizedText.of("Speaker", Map.of("de", "Sprecher", "ja", "話者")));

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private TranslationApi() {
    }
}
