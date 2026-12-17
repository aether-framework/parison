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
 * Tests of the working language and the project work through `renderView` and the fake host.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { documentType } from "../define/define.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";
import { languageProgress, useDocumentPlaces, usePersonActivities, useProjectWork, useWorkingLanguage } from "./work.ts";

afterEach(() => {
  cleanup();
});

/** The test document type. */
const TABLE = documentType<{ readonly rows: number }>("acme.tables", "table", {
  parse: (content) => content as { readonly rows: number },
});

/**
 * A view that prints the working language and the open work in it.
 *
 * @returns the view
 */
function WorkView(): ReactElement {
  const [language, setLanguage] = useWorkingLanguage();
  const { status, documents } = useProjectWork();
  const open = documents.reduce((sum, document) => {
    const facet = language === null ? null : languageProgress(document, language);
    return sum + (facet === null ? 0 : facet.total - facet.done);
  }, 0);
  return (
    <div>
      <output aria-label="language">{language ?? "none"}</output>
      <output aria-label="work">{`${status}:${documents.length}:${open}`}</output>
      <button onClick={() => setLanguage("ja")}>pick</button>
    </div>
  );
}

describe("working language and project work in renderView", () => {
  test("show the options, and follow the host", async () => {
    const view = await renderView(WorkView, {
      documentType: TABLE,
      content: { rows: 1 },
      workingLanguage: "de",
      projectWork: [
        { module: "acme.tables", type: "table", content: {}, progress: [{ kind: "LANGUAGE", id: "de", done: 1, total: 4 }] },
        { module: "acme.tables", type: "table", content: {}, progress: [{ kind: "LANGUAGE", id: "ja", done: 0, total: 2 }] },
      ],
    });
    expect(view.getByLabelText("language").textContent).toBe("de");
    expect(view.getByLabelText("work").textContent).toBe("ready:3:3");
    await view.user.click(view.getByRole("button", { name: "pick" }));
    expect(view.getByLabelText("language").textContent).toBe("ja");
    expect(view.host.workingLanguage).toBe("ja");
    const second = view.host.server.list()[1]?.id ?? "";
    await act(async () => {
      view.host.server.setProgress(second, [{ kind: "LANGUAGE", id: "ja", done: 2, total: 2 }]);
      await Promise.resolve();
    });
    expect(view.getByLabelText("work").textContent).toBe("ready:3:0");
  });

  test("default to no choice and only the rendered document", async () => {
    const host = createFakeHost();
    const view = await renderView(WorkView, { documentType: TABLE, content: { rows: 1 }, host });
    expect(view.getByLabelText("language").textContent).toBe("none");
    expect(view.getByLabelText("work").textContent).toBe("ready:1:0");
    act(() => host.setWorkingLanguage("fr"));
    expect(view.getByLabelText("language").textContent).toBe("fr");
  });
});

/**
 * A view that prints the person's activities as its module sees them.
 *
 * @returns the view
 */
function ActivitiesView(): ReactElement {
  const activities = usePersonActivities();
  return <output aria-label="activities">{`${activities.status}:${String(activities.chosen)}:${activities.own.join(",")}:${activities.all.length}`}</output>;
}

describe("person activities in renderView", () => {
  test("give the module its own chosen activities, and follow a new choice", async () => {
    const host = createFakeHost({ personActivities: ["acme.tables:review", "acme.maps:paint", "acme.tables:count"] });
    const view = await renderView(ActivitiesView, { documentType: TABLE, content: { rows: 1 }, host });
    expect(view.getByLabelText("activities").textContent).toBe("ready:true:review,count:3");
    act(() => host.setPersonActivities(null));
    expect(view.getByLabelText("activities").textContent).toBe("ready:false::0");
  });
});

/**
 * A view that lists the project's documents with their places where names repeat.
 *
 * @returns the list
 */
function PlacesView(): ReactElement {
  const { documents } = useProjectWork();
  const placeOf = useDocumentPlaces();
  return <output aria-label="places">{documents.map((document) => `${document.name}=${placeOf(document) ?? "-"}`).join(";")}</output>;
}

describe("useDocumentPlaces", () => {
  test("names the place only where a name repeats, ignoring case, with the top as an empty place", async () => {
    const view = await renderView(PlacesView, {
      documentType: TABLE,
      content: { rows: 1 },
      projectWork: [
        { module: "acme.tables", type: "table", content: {}, name: "Harbor", location: "Chapters › 01 Harbor" },
        { module: "acme.maps", type: "map", content: {}, name: "harbor" },
      ],
    });
    expect(view.getByLabelText("places").textContent).toMatch(/^Harbor=Chapters › 01 Harbor;harbor=;[^;]+=-$/);
  });
});
