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


package de.splatgames.parison.npc.api.rig;

/**
 * Where one frame sits on a sheet, in pixels.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param x      the left edge
 * @param y      the top edge
 * @param width  the width
 * @param height the height
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FrameRect(int x, int y, int width, int height) {
}
