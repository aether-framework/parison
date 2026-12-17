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

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.service.Services;
import org.jetbrains.annotations.NotNull;

/**
 * The context of
 * {@link FormatContext#of(Extensions, ProjectDocuments, Services, FormatAssets, DocumentLinks, DecodeBudget)}: six
 * given parts.
 *
 * <p>Instances are immutable and thread-safe as far as the parts are.
 *
 * @param extensions the contributions
 * @param project    the documents
 * @param services   the services
 * @param assets     the files
 * @param documents  the links between documents
 * @param decoding   the budget of decoded memory
 * @author Erik Pförtner
 * @since 0.1.0
 */
record FixedFormatContext(@NotNull Extensions extensions,
                          @NotNull ProjectDocuments project,
                          @NotNull Services services,
                          @NotNull FormatAssets assets,
                          @NotNull DocumentLinks documents,
                          @NotNull DecodeBudget decoding) implements FormatContext {
}
