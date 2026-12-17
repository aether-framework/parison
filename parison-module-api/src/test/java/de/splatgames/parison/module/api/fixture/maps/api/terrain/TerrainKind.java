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

package de.splatgames.parison.module.api.fixture.maps.api.terrain;

import org.jetbrains.annotations.NotNull;

/**
 * A kind of terrain another module adds to the fixture map editor, kept in a sub-package of the fixture API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface TerrainKind {

    /**
     * Returns the label the map editor shows for the kind.
     *
     * @return the label, for example {@code Sand}
     */
    @NotNull
    String label();
}
