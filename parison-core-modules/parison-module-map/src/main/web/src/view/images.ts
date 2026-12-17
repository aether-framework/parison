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

/**
 * The decoded images of a map's files, read in one go through the SDK.
 *
 * @packageDocumentation
 */

import { useAssetBitmaps } from "@parison/module-sdk";
import { useMemo } from "react";

import type { FileRef } from "../model/head.ts";
import { fileKey } from "../model/scene.ts";

/** The images of files, as far as they are there. */
export interface ImageLookup {
  /**
   * Looks up a file's image; another function whenever an image arrives or changes.
   *
   * @param ref - the file
   * @returns the image, or `null` while it loads or when there is none
   */
  readonly image: (ref: FileRef) => ImageBitmap | null;
  /** Whether an image is still on its way. */
  readonly loading: boolean;
}

/**
 * Returns a lookup of the decoded images of files, which changes identity whenever one of them arrives or changes.
 *
 * @remarks
 * The bitmaps belong to the SDK: they are drawn, never closed or kept beyond the component. Hand what this returns
 * to the renderer in a layout effect of the same component, so it holds the new images before the old ones go.
 *
 * @param files - the files, each once
 * @returns a function that looks up a file's image, `null` while it loads or when it is missing
 */
export function useImages(files: readonly FileRef[]): (ref: FileRef) => ImageBitmap | null {
  return useImageLookup(files).image;
}

/**
 * Returns a lookup of the decoded images of files, as {@link useImages} does, and whether one is still on its way.
 *
 * @param files - the files, each once
 * @returns the lookup
 */
export function useImageLookup(files: readonly FileRef[]): ImageLookup {
  const bitmaps = useAssetBitmaps(files);
  return useMemo(() => {
    const byKey = new Map<string, ImageBitmap>();
    for (const ref of files) {
      const state = bitmaps.get(ref);
      if (state.status === "available") {
        byKey.set(fileKey(ref), state.bitmap);
      }
    }
    return { image: (ref: FileRef) => byKey.get(fileKey(ref)) ?? null, loading: files.some((ref) => bitmaps.get(ref).status === "loading") };
  }, [files, bitmaps]);
}
