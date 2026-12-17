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

import { ErrorMessage, Loading, relativeTime } from "@parison/ui";
import { Bot } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { agentKeys, getProjectAgents, type ProjectAgent } from "@/api/agents";
import type { Project } from "@/api/types";
import { invalidate, useResource } from "@/data/resource";
import { Empty, PlainList, Section } from "@/routes/project/places/parts";

/**
 * The properties of {@link ProjectAgentsSection}.
 */
export interface ProjectAgentsSectionProps {
  /** The project. */
  readonly project: Project;
}

/**
 * The agents working in the project, for every member: who each is, whose it is, how it appears, how its changes
 * land and when it last worked.
 *
 * @remarks
 * It answers a member's question "which AI assistants work here, and for whom?". An agent is listed while its person
 * reaches the project and gave it this project, newest first. Nothing about its keys or about what exactly it may
 * reach is shown: that is its person's business, and the project's own limits for agents stand in the section below.
 * A server that does not list a project's agents leaves the section out.
 *
 * @param props - the project
 * @returns the section, or nothing
 */
export function ProjectAgentsSection({ project }: ProjectAgentsSectionProps): ReactElement | null {
  const { t } = useTranslation();
  const agents = useResource(agentKeys.projectAgents(project.id), () => getProjectAgents(project.id));
  if (agents.data === null) {
    return null;
  }
  return (
    <Section title={t("agents.project.title")} mark={<Bot aria-hidden className="size-4 text-text-secondary" />}
      count={agents.data?.length} hint={t("agents.project.hint")}>
      {agents.status === "loading" ? <Loading /> : null}
      {agents.status === "error" ? <ErrorMessage error={agents.error} onRetry={() => invalidate(agentKeys.projectAgents(project.id))} /> : null}
      {agents.data?.length === 0 ? <Empty title={t("agents.project.none")} hint={t("agents.project.noneHint")} /> : null}
      {agents.data === undefined || agents.data.length === 0 ? null : (
        <PlainList>
          {agents.data.map((agent) => <AgentLine key={agent.id} agent={agent} />)}
        </PlainList>
      )}
    </Section>
  );
}

/**
 * One agent of the project: its name and its person first, then how it appears, how its changes land, the client it
 * signed in with and when it last worked.
 *
 * @param props - the agent
 * @returns the row
 */
function AgentLine({ agent }: { agent: ProjectAgent }): ReactElement {
  const { t, i18n } = useTranslation();
  const person = agent.person.displayName;
  const facts = [
    agent.ownParticipant ? t("agents.project.appearsOwn", { name: agent.name, person }) : t("agents.project.appearsBadge", { person }),
    t(`agents.mode.${agent.mode}.name`),
    t("agents.project.client", { client: agent.clientName }),
    agent.lastUsed == null ? t("agents.row.neverWorked") : t("agents.row.lastWorked", { when: relativeTime(agent.lastUsed, i18n.language) }),
  ];
  return (
    <li className="flex flex-col gap-0.5 py-2.5">
      <p className="flex flex-wrap items-baseline gap-x-2 text-ui">
        <span className="font-medium">{agent.name}</span>
        <span className="text-text-secondary">{t("agents.project.whose", { person })}</span>
      </p>
      <p className="text-caption text-pretty text-text-secondary">{facts.join(" · ")}</p>
    </li>
  );
}
