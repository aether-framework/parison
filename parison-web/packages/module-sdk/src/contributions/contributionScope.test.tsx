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
 * Tests of what a slot owner gets for a contributor's words and overlays, and of the typing of contributed
 * components: `useContributionT`, the outlet's portal container, and `SlotComponent`.
 *
 * @packageDocumentation
 */

import { act, cleanup, waitFor } from "@testing-library/react";
import type { ReactElement } from "react";
import { createPortal } from "react-dom";
import { afterEach, describe, expect, test } from "vitest";

import { moduleScopeClass } from "../contracts/bundle.ts";
import type { SlotComponent } from "../contracts/slots.ts";
import { defineModule, documentType } from "../define/define.ts";
import { defineMessages, useContributionT } from "../context/i18n.ts";
import { usePortalContainer } from "../shell/portal.ts";
import { contribute, ContributionOutlet, defineSlot, useSlot } from "./slots.ts";
import { renderContribution } from "../testing/renderContribution.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/** The cells of a contributed sheet column, generic in the data the column gathers. */
interface SheetColumnCode<D> {
  /** Gathers the column's data once. */
  readonly useData: () => D;
  /** Renders one cell. */
  readonly Cell: SlotComponent<{ readonly row: string; readonly data: D }>;
}

/** What a sheet column gives the sheet: a title key and its code. */
interface SheetColumn {
  /** A key of the contributor's strings. */
  readonly title: string;
  /**
   * Loads the code.
   *
   * @returns the code
   */
  readonly load: () => Promise<SheetColumnCode<unknown>>;
}

/** A marker a contributor shows, which opens an overlay. */
interface Marker {
  /**
   * Loads the component.
   *
   * @returns the component
   */
  readonly load: () => Promise<() => ReactElement>;
}

declare module "../contracts/slots.ts" {
  interface SlotTypes {
    "acme.sheets/columns@1": SheetColumn;
    "acme.sheets/markers@1": Marker;
  }
}

/** A column whose data is a map: it fits the slot without a cast. */
const ratingCode: SheetColumnCode<ReadonlyMap<string, number>> = {
  useData: () => new Map([["row-1", 4]]),
  Cell: ({ row, data }) => <span>{String(data.get(row) ?? "")}</span>,
};

/** The contributor's strings. */
const ratingMessages = defineMessages({
  en: { column: { rating: "Rating" } },
  de: { column: { rating: "Bewertung" } },
  ja: { column: { rating: "評価" } },
});

/**
 * Opens an overlay through the nearest portal container, as the kit's menus do.
 *
 * @returns the marker and its overlay
 */
function OverlayMarker(): ReactElement {
  const container = usePortalContainer();
  return (
    <span>
      marker
      {container === undefined ? null : createPortal(<div role="dialog" aria-label="marker menu" />, container)}
    </span>
  );
}

/** The contributing module. */
const RATINGS = defineModule({
  id: "acme.ratings",
  views: [],
  messages: ratingMessages,
  contributions: [
    contribute("acme.sheets/columns@1", "rating", { title: "column.rating", load: async () => ratingCode }),
    contribute("acme.sheets/markers@1", "marker", { load: async () => OverlayMarker }),
  ],
});

/** The owner's sheet type. */
const SHEET = documentType<unknown>("acme.sheets", "sheet");

/** The owning module. */
const SHEETS = defineModule({
  id: "acme.sheets",
  views: [],
  slots: [defineSlot("acme.sheets/columns@1"), defineSlot("acme.sheets/markers@1")],
});

/**
 * The owner's header row: one header per contributed column, titled in the contributor's strings.
 *
 * @returns the headers
 */
function Headers(): ReactElement {
  const t = useContributionT();
  const columns = useSlot("acme.sheets/columns@1");
  return (
    <ul>
      {columns.map((column) => (
        <li key={column.key}>{t(column, column.value.title)}</li>
      ))}
      {columns.map((column) => (
        <li key={`${column.key} missing`}>{t(column, "column.nothing")}</li>
      ))}
    </ul>
  );
}

describe("useContributionT", () => {
  test("translates a contributor's key in its own strings, in the interface language, outside its components", async () => {
    const view = await renderView(Headers, { documentType: SHEET, content: {}, module: SHEETS, modules: [RATINGS], language: "de" });

    expect(view.getAllByRole("listitem").map((item) => item.textContent)).toEqual(["Bewertung", "column.nothing"]);

    act(() => view.host.setLanguage("ja"));
    expect(view.getAllByRole("listitem")[0]?.textContent).toBe("評価");
  });

  test("gives the key back for a module whose strings the host does not know", async () => {
    const silent = defineModule({
      id: "acme.silent",
      views: [],
      contributions: [contribute("acme.sheets/columns@1", "quiet", { title: "column.quiet", load: async () => ratingCode })],
    });
    const view = await renderView(Headers, { documentType: SHEET, content: {}, module: SHEETS, modules: [silent] });

    expect(view.getAllByRole("listitem")[0]?.textContent).toBe("column.quiet");
  });
});

describe("ContributionOutlet's overlays", () => {
  test("portal into an element at the end of the page in the contributor's scope, not the host's", async () => {
    const view = await renderContribution(RATINGS, "acme.sheets/markers@1", "marker", {
      modules: [SHEETS],
      render: (marker) => (
        <>
          <ContributionOutlet contribution={marker} load={marker.value.load} props={{}} />
          <ContributionOutlet contribution={marker} load={marker.value.load} props={{}} />
        </>
      ),
    });

    const menus = await view.findAllByRole("dialog", { name: "marker menu" });
    expect(menus).toHaveLength(2);
    const containers = new Set(menus.map((menu) => menu.parentElement));
    expect(containers.size).toBe(1);
    const container = menus[0]?.parentElement;
    expect(container?.className).toBe(moduleScopeClass("acme.ratings"));
    expect(container?.dataset["parisonOverlays"]).toBe("acme.ratings");
    expect(container?.parentElement).toBe(document.body);
    expect(container?.closest(`.${moduleScopeClass("acme.sheets")}`)).toBeNull();

    view.unmount();
    await waitFor(() => expect(document.querySelector('[data-parison-overlays="acme.ratings"]')).toBeNull());
  });
});

describe("SlotComponent", () => {
  test("lets a column of any data type fill a slot typed with unknown data, and the owner renders its cells", async () => {
    /**
     * The owner's grid: runs each column's data hook once and hands it to every cell.
     *
     * @returns the grid
     */
    function Grid(): ReactElement {
      const columns = useSlot("acme.sheets/columns@1");
      return (
        <div>
          {columns.map((column) => (
            <ContributionOutlet
              key={column.key}
              contribution={column}
              load={async () => {
                const code = await column.value.load();
                return function Column(): ReactElement {
                  const data = code.useData();
                  return <code.Cell row="row-1" data={data} />;
                };
              }}
              props={{}}
            />
          ))}
        </div>
      );
    }
    const view = await renderView(Grid, { documentType: SHEET, content: {}, module: SHEETS, modules: [RATINGS] });

    expect(await view.findByText("4")).toBeTruthy();
  });
});
