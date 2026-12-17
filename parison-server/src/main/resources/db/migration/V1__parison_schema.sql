--
-- Copyright (c) 2026 Splatgames.de Software and Contributors
--
-- Licensed under the Apache License, Version 2.0 (the "License");
-- you may not use this file except in compliance with the License.
-- You may obtain a copy of the License at
--
--     http://www.apache.org/licenses/LICENSE-2.0
--
-- Unless required by applicable law or agreed to in writing, software
-- distributed under the License is distributed on an "AS IS" BASIS,
-- WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
-- See the License for the specific language governing permissions and
-- limitations under the License.
--

-- The schema of Parison: every table, view and index the server keeps, written once for PostgreSQL and for H2 in
-- PostgreSQL mode. What differs between the two databases (the tables of the authorization server and the collation of
-- two text columns read in byte order) follows in each vendor's V1.1.
--
-- Conventions that hold throughout:
-- * Ids are UUIDs chosen by the server; version columns carry the optimistic lock of a row.
-- * Times are TIMESTAMP WITH TIME ZONE; text that holds JSON is compact JSON in a TEXT column.
-- * name_key columns hold a name in NFC with its case folded: names are compared and kept unique by them.
-- * project_id without a foreign key marks a log or index whose rows go with their document, or outlive their
--   project on purpose; a foreign key there would make every project deletion scan the table.
-- * agent_connection_id, agent_name and agent_call_id name the agent connection that wrote a row, the agent's name as
--   it was then and its tool call, next to the person in the row's own column; NULL when a person wrote it. They have
--   no foreign key: the rows outlive the connection, and the name keeps saying who it was.
-- * A foreign key on a column with an index of its own is added after that index, so that H2 lets the index serve the
--   key and creates no second one.
-- * A table named trashed_<table> holds copies of the rows of <table> that a deletion removed, so the deletion can be
--   undone with the same ids and versions; its rows go with the deletion.

-- =====================================================================================================================
-- Accounts
-- =====================================================================================================================

-- An account. state is INVITED (it exists, its person has not chosen how to sign in), ACTIVE or DISABLED. An invited
-- account has no password yet, and an account that signs in only through a provider never gets one, so the hash may be
-- absent. external_id is the account's id in a directory that provisions accounts, unique where present. email is the
-- address invitations, reset links and notices are sent to, in lower case so that one address names one account;
-- absent for people without one. administrator_provider names the sign-in provider whose administrator group granted
-- the server administration, so only that provider takes it back when the person leaves the group, and never an
-- administration granted in Parison. first_welcomed_at is when the person was first welcomed on the server (after
-- setup, joining or a first sign-in through a provider), NULL until then; it decides whether the first screen is shown
-- instead of the last project.
CREATE TABLE app_user (
    id                      UUID                     PRIMARY KEY,
    username                VARCHAR(32)              NOT NULL,
    display_name            VARCHAR(100)             NOT NULL,
    password_hash           VARCHAR(255),
    administrator           BOOLEAN                  NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    version                 BIGINT                   NOT NULL,
    state                   VARCHAR(16)              NOT NULL,
    external_id             VARCHAR(255),
    last_sign_in_at         TIMESTAMP WITH TIME ZONE,
    email                   VARCHAR(254),
    administrator_provider  VARCHAR(64),
    first_welcomed_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_app_user_username UNIQUE (username),
    CONSTRAINT uq_app_user_external_id UNIQUE (external_id),
    CONSTRAINT uq_app_user_email UNIQUE (email)
);

-- A personal API token. Only the SHA-256 hash of the token is stored; the prefix helps people recognize it.
CREATE TABLE api_token (
    id            UUID                     PRIMARY KEY,
    user_id       UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    name          VARCHAR(100)             NOT NULL,
    token_hash    CHAR(64)                 NOT NULL,
    token_prefix  VARCHAR(16)              NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    last_used_at  TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_api_token_hash UNIQUE (token_hash)
);

CREATE INDEX ix_api_token_user ON api_token (user_id);

-- A one-time link: an invitation, a password reset, or a recovery printed on the host. Only the SHA-256 hash of the
-- token is stored. A link ends when it is used or canceled (a newer link of the same purpose cancels the older one),
-- or when it expires.
CREATE TABLE account_link (
    id           UUID                     PRIMARY KEY,
    user_id      UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    purpose      VARCHAR(16)              NOT NULL,
    token_hash   CHAR(64)                 NOT NULL,
    created_by   UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    created_via  VARCHAR(16)              NOT NULL,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at      TIMESTAMP WITH TIME ZONE,
    canceled_at  TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_account_link_hash UNIQUE (token_hash)
);

CREATE INDEX ix_account_link_user ON account_link (user_id, purpose);

-- The security log: append-only, newest last. Accounts are named by id and by the username they had at the time,
-- without foreign keys, so an entry outlives its account and writing one never waits for a lock on an account.
-- The details are a compact JSON object of short texts; they never hold a secret.
CREATE TABLE security_event (
    id                BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    occurred_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    kind              VARCHAR(48)              NOT NULL,
    via               VARCHAR(16)              NOT NULL,
    actor_id          UUID,
    actor_username    VARCHAR(32),
    subject_id        UUID,
    subject_username  VARCHAR(32),
    address           VARCHAR(64),
    user_agent        VARCHAR(256),
    details           TEXT                     NOT NULL
);

CREATE INDEX ix_security_event_subject ON security_event (subject_id, id);
CREATE INDEX ix_security_event_actor ON security_event (actor_id, id);
CREATE INDEX ix_security_event_kind ON security_event (kind, id);
CREATE INDEX ix_security_event_time ON security_event (occurred_at);

-- Server settings changed in the interface or on the host: one text value per name. Secrets are stored encrypted.
-- The rows named lock.* hold no setting; a transaction locks one to run a check-then-change alone, so they exist from
-- the start.
CREATE TABLE server_setting (
    name           VARCHAR(64)              PRIMARY KEY,
    setting_value  TEXT                     NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by     UUID
);

INSERT INTO server_setting (name, setting_value, updated_at) VALUES ('lock.setup', '-', CURRENT_TIMESTAMP);
INSERT INTO server_setting (name, setting_value, updated_at) VALUES ('lock.administrators', '-', CURRENT_TIMESTAMP);

-- The tables of Spring Session JDBC: the browser sessions, indexed by the username of the signed-in person.
CREATE TABLE spring_session (
    primary_id             CHAR(36)      NOT NULL,
    session_id             CHAR(36)      NOT NULL,
    creation_time          BIGINT        NOT NULL,
    last_access_time       BIGINT        NOT NULL,
    max_inactive_interval  INT           NOT NULL,
    expiry_time            BIGINT        NOT NULL,
    principal_name         VARCHAR(100),
    CONSTRAINT spring_session_pk PRIMARY KEY (primary_id)
);

CREATE UNIQUE INDEX spring_session_ix1 ON spring_session (session_id);
CREATE INDEX spring_session_ix2 ON spring_session (expiry_time);
CREATE INDEX spring_session_ix3 ON spring_session (principal_name);

CREATE TABLE spring_session_attributes (
    session_primary_id  CHAR(36)      NOT NULL,
    attribute_name      VARCHAR(200)  NOT NULL,
    attribute_bytes     BYTEA         NOT NULL,
    CONSTRAINT spring_session_attributes_pk PRIMARY KEY (session_primary_id, attribute_name),
    CONSTRAINT spring_session_attributes_fk FOREIGN KEY (session_primary_id)
        REFERENCES spring_session (primary_id) ON DELETE CASCADE
);

-- =====================================================================================================================
-- Second factors: an authenticator app (TOTP), recovery codes, and passkeys (WebAuthn)
-- =====================================================================================================================

-- The authenticator app of an account: its shared secret, sealed with the server's secret key, and the last time
-- step a code was accepted for, so a code works once.
CREATE TABLE totp_secret (
    user_id     UUID                     PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    secret      TEXT                     NOT NULL,
    last_step   BIGINT                   NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

-- The recovery codes of an account: only a salted hash of each is stored; a used code keeps its row with used_at.
CREATE TABLE recovery_code (
    id          UUID                     PRIMARY KEY,
    user_id     UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    code_hash   VARCHAR(200)             NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at     TIMESTAMP WITH TIME ZONE
);

CREATE INDEX ix_recovery_code_user ON recovery_code (user_id);

-- When an account that must use a second factor was first asked for one; its grace period runs from there.
CREATE TABLE second_factor_due (
    user_id   UUID                     PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    asked_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

-- The tables of Spring Security's WebAuthn JDBC repositories, with the columns its queries use. A user entity is
-- named by the account's username, which never changes, and goes with the account.
CREATE TABLE user_entities (
    id            VARCHAR(1000) NOT NULL PRIMARY KEY,
    name          VARCHAR(32)   NOT NULL REFERENCES app_user (username) ON DELETE CASCADE,
    display_name  VARCHAR(200),
    CONSTRAINT uq_user_entities_name UNIQUE (name)
);

-- One passkey: its public key and what the authenticator said about it at registration.
CREATE TABLE user_credentials (
    credential_id                 VARCHAR(1000) NOT NULL PRIMARY KEY,
    user_entity_user_id           VARCHAR(1000) NOT NULL REFERENCES user_entities (id) ON DELETE CASCADE,
    public_key                    BYTEA         NOT NULL,
    signature_count               BIGINT,
    uv_initialized                BOOLEAN,
    backup_eligible               BOOLEAN       NOT NULL,
    authenticator_transports      VARCHAR(1000),
    public_key_credential_type    VARCHAR(100),
    backup_state                  BOOLEAN       NOT NULL,
    attestation_object            BYTEA,
    attestation_client_data_json  BYTEA,
    created                       TIMESTAMP,
    last_used                     TIMESTAMP,
    label                         VARCHAR(1000) NOT NULL
);

CREATE INDEX ix_user_credentials_user ON user_credentials (user_entity_user_id);

-- =====================================================================================================================
-- Sign-in providers
-- =====================================================================================================================

-- One sign-in provider. The key names it in addresses and in group mappings and never changes. The client secret is
-- sealed with the server's secret key. The endpoints are resolved when the provider is saved (from the provider's
-- discovery document, or from the fixed addresses of its type), so a typo fails in the form, not at sign-in.
-- checks_second_factor says whether the provider checks a second factor itself: then its ID token must say so (an amr
-- or acr value among second_factor_values, one per line, or the defaults when empty) and Parison asks for no second
-- factor of its own; otherwise Parison asks for the person's own second factor after the provider's sign-in, as after
-- a password.
CREATE TABLE sign_in_provider (
    id                    UUID                     PRIMARY KEY,
    provider_key          VARCHAR(64)              NOT NULL,
    type                  VARCHAR(16)              NOT NULL,
    label                 VARCHAR(60)              NOT NULL,
    icon                  VARCHAR(32)              NOT NULL,
    enabled               BOOLEAN                  NOT NULL,
    issuer                VARCHAR(500)             NOT NULL,
    client_id             VARCHAR(255)             NOT NULL,
    client_secret         TEXT,
    authorization_uri     VARCHAR(1000)            NOT NULL,
    token_uri             VARCHAR(1000)            NOT NULL,
    jwk_set_uri           VARCHAR(1000),
    user_info_uri         VARCHAR(1000),
    end_session_uri       VARCHAR(1000),
    iss_parameter         BOOLEAN                  NOT NULL,
    tenant                VARCHAR(100),
    allowed_tenants       VARCHAR(2000),
    guild_id              VARCHAR(32),
    required_role         VARCHAR(32),
    allow_new_accounts    BOOLEAN                  NOT NULL,
    allowed_domains       VARCHAR(2000),
    required_group        VARCHAR(256),
    groups_claim          VARCHAR(100),
    remove_on_loss        BOOLEAN                  NOT NULL,
    administrator_group   VARCHAR(256),
    provider_logout       BOOLEAN                  NOT NULL,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    version               BIGINT                   NOT NULL,
    checks_second_factor  BOOLEAN                  DEFAULT FALSE NOT NULL,
    second_factor_values  VARCHAR(500),
    CONSTRAINT uq_sign_in_provider_key UNIQUE (provider_key)
);

-- A provider account connected to a Parison account, named by the provider's issuer and its subject, never by an
-- email address. One provider account belongs to one Parison account, and a Parison account connects at most one
-- account of each provider. The name is how the person is called there (an address or a user name), shown to them.
CREATE TABLE user_identity (
    id              UUID                     PRIMARY KEY,
    user_id         UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    provider_id     UUID                     NOT NULL REFERENCES sign_in_provider (id) ON DELETE CASCADE,
    issuer          VARCHAR(500)             NOT NULL,
    subject         VARCHAR(255)             NOT NULL,
    name            VARCHAR(254),
    linked_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    last_sign_in_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_user_identity UNIQUE (provider_id, issuer, subject),
    CONSTRAINT uq_user_identity_account UNIQUE (provider_id, user_id)
);

CREATE INDEX ix_user_identity_user ON user_identity (user_id);

-- A provider account that was taken from a person removed from the studio. It cannot create a new account on its
-- own; deleting the account forgets it.
CREATE TABLE departed_identity (
    id           UUID                     PRIMARY KEY,
    user_id      UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    provider_id  UUID                     NOT NULL REFERENCES sign_in_provider (id) ON DELETE CASCADE,
    issuer       VARCHAR(500)             NOT NULL,
    subject      VARCHAR(255)             NOT NULL,
    departed_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX ix_departed_identity_subject ON departed_identity (provider_id, subject);

-- A browser sign-in through a provider, so the provider's back-channel logout can end it. The browser's session
-- carries the row's id; the provider names the sign-in by its session id (sid) or by the person's subject.
CREATE TABLE provider_session (
    id           UUID                     PRIMARY KEY,
    provider_id  UUID                     NOT NULL REFERENCES sign_in_provider (id) ON DELETE CASCADE,
    user_id      UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    subject      VARCHAR(255)             NOT NULL,
    sid          VARCHAR(255),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX ix_provider_session_subject ON provider_session (provider_id, subject);
CREATE INDEX ix_provider_session_sid ON provider_session (provider_id, sid);

-- The last test sign-in of each provider: what the provider said about the administrator who tried it, as the
-- administrator saw it, never a token. A new test replaces it; removing the provider removes it.
CREATE TABLE provider_test_result (
    provider_id    UUID                     PRIMARY KEY REFERENCES sign_in_provider (id) ON DELETE CASCADE,
    tested_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    tested_by_id   UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    tested_by_name VARCHAR(100)             NOT NULL,
    result         TEXT                     NOT NULL
);

-- =====================================================================================================================
-- Organizations and teams
-- =====================================================================================================================

-- An organization, such as a studio. Its slug names it in addresses and never changes; its name may.
CREATE TABLE organization (
    id          UUID                     PRIMARY KEY,
    slug        VARCHAR(40)              NOT NULL,
    name        VARCHAR(100)             NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    version     BIGINT                   NOT NULL,
    CONSTRAINT uq_organization_slug UNIQUE (slug)
);

-- A person in an organization: OWNER manages it, MEMBER belongs to it. Every team member is also an organization
-- member.
CREATE TABLE organization_member (
    id               UUID                     PRIMARY KEY,
    organization_id  UUID                     NOT NULL REFERENCES organization (id) ON DELETE CASCADE,
    user_id          UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    role             VARCHAR(16)              NOT NULL,
    added_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_organization_member UNIQUE (organization_id, user_id)
);

CREATE INDEX ix_organization_member_user ON organization_member (user_id);

-- A team inside an organization. Its name is unique in the organization regardless of case, checked on name_key.
-- suggested_activities (a JSON array of <module>:<activity>) and suggested_language (a language tag) are what the team
-- suggests everybody it gives access to will do; both NULL for no suggestion. Like a member's suggestion, it is shown
-- to the person and never applied without them.
CREATE TABLE team (
    id                    UUID                     PRIMARY KEY,
    organization_id       UUID                     NOT NULL REFERENCES organization (id) ON DELETE CASCADE,
    name                  VARCHAR(100)             NOT NULL,
    name_key              VARCHAR(100)             NOT NULL,
    description           VARCHAR(200),
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    version               BIGINT                   NOT NULL,
    suggested_activities  TEXT,
    suggested_language    VARCHAR(35),
    CONSTRAINT uq_team_name UNIQUE (organization_id, name_key)
);

-- A person in a team. A membership a sign-in provider keeps in step with its groups names the provider and the
-- group; one added by hand names neither and is never removed by the provider.
CREATE TABLE team_member (
    id             UUID                     PRIMARY KEY,
    team_id        UUID                     NOT NULL REFERENCES team (id) ON DELETE CASCADE,
    user_id        UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    managed_by     VARCHAR(64),
    managed_group  VARCHAR(256),
    added_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_team_member UNIQUE (team_id, user_id)
);

CREATE INDEX ix_team_member_user ON team_member (user_id);

-- A group of a sign-in provider whose members belong to a team. The provider is named by its key.
CREATE TABLE team_group (
    id          UUID          PRIMARY KEY,
    team_id     UUID          NOT NULL REFERENCES team (id) ON DELETE CASCADE,
    provider    VARCHAR(64)   NOT NULL,
    group_name  VARCHAR(256)  NOT NULL,
    CONSTRAINT uq_team_group UNIQUE (provider, group_name, team_id)
);

CREATE INDEX ix_team_group_team ON team_group (team_id);

-- =====================================================================================================================
-- Projects and the people in them
-- =====================================================================================================================

-- A project. It belongs to an organization, or, without one, to the people who own it; an organization that still
-- has projects cannot be deleted. updated_by is who last changed the project itself (name, modules). description is
-- what the project is, in one line. path_limits_lifted_at and path_limits_lifted_by say when and by whom the depth and
-- length limits for exported paths were lifted, NULL while they apply. agents_enabled says whether agents may work in
-- the project at all.
CREATE TABLE project (
    id                     UUID                     PRIMARY KEY,
    name                   VARCHAR(100)             NOT NULL,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    version                BIGINT                   NOT NULL,
    updated_by             UUID,
    description            VARCHAR(200),
    organization_id        UUID,
    path_limits_lifted_at  TIMESTAMP WITH TIME ZONE,
    path_limits_lifted_by  UUID,
    agents_enabled         BOOLEAN                  DEFAULT TRUE NOT NULL,
    agent_connection_id    UUID,
    agent_name             VARCHAR(128),
    agent_call_id          UUID,
    CONSTRAINT fk_project_updated_by FOREIGN KEY (updated_by) REFERENCES app_user (id) ON DELETE SET NULL,
    CONSTRAINT fk_project_path_limits_lifted_by
        FOREIGN KEY (path_limits_lifted_by) REFERENCES app_user (id) ON DELETE SET NULL
);

CREATE INDEX ix_project_organization ON project (organization_id);
ALTER TABLE project ADD CONSTRAINT fk_project_organization FOREIGN KEY (organization_id) REFERENCES organization (id);

-- A module a project uses. A module is enabled at most once per project.
CREATE TABLE project_module (
    id          UUID                     PRIMARY KEY,
    project_id  UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    module_id   VARCHAR(64)              NOT NULL,
    enabled_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_project_module UNIQUE (project_id, module_id)
);

-- A person's direct role in a project. suggested_activities (a compact JSON array of qualified activity ids) and
-- suggested_language are what the person who added the member suggested they would do; the member's own choice lives
-- in their profile. access_until is the last day the membership gives access, inclusive: it ends once that day is over
-- (in UTC); NULL for a membership without an end. The notice to the project's owners is sent once, a few days before
-- the end.
CREATE TABLE project_member (
    id                     UUID                     PRIMARY KEY,
    project_id             UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    user_id                UUID                     NOT NULL,
    role                   VARCHAR(16)              NOT NULL,
    suggested_activities   TEXT,
    suggested_language     VARCHAR(35),
    access_until           DATE,
    access_notice_sent_at  TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_project_member UNIQUE (project_id, user_id)
);

CREATE INDEX ix_project_member_user ON project_member (user_id);
ALTER TABLE project_member ADD FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE;
CREATE INDEX ix_project_member_access_until ON project_member (access_until);

-- A team's role in a project of its organization.
CREATE TABLE team_project (
    id          UUID         PRIMARY KEY,
    team_id     UUID         NOT NULL REFERENCES team (id) ON DELETE CASCADE,
    project_id  UUID         NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    role        VARCHAR(16)  NOT NULL,
    CONSTRAINT uq_team_project UNIQUE (team_id, project_id)
);

CREATE INDEX ix_team_project_project ON team_project (project_id);

-- Every way a person reaches a project, one row per way: a direct membership, a team's role, or owning the
-- organization the project belongs to (which counts as OWNER). A person's role is the highest of their rows.
CREATE VIEW project_access AS
    SELECT m.project_id AS project_id, m.user_id AS user_id, m.id AS source_id, m.role AS role,
           'DIRECT' AS source
    FROM project_member m
    UNION ALL
    SELECT tp.project_id, tm.user_id, tp.id, tp.role, 'TEAM'
    FROM team_project tp JOIN team_member tm ON tm.team_id = tp.team_id
    UNION ALL
    SELECT p.id, om.user_id, om.id, 'OWNER', 'ORGANIZATION'
    FROM project p JOIN organization_member om ON om.organization_id = p.organization_id AND om.role = 'OWNER';

-- What a way into a project may do with one module: NONE, READ or CHANGE. A rule attaches to the way a person reaches
-- the project, a direct membership (source_kind DIRECT, source_id the project_member row) or a team's role in it
-- (source_kind TEAM, source_id the team_project row), so a narrowing travels with the role it narrows. The way rows
-- live in two tables, so there is no foreign key to them; whatever deletes a way deletes its rules.
CREATE TABLE module_rule (
    id           UUID                     PRIMARY KEY,
    project_id   UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    source_kind  VARCHAR(16)              NOT NULL,
    source_id    UUID                     NOT NULL,
    module_id    VARCHAR(64)              NOT NULL,
    access       VARCHAR(16)              NOT NULL,
    changed_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    changed_by   UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    CONSTRAINT uq_module_rule UNIQUE (project_id, source_kind, source_id, module_id)
);

-- The values of one scope a module declares, such as its languages, that a way may change: values_json is a sorted
-- JSON array of strings. Scope rules narrow changes only; reading is not narrowed by them.
CREATE TABLE scope_rule (
    id           UUID                     PRIMARY KEY,
    project_id   UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    source_kind  VARCHAR(16)              NOT NULL,
    source_id    UUID                     NOT NULL,
    module_id    VARCHAR(64)              NOT NULL,
    scope_id     VARCHAR(64)              NOT NULL,
    values_json  TEXT                     NOT NULL,
    changed_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    changed_by   UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    CONSTRAINT uq_scope_rule UNIQUE (project_id, source_kind, source_id, module_id, scope_id)
);

-- The project's languages: a compact JSON array of BCP 47 tags in the order people see them, and the source language
-- among them. A project without a row has no languages.
CREATE TABLE project_language_set (
    project_id       UUID                     PRIMARY KEY REFERENCES project (id) ON DELETE CASCADE,
    source_language  VARCHAR(35),
    languages        TEXT                     NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by       UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    version          BIGINT                   NOT NULL
);

-- A person's profile in a project. activities is a compact JSON array of qualified activity ids, NULL while the
-- person has not chosen; resume is the latest resume point as compact JSON; onboarding_asked lists the activity ids
-- onboarding already asked about, and onboarding_asked_modules (a JSON array of module ids, NULL for none) the modules
-- whose onboarding questions the person has been shown, so a module turned on later is asked about once.
CREATE TABLE project_profile (
    id                        UUID                     PRIMARY KEY,
    project_id                UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    user_id                   UUID                     NOT NULL,
    activities                TEXT,
    resume                    TEXT,
    resume_at                 TIMESTAMP WITH TIME ZONE,
    onboarding_completed_at   TIMESTAMP WITH TIME ZONE,
    onboarding_asked          TEXT                     NOT NULL,
    updated_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    version                   BIGINT                   NOT NULL,
    onboarding_asked_modules  TEXT,
    CONSTRAINT uq_project_profile UNIQUE (project_id, user_id)
);

CREATE INDEX ix_project_profile_user ON project_profile (user_id);
ALTER TABLE project_profile ADD FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE;

-- When a person visits a project, and what changed since their previous visit: one row per person and project, moved
-- forward in place. A visit is a run of requests with no gap longer than the server's session gap between them:
-- started_at is where the current visit began, last_seen_at its latest request, and previous_visit_at the end of the
-- visit before it, NULL on the first visit. The previous visit stays the same for the whole current visit, so a
-- screen and its reload agree on what is new.
CREATE TABLE project_visit (
    id                 UUID                     PRIMARY KEY,
    project_id         UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    user_id            UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    started_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    last_seen_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    previous_visit_at  TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_project_visit UNIQUE (project_id, user_id)
);

CREATE INDEX ix_project_visit_user ON project_visit (user_id);

-- One export of a project as an archive, append-only. The token name is copied, so the row still reads after the
-- token is revoked; formats is a compact JSON object with the format used per document type.
CREATE TABLE project_export (
    id           UUID                     PRIMARY KEY,
    project_id   UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    user_id      UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    via_token    BOOLEAN                  NOT NULL,
    token_name   VARCHAR(100),
    formats      TEXT                     NOT NULL,
    exported_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

-- Newest exports of one project, and of every project for administrators; both read backwards in time.
CREATE INDEX ix_project_export_project_time ON project_export (project_id, exported_at, id);
CREATE INDEX ix_project_export_time ON project_export (exported_at, id);

-- The export settings of a project: formats is a compact JSON object with a list of format names per document type,
-- keyed <module>:<type>; an empty list exports only Parison's own data for the type. A project without a row exports
-- each type in the first format of its own module; a request may still name formats for one export.
CREATE TABLE project_export_profile (
    project_id   UUID                     PRIMARY KEY REFERENCES project (id) ON DELETE CASCADE,
    formats      TEXT                     NOT NULL,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by   UUID                     REFERENCES app_user (id) ON DELETE SET NULL
);

-- =====================================================================================================================
-- The project's tree: folders, documents and their parts
-- =====================================================================================================================

-- A folder. parent_id NULL means the top of the project. Names are unique per parent across folders, documents and
-- files, which a unique index cannot express across tables, so the service checks it while it holds the project's
-- lock. view_restricted and change_restricted say whether the rows of folder_rule limit who sees or changes the folder
-- and everything below it; a restriction without rows leaves it to the project's owners and administrators. The
-- cascade on parent_id only serves deleting a whole project: the service never deletes a folder that still holds
-- anything.
CREATE TABLE folder (
    id                   UUID                     PRIMARY KEY,
    project_id           UUID                     NOT NULL,
    parent_id            UUID                     REFERENCES folder (id) ON DELETE CASCADE,
    name                 VARCHAR(100)             NOT NULL,
    name_key             VARCHAR(400)             NOT NULL,
    view_restricted      BOOLEAN                  NOT NULL,
    change_restricted    BOOLEAN                  NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by           UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    version              BIGINT                   NOT NULL,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID
);

CREATE INDEX ix_folder_project ON folder (project_id);
ALTER TABLE folder ADD FOREIGN KEY (project_id) REFERENCES project (id) ON DELETE CASCADE;
CREATE INDEX ix_folder_parent_key ON folder (parent_id, name_key);

-- Who may see (scope VIEW) or change (scope CHANGE) a restricted folder: a team (principal_kind TEAM) or a person
-- (USER). Rules only narrow what the project role allows.
CREATE TABLE folder_rule (
    id              UUID         PRIMARY KEY,
    folder_id       UUID         NOT NULL REFERENCES folder (id) ON DELETE CASCADE,
    scope           VARCHAR(8)   NOT NULL,
    principal_kind  VARCHAR(8)   NOT NULL,
    principal_id    UUID         NOT NULL,
    CONSTRAINT uq_folder_rule UNIQUE (folder_id, scope, principal_kind, principal_id)
);

-- A document of a module in a project, in a folder or at the top (folder_id NULL). The content is the module's data
-- as compact JSON, in the data version stored next to it. updated_by is who last changed it, NULL for the server
-- itself. progress and work are what the module reported for the content (compact JSON arrays of progress facets and
-- of work queue counts), NULL until they are computed.
--
-- A document stored in parts keeps its head in content and every part in document_part; head_revision is the
-- document version of the save that last changed the head, the head's revision for per-part concurrency. A client may
-- name each save with an id it chose: save_id and save_version are the id of the save that produced the current
-- version and that version, so once anything else raises the version the pair no longer matches and the id counts as
-- absent; head_save_id is the id of the save that last wrote the head. A client that never got the answer to a save
-- sends it again under the same id, and the server recognizes what it already stored.
CREATE TABLE document (
    id                   UUID                     PRIMARY KEY,
    project_id           UUID                     NOT NULL,
    module_id            VARCHAR(64)              NOT NULL,
    type_name            VARCHAR(64)              NOT NULL,
    name                 VARCHAR(100)             NOT NULL,
    data_version         INTEGER                  NOT NULL,
    content              TEXT                     NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    version              BIGINT                   NOT NULL,
    updated_by           UUID,
    progress             TEXT,
    work                 TEXT,
    folder_id            UUID,
    name_key             VARCHAR(400)             NOT NULL,
    head_revision        BIGINT                   DEFAULT 0 NOT NULL,
    save_id              VARCHAR(64),
    save_version         BIGINT,
    head_save_id         VARCHAR(64),
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    CONSTRAINT fk_document_updated_by FOREIGN KEY (updated_by) REFERENCES app_user (id) ON DELETE SET NULL,
    CONSTRAINT fk_document_folder FOREIGN KEY (folder_id) REFERENCES folder (id) ON DELETE CASCADE
);

CREATE INDEX ix_document_project ON document (project_id);
ALTER TABLE document ADD FOREIGN KEY (project_id) REFERENCES project (id) ON DELETE CASCADE;
CREATE INDEX ix_document_folder_key ON document (project_id, folder_id, name_key);

-- One part of a document stored in parts: its content as compact JSON in the data version stored next to it, the
-- document version of the save that last wrote it (its revision) and that save's id, the SHA-256 of the content text
-- and the text's length in UTF-8 bytes. Parts are read in pages ordered by key, in the order Java compares keys.
CREATE TABLE document_part (
    document_id    UUID         NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    part_key       VARCHAR(128) NOT NULL,
    data_version   INTEGER      NOT NULL,
    content        TEXT         NOT NULL,
    revision       BIGINT       NOT NULL,
    content_hash   VARCHAR(64)  NOT NULL,
    content_bytes  INTEGER      NOT NULL,
    save_id        VARCHAR(64),
    CONSTRAINT pk_document_part PRIMARY KEY (document_id, part_key)
);

-- The keys that a document type declares unique per project, one row per key a document holds. The rows of a document
-- are written in the transaction of every save that stores its content, and the unique constraint keeps two documents
-- of a project from holding the same key of the same type under the same name, also when two saves race.
--
-- document_type is the type's module id and name, joined by a colon. key_name is the name the module declared the key
-- under; the name '#one' is the host's own and marks the one document of a type a project may hold, with the key
-- 'one'. document_id has no foreign key on purpose: a deletion moves the document to the trash and leaves its rows, so
-- the keys stay reserved until the trash is emptied, and an undo finds them still its own. A row whose document is
-- neither in the project nor in its trash is free again and is removed by the next save that wants its key.
CREATE TABLE document_key (
    project_id     UUID          NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    document_type  VARCHAR(129)  NOT NULL,
    key_name       VARCHAR(48)   NOT NULL,
    key_value      VARCHAR(256)  NOT NULL,
    document_id    UUID          NOT NULL,
    CONSTRAINT uq_document_key UNIQUE (project_id, document_type, key_name, key_value)
);

CREATE INDEX ix_document_key_document ON document_key (document_id);

-- When a person last opened or changed a document. One row per person and document, updated in place.
CREATE TABLE recent_document (
    id           UUID                     PRIMARY KEY,
    user_id      UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    document_id  UUID                     NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    touched_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_recent_document UNIQUE (user_id, document_id)
);

CREATE INDEX ix_recent_document_user_time ON recent_document (user_id, touched_at);
CREATE INDEX ix_recent_document_document ON recent_document (document_id);

-- The preferences of one namespace (the shell or a module id) of a person, per document, per project or for every
-- project. The scope key is 'document:' and the document id, the project id as text, or '*' for every project, so
-- that one unique constraint covers all three; project_id is NULL exactly for '*', document_id set exactly for a
-- document's preferences, which go with the document. preferences is a compact JSON object; changes is a JSON object
-- from each setting's path to when it last changed, in epoch milliseconds, so a change written late, such as one a
-- closed page left behind, never undoes a newer change of the same setting.
CREATE TABLE preference_set (
    id           UUID                     PRIMARY KEY,
    user_id      UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    project_id   UUID,
    scope_key    VARCHAR(48)              NOT NULL,
    namespace    VARCHAR(64)              NOT NULL,
    preferences  TEXT                     NOT NULL,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    version      BIGINT                   NOT NULL,
    document_id  UUID,
    changes      TEXT,
    CONSTRAINT uq_preference_set UNIQUE (user_id, scope_key, namespace)
);

CREATE INDEX ix_preference_set_project ON preference_set (project_id);
CREATE INDEX ix_preference_set_document ON preference_set (document_id);
ALTER TABLE preference_set ADD FOREIGN KEY (project_id) REFERENCES project (id) ON DELETE CASCADE;
ALTER TABLE preference_set ADD FOREIGN KEY (document_id) REFERENCES document (id) ON DELETE CASCADE;

-- A folder template a server administrator uploaded, which a new project can start with. source is the YAML as
-- uploaded, checked before it is stored; name is the template's name as written in it, kept beside the source for
-- sorting. enabled says whether people creating a project are offered it.
CREATE TABLE folder_template (
    id                   UUID                     PRIMARY KEY,
    name                 VARCHAR(64)              NOT NULL,
    source               TEXT                     NOT NULL,
    enabled              BOOLEAN                  NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by           UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by           UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    version              BIGINT                   NOT NULL,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID
);

-- Whether a folder template a module ships is offered. template_key is the module id and the template's name joined
-- by a colon, as the API names the template. A template without a row is offered; the row stays when the module is
-- removed, so its template comes back as it was when the module is installed again.
CREATE TABLE module_folder_template (
    template_key  VARCHAR(130)             PRIMARY KEY,
    enabled       BOOLEAN                  NOT NULL,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by    UUID                     REFERENCES app_user (id) ON DELETE SET NULL
);

-- =====================================================================================================================
-- Files and stored content
-- =====================================================================================================================

-- Stored content, one row per distinct content of the whole server, addressed by the SHA-256 of its bytes, which live
-- in the blob store (by default files below the data directory); identical bytes are stored once. media_type is what
-- the bytes are, read from their magic bytes; width, height and frames are read from an image's header and
-- duration_ms is a sound's length in milliseconds, each NULL for anything else. touched_at is renewed whenever the
-- content is stored again, so the collector never removes content an upload is still saving.
CREATE TABLE blob (
    hash         VARCHAR(64)              PRIMARY KEY,
    byte_size    BIGINT                   NOT NULL,
    media_type   VARCHAR(100)             NOT NULL,
    width        INTEGER,
    height       INTEGER,
    frames       INTEGER,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    touched_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    duration_ms  INTEGER
);

CREATE INDEX ix_blob_touched ON blob (touched_at);

-- Who uses which content: one row per owner, such as a revision of a file, in the project the owner belongs to.
-- Content without a row here is unused and is collected once it was not touched for the grace period. The foreign key
-- keeps a used row from being collected; a deleted project takes its rows with it.
CREATE TABLE blob_use (
    owner_kind  VARCHAR(40)              NOT NULL,
    owner_id    UUID                     NOT NULL,
    project_id  UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    blob_hash   VARCHAR(64)              NOT NULL REFERENCES blob (hash),
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (owner_kind, owner_id)
);

CREATE INDEX ix_blob_use_blob ON blob_use (blob_hash);
CREATE INDEX ix_blob_use_project ON blob_use (project_id, blob_hash);

-- A file in the project's tree: everything that is not a document. It has a stable id, a name with its extension and
-- a folder like a document (folder_id NULL means the top), and a list of revisions, each pointing at stored content.
-- Replacing a file adds a revision, so references to the file follow the new content while the old one stays
-- restorable. current_revision is the number of the revision the file shows now, revisions how many it has.
CREATE TABLE asset (
    id                   UUID                     PRIMARY KEY,
    project_id           UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    folder_id            UUID,
    name                 VARCHAR(100)             NOT NULL,
    name_key             VARCHAR(400)             NOT NULL,
    current_revision     INTEGER                  NOT NULL,
    revisions            INTEGER                  NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by           UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    version              BIGINT                   NOT NULL,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID
);

CREATE INDEX ix_asset_place ON asset (project_id, folder_id, name_key);
CREATE INDEX ix_asset_folder ON asset (folder_id);
ALTER TABLE asset ADD FOREIGN KEY (folder_id) REFERENCES folder (id) ON DELETE CASCADE;

-- A revision of a file: its number (1, 2, 3 ...), the content it holds and who added it. A revision has no foreign
-- key to its file, since a deleted file keeps its revisions while the deletion can be undone (trashed_asset); the
-- server removes the revisions of a file that is neither in asset nor in trashed_asset, and releases their content.
-- Every revision uses its content in blob_use (owner kind file-revision, owner id the revision's id).
CREATE TABLE asset_revision (
    id                   UUID                     PRIMARY KEY,
    project_id           UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    asset_id             UUID                     NOT NULL,
    number               INTEGER                  NOT NULL,
    blob_hash            VARCHAR(64)              NOT NULL REFERENCES blob (hash),
    original_name        VARCHAR(100)             NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by           UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    CONSTRAINT uq_asset_revision UNIQUE (asset_id, number)
);

-- Files that documents refer to but that do not exist yet. When files are brought into a project, a path in a file
-- that names a place in the project where the upload has no file becomes a reference to a file id that is reserved
-- here, with the place it is expected at. A file uploaded to exactly that place gets the reserved id, so every
-- document that holds the reference shows it at once; a file moved or renamed to that place makes the documents
-- point at it. Either way the row goes. The path holds the names of the folders and the file joined by '/', the key
-- the same with every name in the tree's case-insensitive key form, so a place is found as the tree compares names.
CREATE TABLE pending_file (
    id          UUID  PRIMARY KEY,
    project_id  UUID  NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    path        TEXT  NOT NULL,
    path_key    TEXT  NOT NULL,
    CONSTRAINT uq_pending_file_place UNIQUE (project_id, path_key)
);

-- =====================================================================================================================
-- Activity and history
-- =====================================================================================================================

-- One change in the project's tree, append-only: what the activity lists. subject says whether a DOCUMENT or a
-- FOLDER changed; for a folder, document_id holds the folder's id and document_name its name, and module_id and
-- type_name are NULL. The name, module and type are copied, so the row still reads after the subject is renamed or
-- deleted; document_id therefore has no foreign key. folder_id is where the subject is now, for access: the
-- document's folder, or the folder itself; NULL at the top. previous_name, from_folder_id and to_folder_id describe
-- renames and moves.
CREATE TABLE document_change (
    id                   UUID                     PRIMARY KEY,
    project_id           UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    document_id          UUID                     NOT NULL,
    document_name        VARCHAR(100)             NOT NULL,
    module_id            VARCHAR(64),
    type_name            VARCHAR(64),
    user_id              UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    kind                 VARCHAR(16)              NOT NULL,
    changed_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    subject              VARCHAR(16)              DEFAULT 'DOCUMENT' NOT NULL,
    folder_id            UUID,
    previous_name        VARCHAR(100),
    from_folder_id       UUID,
    to_folder_id         UUID,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID
);

-- Newest changes of one project, and of every project for administrators; both read backwards from a cursor.
CREATE INDEX ix_document_change_project_time ON document_change (project_id, changed_at, id);
CREATE INDEX ix_document_change_time ON document_change (changed_at, id);
-- The latest change of one document: a save shortly after an earlier save by the same person moves that change row to
-- the new time instead of adding a row, so every save looks it up.
CREATE INDEX ix_document_change_document_time ON document_change (document_id, changed_at, id);
CREATE INDEX ix_document_change_folder ON document_change (folder_id);

-- The content history: one row per changed leaf property of a document's content, written in the transaction of the
-- save. A person's changes to one property within ten minutes are merged into one row; old rows are pruned nightly.
-- A value is JSON text. A side whose value and size are both NULL did not exist (old) or was removed (new); a side
-- whose value is NULL and whose size is set was too large to keep, and the size is its length in UTF-8 bytes.
-- suggestion_id names the suggestion whose acceptance wrote the change, which keeps the agent that suggested it, the
-- person it suggested for and the person who accepted it; no foreign key, as for the agent columns. History is read
-- by path prefix with one range from the prefix to the prefix followed by '0', which needs the path in byte order:
-- the path index follows in each vendor's V1.1.
CREATE TABLE content_change (
    id                   UUID                     PRIMARY KEY,
    project_id           UUID                     NOT NULL,
    document_id          UUID                     NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    revision             BIGINT                   NOT NULL,
    data_version         INTEGER                  NOT NULL,
    path                 VARCHAR(512)             NOT NULL,
    old_value            TEXT,
    old_size             INTEGER,
    new_value            TEXT,
    new_size             INTEGER,
    user_id              UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    changed_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    kind                 VARCHAR(16)              NOT NULL,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    suggestion_id        UUID
);

-- The newest changes of a whole document, read backwards from a cursor.
CREATE INDEX ix_content_change_document_time ON content_change (document_id, changed_at DESC, id DESC);
-- The changes of a whole project after a time, for "changed since your last visit".
CREATE INDEX ix_content_change_project_time ON content_change (project_id, changed_at);

-- Every state a part and the head of a document stored in parts had, for restoring a part or a whole document as it
-- was at a time: one row per save that wrote the part, never changed afterwards. A row holds the content the save
-- wrote, or NULL where the save removed the part; the head's rows carry the key '@head'. time_window is changed_at in
-- whole ten-minute windows since the epoch: once a row is older than a day, the nightly pruning keeps only the newest
-- row of each part and window. stroke_id names the stroke journal entry whose slice wrote the state, so a stroke's
-- cells are read from its own states and the states just before them; NULL for a state a save wrote.
CREATE TABLE document_part_revision (
    id                   UUID                     PRIMARY KEY,
    document_id          UUID                     NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    part_key             VARCHAR(128)             NOT NULL,
    revision             BIGINT                   NOT NULL,
    data_version         INTEGER                  NOT NULL,
    content              TEXT,
    user_id              UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    changed_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    kind                 VARCHAR(16)              NOT NULL,
    time_window          BIGINT                   NOT NULL,
    stroke_id            UUID,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID
);

-- The states of one part in time order, for a restore and for continuing a row.
CREATE INDEX ix_document_part_revision_key ON document_part_revision (document_id, part_key, changed_at);
-- A stroke's own states, and the states of a part in version order around them.
CREATE INDEX ix_document_part_revision_stroke ON document_part_revision (stroke_id);
CREATE INDEX ix_document_part_revision_revision ON document_part_revision (document_id, part_key, revision);

-- The stroke journal: one row per stroke of a live edit (a brush stroke, a fill, a clear, an object created, changed,
-- moved or deleted), written in the transaction that applies each of its slices. The slices of one stroke share the
-- client's stroke id and extend the same row, if they did the same kind of thing to the same part kind and layer: the
-- cells counted, the bounding box and the time of the last slice. Pages are ordered by the time a stroke started,
-- which a later slice never moves. What the parts held before and after is kept by document_part_revision; this table
-- is what the history lists.
--
-- target names the part kind and layer, as "tiles/ground". The box is in the grid's cells or the objects' units,
-- rounded outward to whole numbers; cell_count is the number of cells written or objects changed. first_revision is
-- the document version after the stroke's first slice: the state just before it is the newest part state of a lower
-- revision. suggestion_id is as in content_change.
CREATE TABLE document_stroke (
    id                   UUID                     PRIMARY KEY,
    project_id           UUID                     NOT NULL,
    document_id          UUID                     NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    stroke               VARCHAR(64)              NOT NULL,
    user_id              UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    kind                 VARCHAR(16)              NOT NULL,
    target               VARCHAR(100)             NOT NULL,
    cell_count           INTEGER                  NOT NULL,
    min_x                BIGINT                   NOT NULL,
    min_y                BIGINT                   NOT NULL,
    max_x                BIGINT                   NOT NULL,
    max_y                BIGINT                   NOT NULL,
    revision             BIGINT                   NOT NULL,
    started_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    changed_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    first_revision       BIGINT,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    suggestion_id        UUID
);

CREATE INDEX ix_document_stroke_page ON document_stroke (document_id, started_at, id);
CREATE INDEX ix_document_stroke_stroke ON document_stroke (document_id, stroke);
CREATE INDEX ix_document_stroke_changed ON document_stroke (changed_at);

-- A connection's rows by time: what undoing an agent's work and the history's agent filter read.
CREATE INDEX ix_content_change_agent ON content_change (agent_connection_id, changed_at);
CREATE INDEX ix_document_change_agent ON document_change (agent_connection_id, changed_at);
CREATE INDEX ix_document_part_revision_agent ON document_part_revision (agent_connection_id, changed_at);
CREATE INDEX ix_document_stroke_agent ON document_stroke (agent_connection_id, changed_at);

-- Which operations of the live channel landed, so one sent again after its answer was lost changes nothing. A row is
-- written with what the operation stored, in one transaction. answer is what its sender was told about the cells, a
-- JSON value no larger than an operation's cells allow. document_id is no reference: a document that goes to the
-- trash and comes back still knows its operations. The nightly pruning removes the rows of documents that are gone
-- for good and those of operations nobody sends again any more.
CREATE TABLE live_operation (
    document_id  UUID                     NOT NULL,
    person_id    UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    op_id        VARCHAR(64)              NOT NULL,
    landed_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    answer       TEXT                     NOT NULL,
    PRIMARY KEY (document_id, person_id, op_id)
);

CREATE INDEX ix_live_operation_landed ON live_operation (landed_at);

-- =====================================================================================================================
-- Indexes over document content: references and object names
-- =====================================================================================================================

-- The index of references: one row for every reference a document's content holds, found by decoding the content
-- with the codecs of its type, whose marked values are references. It answers "where is this used", keeps a file that
-- documents use from being deleted by accident and finds the documents a file's new size concerns. The rows of a
-- document are written with every save of it, so they always describe what is stored; a document's rows go with it,
-- also when a deletion moves it to the trash, and are written again when it comes back.
--
-- part_key is empty for a document stored whole, '@head' for the head of a document stored in parts, '@comments' for
-- the images of its comments and the part's key for a part. path is the JSON Pointer of the reference inside that
-- content. target_kind is the id of the reference's kind ('asset' for files, '<module>/<name>' for a module's kind),
-- target_id the id of what it points at (a file's id as text), revision the revision a file reference pins, NULL when
-- it follows the current one.
CREATE TABLE reference (
    project_id   UUID          NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    document_id  UUID          NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    part_key     VARCHAR(128)  NOT NULL,
    path         TEXT          NOT NULL,
    target_kind  VARCHAR(160)  NOT NULL,
    target_id    VARCHAR(255)  NOT NULL,
    revision     INTEGER
);

-- What uses a target, for "used in" and for guarding deletions.
CREATE INDEX ix_reference_target ON reference (project_id, target_kind, target_id);
-- The rows of a document or of one of its parts, replaced on every save.
CREATE INDEX ix_reference_document ON reference (document_id, part_key);

-- Which documents the reference index describes, and by what: the module id, the module version and the data version
-- whose codecs found the rows. A document without a row here, or with another mark than its installed module gives,
-- is indexed again when the server starts, so the index never stays behind a module update.
CREATE TABLE reference_indexed (
    document_id  UUID         PRIMARY KEY REFERENCES document (id) ON DELETE CASCADE,
    mark         VARCHAR(200) NOT NULL
);

-- The name index of the objects of documents stored in parts: one row for every object of an object kind's bucket,
-- with what a list of found objects shows (its layer, id, anchor, name, class and display name) and one folded text
-- the search compares, so a search reads this table alone and never a bucket. The rows of a bucket are written in the
-- transaction of every save that writes or removes it; a document's rows go with it, also when a deletion moves it to
-- the trash, and come back with an undo.
--
-- part_key is the bucket's key, kind and layer its first two segments. object_id is the object's id; the empty text
-- marks a bucket whose content, or one of whose objects, could not be read, which a search counts as skipped and never
-- finds. name, object_type (its class) and display_name are the object's texts, cut to 255 characters; search_text is
-- the three folded (Unicode normalized and case folded) and joined by a line break, or NULL on a marker row.
CREATE TABLE object_name (
    document_id   UUID             NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    part_key      VARCHAR(128)     NOT NULL,
    object_id     VARCHAR(64)      NOT NULL,
    kind          VARCHAR(128)     NOT NULL,
    layer         VARCHAR(64)      NOT NULL,
    x             DOUBLE PRECISION,
    y             DOUBLE PRECISION,
    name          VARCHAR(255),
    object_type   VARCHAR(255),
    display_name  VARCHAR(255),
    search_text   VARCHAR(1024),
    PRIMARY KEY (document_id, part_key, object_id)
);

-- What a search reads: the rows of one kind of a document, in the order of its answer.
CREATE INDEX ix_object_name_search ON object_name (document_id, kind, layer, object_id);

-- Which documents the name index describes completely, and by which rules (the mark names the index's format). A
-- document without a row here is indexed whole at its first search.
CREATE TABLE object_name_indexed (
    document_id  UUID        PRIMARY KEY REFERENCES document (id) ON DELETE CASCADE,
    mark         VARCHAR(40) NOT NULL
);

-- =====================================================================================================================
-- Comments, problems and following
-- =====================================================================================================================

-- Comments on documents. A thread is its first comment and the replies to it: the first comment's thread_id is its own
-- id, a reply's the first comment's. Only the first comment of a thread carries an anchor (the place in the document,
-- a module's payload as JSON, NULL for the whole document) and the resolved state; resolved_connection is the agent
-- connection that resolved the thread, NULL when a person resolved it or it is open, so an agent reopens only what it
-- resolved itself. images is a JSON array of file references ({"asset": "<file id>"} with an optional "revision"),
-- indexed in the reference index under the part key '@comments' so "used in" names the document. A first comment
-- deleted while replies remain is kept as deleted, with an empty body and no images, so the thread stays where it was.
CREATE TABLE document_comment (
    id                   UUID                     PRIMARY KEY,
    project_id           UUID                     NOT NULL,
    document_id          UUID                     NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    thread_id            UUID                     NOT NULL,
    author_id            UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    body                 TEXT                     NOT NULL,
    anchor               TEXT,
    images               TEXT                     NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    edited_at            TIMESTAMP WITH TIME ZONE,
    deleted              BOOLEAN                  NOT NULL,
    resolved_at          TIMESTAMP WITH TIME ZONE,
    resolved_by          UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    resolved_connection  UUID
);

-- The comments of a document by thread, and the threads in the order they were started.
CREATE INDEX ix_document_comment_thread ON document_comment (document_id, thread_id, created_at, id);

-- One run of the checks of a module: the document checks of one document (subject_id names it, and the run goes with
-- the document when it is deleted or moved to the trash, so a restored document is checked again), or one project
-- check (subject_id is NULL). stamp is what the run checked: the document's version, or a digest of the ids and
-- versions of the documents the check watches. A run whose stamp differs from the current one is stale and runs
-- again. read_types lists the document types a document check read, as module/name, sorted and each followed by one
-- space (the empty text when it read nothing), so the run counts as stale once a document of one of them changes;
-- NULL for a project check.
CREATE TABLE problem_run (
    project_id   UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    source       VARCHAR(200)             NOT NULL,
    subject_key  VARCHAR(36)              NOT NULL,
    subject_id   UUID                     REFERENCES document (id) ON DELETE CASCADE,
    stamp        VARCHAR(128)             NOT NULL,
    computed_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    failure      VARCHAR(500),
    read_types   TEXT,
    CONSTRAINT uq_problem_run UNIQUE (project_id, source, subject_key)
);

-- What the checks of a module found, as their last run reported it. A run replaces every row of its source and
-- subject. document_id is where the problem lies; its rows go with that document. mentions holds the words of other
-- documents the message names, as JSON text: per slot the document they belong to, the words for a reader who may
-- read it and those for anyone else (absent: the problem is withheld from them); NULL for a message that names no
-- other document. translations is the message in other languages, a JSON object from BCP 47 tag to the message with
-- the same slots; NULL for a message its check did not translate.
CREATE TABLE problem (
    project_id        UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    source            VARCHAR(200)             NOT NULL,
    subject_key       VARCHAR(36)              NOT NULL,
    ordinal           INTEGER                  NOT NULL,
    document_id       UUID                     NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    code              VARCHAR(48)              NOT NULL,
    severity          VARCHAR(8)               NOT NULL,
    message           VARCHAR(500)             NOT NULL,
    path              TEXT                     NOT NULL,
    fixes             TEXT,
    document_version  BIGINT                   NOT NULL,
    computed_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    mentions          TEXT,
    translations      TEXT,
    CONSTRAINT uq_problem UNIQUE (project_id, source, subject_key, ordinal)
);

-- The problems of a project and of one document.
CREATE INDEX ix_problem_document ON problem (project_id, document_id);

-- Documents whose rows in other documents, as the texts of a dialogue in a translation table, are not yet in step:
-- one row per document that is owed, or a row without a document when every document of the project is to be followed
-- again, with the person whose change caused it and the agent that acted for them. A save writes here right before it
-- commits and must never wait for or fail because of anybody else, so there are no foreign keys and no unique
-- document: two transactions that owe the same document at the same moment leave two rows, which the next one joins.
-- What is left of a deleted document is dropped when it is next looked at.
CREATE TABLE owed_following (
    id                   UUID          NOT NULL PRIMARY KEY,
    project_id           UUID          NOT NULL,
    document_id          UUID,
    user_id              UUID,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID
);

CREATE INDEX owed_following_project ON owed_following (project_id);
CREATE INDEX owed_following_document ON owed_following (document_id);

-- Which modules a project's documents were last followed with, so that a module that comes, goes or changes has
-- every document followed again.
CREATE TABLE followed_project (
    project_id  UUID         NOT NULL PRIMARY KEY,
    modules     VARCHAR(64)  NOT NULL
);

-- =====================================================================================================================
-- The trash: deletions that can still be undone
-- =====================================================================================================================

-- A deletion that can still be undone: what was deleted, and copies of the rows it removed in the trashed_* tables
-- below. mode is KEEP (a folder whose contents moved to its parent), EVERYTHING (a folder with everything below it) or
-- ENTRIES (several folders, documents and files chosen together, so one undo brings all of them back). An ENTRIES
-- deletion has no single folder and folder_id is NULL; its folders are the trashed folders at depth 0 with what was
-- below them, its documents and files the trashed ones whose folder is not among its trashed folders. Rows older than
-- a day are removed.
CREATE TABLE folder_deletion (
    id                   UUID                     PRIMARY KEY,
    project_id           UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    folder_id            UUID,
    user_id              UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    mode                 VARCHAR(16)              NOT NULL,
    deleted_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID
);

CREATE INDEX ix_folder_deletion_time ON folder_deletion (deleted_at);

-- The folders a deletion removed; depth is the distance from the folder the deletion named (0 for that folder).
CREATE TABLE trashed_folder (
    deletion_id          UUID                     NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    id                   UUID                     NOT NULL,
    project_id           UUID                     NOT NULL,
    parent_id            UUID,
    name                 VARCHAR(100)             NOT NULL,
    name_key             VARCHAR(400)             NOT NULL,
    view_restricted      BOOLEAN                  NOT NULL,
    change_restricted    BOOLEAN                  NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by           UUID,
    version              BIGINT                   NOT NULL,
    depth                INTEGER                  NOT NULL,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    PRIMARY KEY (deletion_id, id)
);

CREATE TABLE trashed_folder_rule (
    deletion_id     UUID         NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    id              UUID         NOT NULL,
    folder_id       UUID         NOT NULL,
    scope           VARCHAR(8)   NOT NULL,
    principal_kind  VARCHAR(8)   NOT NULL,
    principal_id    UUID         NOT NULL,
    PRIMARY KEY (deletion_id, id)
);

-- The documents a deletion removed, with everything that comes back with them in the tables that follow: the parts and
-- part states of a document stored in parts, its references and names with their marks (so the references of a
-- document in the trash still keep the files it uses from being deleted), its strokes, comments and the document
-- preferences of each person.
CREATE TABLE trashed_document (
    deletion_id          UUID                     NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    id                   UUID                     NOT NULL,
    project_id           UUID                     NOT NULL,
    module_id            VARCHAR(64)              NOT NULL,
    type_name            VARCHAR(64)              NOT NULL,
    name                 VARCHAR(100)             NOT NULL,
    name_key             VARCHAR(400)             NOT NULL,
    folder_id            UUID,
    data_version         INTEGER                  NOT NULL,
    content              TEXT                     NOT NULL,
    progress             TEXT,
    work                 TEXT,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by           UUID,
    version              BIGINT                   NOT NULL,
    head_revision        BIGINT                   DEFAULT 0 NOT NULL,
    save_id              VARCHAR(64),
    save_version         BIGINT,
    head_save_id         VARCHAR(64),
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    PRIMARY KEY (deletion_id, id)
);

CREATE TABLE trashed_content_change (
    deletion_id          UUID                     NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    id                   UUID                     NOT NULL,
    project_id           UUID                     NOT NULL,
    document_id          UUID                     NOT NULL,
    revision             BIGINT                   NOT NULL,
    data_version         INTEGER                  NOT NULL,
    path                 VARCHAR(512)             NOT NULL,
    old_value            TEXT,
    old_size             INTEGER,
    new_value            TEXT,
    new_size             INTEGER,
    user_id              UUID,
    changed_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    kind                 VARCHAR(16)              NOT NULL,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    suggestion_id        UUID,
    PRIMARY KEY (deletion_id, id)
);

-- For a KEEP deletion: what moved to the parent folder (subject FOLDER, DOCUMENT or FILE), the name it had before if it
-- was renamed to avoid a clash, and the name the deletion gave it. An undo gives back the name from before only while
-- the moved entry still carries the given name: a name someone gave it since stays.
CREATE TABLE trashed_move (
    deletion_id  UUID          NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    subject      VARCHAR(16)   NOT NULL,
    subject_id   UUID          NOT NULL,
    former_name  VARCHAR(100),
    given_name   VARCHAR(100),
    PRIMARY KEY (deletion_id, subject_id)
);

-- The files a deletion removed, with the same ids, versions and revisions. Their revisions stay in asset_revision.
CREATE TABLE trashed_asset (
    deletion_id          UUID                     NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    id                   UUID                     NOT NULL,
    project_id           UUID                     NOT NULL,
    folder_id            UUID,
    name                 VARCHAR(100)             NOT NULL,
    name_key             VARCHAR(400)             NOT NULL,
    current_revision     INTEGER                  NOT NULL,
    revisions            INTEGER                  NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by           UUID,
    version              BIGINT                   NOT NULL,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    PRIMARY KEY (deletion_id, id)
);

CREATE INDEX ix_trashed_asset_id ON trashed_asset (id);

CREATE TABLE trashed_document_part (
    deletion_id    UUID         NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    document_id    UUID         NOT NULL,
    part_key       VARCHAR(128) NOT NULL,
    data_version   INTEGER      NOT NULL,
    content        TEXT         NOT NULL,
    revision       BIGINT       NOT NULL,
    content_hash   VARCHAR(64)  NOT NULL,
    content_bytes  INTEGER      NOT NULL,
    save_id        VARCHAR(64),
    PRIMARY KEY (deletion_id, document_id, part_key)
);

CREATE TABLE trashed_document_part_revision (
    deletion_id          UUID                     NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    id                   UUID                     NOT NULL,
    document_id          UUID                     NOT NULL,
    part_key             VARCHAR(128)             NOT NULL,
    revision             BIGINT                   NOT NULL,
    data_version         INTEGER                  NOT NULL,
    content              TEXT,
    user_id              UUID,
    changed_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    kind                 VARCHAR(16)              NOT NULL,
    time_window          BIGINT                   NOT NULL,
    stroke_id            UUID,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    PRIMARY KEY (deletion_id, id)
);

CREATE TABLE trashed_reference (
    deletion_id  UUID         NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    project_id   UUID         NOT NULL,
    document_id  UUID         NOT NULL,
    part_key     VARCHAR(128) NOT NULL,
    path         TEXT         NOT NULL,
    target_kind  VARCHAR(160) NOT NULL,
    target_id    VARCHAR(255) NOT NULL,
    revision     INTEGER
);

-- What documents in the trash use, for guarding deletions.
CREATE INDEX ix_trashed_reference_target ON trashed_reference (project_id, target_kind, target_id);

CREATE TABLE trashed_reference_indexed (
    deletion_id  UUID         NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    document_id  UUID         NOT NULL,
    mark         VARCHAR(200) NOT NULL,
    PRIMARY KEY (deletion_id, document_id)
);

CREATE TABLE trashed_document_stroke (
    deletion_id          UUID                     NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    id                   UUID                     NOT NULL,
    project_id           UUID                     NOT NULL,
    document_id          UUID                     NOT NULL,
    stroke               VARCHAR(64)              NOT NULL,
    user_id              UUID,
    kind                 VARCHAR(16)              NOT NULL,
    target               VARCHAR(100)             NOT NULL,
    cell_count           INTEGER                  NOT NULL,
    min_x                BIGINT                   NOT NULL,
    min_y                BIGINT                   NOT NULL,
    max_x                BIGINT                   NOT NULL,
    max_y                BIGINT                   NOT NULL,
    revision             BIGINT                   NOT NULL,
    started_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    changed_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    first_revision       BIGINT,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    suggestion_id        UUID,
    PRIMARY KEY (deletion_id, id)
);

CREATE TABLE trashed_object_name (
    deletion_id   UUID             NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    document_id   UUID             NOT NULL,
    part_key      VARCHAR(128)     NOT NULL,
    object_id     VARCHAR(64)      NOT NULL,
    kind          VARCHAR(128)     NOT NULL,
    layer         VARCHAR(64)      NOT NULL,
    x             DOUBLE PRECISION,
    y             DOUBLE PRECISION,
    name          VARCHAR(255),
    object_type   VARCHAR(255),
    display_name  VARCHAR(255),
    search_text   VARCHAR(1024),
    PRIMARY KEY (deletion_id, document_id, part_key, object_id)
);

CREATE TABLE trashed_object_name_indexed (
    deletion_id  UUID        NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    document_id  UUID        NOT NULL,
    mark         VARCHAR(40) NOT NULL,
    PRIMARY KEY (deletion_id, document_id)
);

-- The comments of the trashed documents. The people are copied apart, so an account deleted while the document was in
-- the trash comes back as NULL.
CREATE TABLE trashed_document_comment (
    deletion_id          UUID                     NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    id                   UUID                     NOT NULL,
    project_id           UUID                     NOT NULL,
    document_id          UUID                     NOT NULL,
    thread_id            UUID                     NOT NULL,
    author_id            UUID,
    body                 TEXT                     NOT NULL,
    anchor               TEXT,
    images               TEXT                     NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    edited_at            TIMESTAMP WITH TIME ZONE,
    deleted              BOOLEAN                  NOT NULL,
    resolved_at          TIMESTAMP WITH TIME ZONE,
    resolved_by          UUID,
    agent_connection_id  UUID,
    agent_name           VARCHAR(128),
    agent_call_id        UUID,
    resolved_connection  UUID,
    PRIMARY KEY (deletion_id, id)
);

-- The document preferences of the trashed documents, so an undo brings back how each person looked at them. A person
-- deleted while the document was in the trash is left out of the undo.
CREATE TABLE trashed_preference_set (
    deletion_id  UUID                     NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    id           UUID                     NOT NULL,
    user_id      UUID                     NOT NULL,
    project_id   UUID                     NOT NULL,
    document_id  UUID                     NOT NULL,
    scope_key    VARCHAR(48)              NOT NULL,
    namespace    VARCHAR(64)              NOT NULL,
    preferences  TEXT                     NOT NULL,
    changes      TEXT,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    version      BIGINT                   NOT NULL,
    PRIMARY KEY (deletion_id, id)
);

-- What a deletion changed in documents that stayed, so its undo can take it back. A document built on another one, as
-- a character is on an archetype, takes over what that one gave it when it is deleted. The changes are a JSON list of
-- places with the value before and after, written in the data version of the document's module at that time.
-- keeps_rows marks a document that copied rows for others, as a translation table does with the texts of an archetype.
CREATE TABLE released_document (
    deletion_id   UUID     NOT NULL REFERENCES folder_deletion (id) ON DELETE CASCADE,
    document_id   UUID     NOT NULL,
    data_version  INTEGER  NOT NULL,
    keeps_rows    BOOLEAN  NOT NULL,
    changes       TEXT     NOT NULL,
    PRIMARY KEY (deletion_id, document_id)
);

-- =====================================================================================================================
-- Agents
-- =====================================================================================================================

-- A person's connection of an agent: the client that signed in, the name the person gave it, whether it appears as a
-- participant of its own, how its changes are stored (mode: ACCEPT_ALL, SUGGEST_PER_AREA, SUGGEST_DELICATE or
-- SUGGEST_FIRST) and what it may reach (grant_json). Its tokens and keys refer to it; revoking keeps the row, so the
-- history keeps naming the agent. notice_language is the language its expiry notice is emailed in (a BCP 47 tag, NULL
-- for English), taken from the browser that connected it and changeable by its person. tools_approved_at is when its
-- person last approved the writing tools offered then: when it was connected, and each time its grant changed; a
-- writing tool first offered after that waits until the person or the project allows new writing tools. NULL reads
-- as created_at.
CREATE TABLE agent_connection (
    id                 UUID                     PRIMARY KEY,
    person_id          UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    client_id          VARCHAR(255)             NOT NULL,
    client_name        VARCHAR(255)             NOT NULL,
    redirect_host      VARCHAR(255)             NOT NULL,
    name               VARCHAR(128)             NOT NULL,
    own_participant    BOOLEAN                  NOT NULL,
    mode               VARCHAR(24)              NOT NULL,
    grant_json         TEXT                     NOT NULL,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    last_used_at       TIMESTAMP WITH TIME ZONE,
    expiry_noticed_at  TIMESTAMP WITH TIME ZONE,
    revoked_at         TIMESTAMP WITH TIME ZONE,
    notice_language    VARCHAR(35),
    tools_approved_at  TIMESTAMP WITH TIME ZONE
);

-- A person's connections in the order they were made, and the connections by last use, which expiry walks.
CREATE INDEX ix_agent_connection_person ON agent_connection (person_id, created_at);
CREATE INDEX ix_agent_connection_last_used ON agent_connection (last_used_at);

-- A key pasted into a client that cannot sign in through a browser. Only a hash of the secret is kept; hint holds its
-- first characters, so a person recognizes the key in a list.
CREATE TABLE agent_key (
    id             UUID                     PRIMARY KEY,
    connection_id  UUID                     NOT NULL REFERENCES agent_connection (id) ON DELETE CASCADE,
    secret_hash    VARCHAR(128)             NOT NULL,
    hint           VARCHAR(16)              NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by     UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    expires_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    last_used_at   TIMESTAMP WITH TIME ZONE,
    revoked_at     TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_agent_key_secret UNIQUE (secret_hash)
);

CREATE INDEX ix_agent_key_connection ON agent_key (connection_id);

-- One request an agent made: the method, the tool, prompt or resource it named, the project, how it ended and how
-- many changes were stored, suggested and refused. project_id has no foreign key, so the log outlives a deleted
-- project.
CREATE TABLE agent_call (
    id             UUID                     PRIMARY KEY,
    connection_id  UUID                     NOT NULL REFERENCES agent_connection (id) ON DELETE CASCADE,
    person_id      UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    client_id      VARCHAR(255)             NOT NULL,
    method         VARCHAR(64)              NOT NULL,
    name           VARCHAR(128),
    project_id     UUID,
    outcome        VARCHAR(32)              NOT NULL,
    stored         INTEGER                  NOT NULL,
    suggested      INTEGER                  NOT NULL,
    refused        INTEGER                  NOT NULL,
    took_ms        BIGINT                   NOT NULL,
    called_at      TIMESTAMP WITH TIME ZONE NOT NULL
);

-- A connection's calls by time, and all calls by time for pruning.
CREATE INDEX ix_agent_call_connection ON agent_call (connection_id, called_at);
CREATE INDEX ix_agent_call_time ON agent_call (called_at);

-- What a project's owners allow agents: the loosest mode a connection may use there, the actions agents may take
-- (actions_json, a JSON array of READ, ADD, CHANGE, DELETE and COMMENT), whether a suggestion must be accepted by
-- someone other than the agent's person, and whether writing tools that modules add later work at once for every
-- connection. A project without a row has the default policy.
CREATE TABLE agent_policy (
    project_id       UUID                     PRIMARY KEY REFERENCES project (id) ON DELETE CASCADE,
    loosest_mode     VARCHAR(24)              NOT NULL,
    actions_json     TEXT                     NOT NULL,
    accept_by_other  BOOLEAN                  NOT NULL,
    changed_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    changed_by       UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    new_write_tools  BOOLEAN                  DEFAULT FALSE NOT NULL
);

-- A change an agent proposed instead of storing it. kind is PATH, OBJECT, CELLS or DOCUMENT; target, base and
-- proposed are JSON in the shape of the kind, base absent where there is nothing to compare against. status is OPEN,
-- ACCEPTED, REJECTED or STALE; a suggestion its own agent took back is withdrawn, with no person as who decided it.
-- document_id is NULL for a proposed new document and has no foreign key, so the suggestions of a trashed document
-- can come back with it; connection_id has none either, so the suggestions of a revoked connection stay decidable.
CREATE TABLE suggestion (
    id                UUID                     PRIMARY KEY,
    project_id        UUID                     NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    document_id       UUID,
    connection_id     UUID                     NOT NULL,
    person_id         UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    agent_name        VARCHAR(128)             NOT NULL,
    call_id           UUID                     NOT NULL,
    kind              VARCHAR(16)              NOT NULL,
    target            TEXT                     NOT NULL,
    base              TEXT,
    proposed          TEXT                     NOT NULL,
    reason            VARCHAR(500),
    status            VARCHAR(16)              NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    decided_by        UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    decided_at        TIMESTAMP WITH TIME ZONE,
    accepted_version  BIGINT,
    withdrawn         BOOLEAN                  DEFAULT FALSE NOT NULL
);

-- A document's suggestions by status, a project's inbox by status, and the suggestions of one tool call.
CREATE INDEX ix_suggestion_document ON suggestion (document_id, status, created_at);
CREATE INDEX ix_suggestion_project ON suggestion (project_id, status, created_at);
CREATE INDEX ix_suggestion_call ON suggestion (connection_id, call_id);

-- What the server keeps beside the authorization server's own tables (in each vendor's V1.1) for the sign-in of
-- agents. agent_sign_in: when each sign-in started and whether it still waits for the person's consent, so a person's
-- waiting sign-ins stay few and abandoned ones can be removed; the authorization server's table has no time for them.
-- agent_rotated_refresh: the hashes of refresh tokens that were replaced, so a replaced token that comes back is
-- recognized and ends its whole sign-in. No foreign keys: the cleanup removes rows of sign-ins that are gone.
CREATE TABLE agent_sign_in (
    authorization_id  VARCHAR(100)             PRIMARY KEY,
    principal_name    VARCHAR(200)             NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    pending           BOOLEAN                  NOT NULL
);

CREATE INDEX ix_agent_sign_in_pending ON agent_sign_in (principal_name, pending, created_at);
CREATE INDEX ix_agent_sign_in_created ON agent_sign_in (pending, created_at);

CREATE TABLE agent_rotated_refresh (
    token_hash        VARCHAR(100)             PRIMARY KEY,
    authorization_id  VARCHAR(100)             NOT NULL,
    rotated_at        TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX ix_agent_rotated_refresh_authorization ON agent_rotated_refresh (authorization_id);
CREATE INDEX ix_agent_rotated_refresh_rotated ON agent_rotated_refresh (rotated_at);

-- When the server first offered each module tool to agents, by the tool's id. A tool a module adds in a later version
-- gets the time of the first start that loads it; the tools of the first start that fills the table get the earliest
-- time, as nothing was connected before them.
CREATE TABLE agent_tool_offer (
    tool_name         VARCHAR(255)             PRIMARY KEY,
    first_offered_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

-- =====================================================================================================================
-- Modules and their releases
-- =====================================================================================================================

-- The names of every module the server has loaded, so a document whose module is no longer installed is still named
-- the way its module named it. One row per module id: its display name, its translations as a compact JSON object by
-- BCP 47 tag, and when the server last loaded it. Rows are never deleted; a module loaded again overwrites its row.
CREATE TABLE module_name (
    module_id      VARCHAR(64)              PRIMARY KEY,
    display_name   TEXT                     NOT NULL,
    display_names  TEXT                     NOT NULL,
    seen_at        TIMESTAMP WITH TIME ZONE NOT NULL
);

-- One row per owner of releases: Parison itself as 'shell', and every module id the server has loaded. The version
-- is the one the owner declared at the last start; since is when this server first ran it, recorded by the server
-- and never taken from a file's modification time. The previous version and data versions are those of the start
-- before the version changed, so an administrator sees what an update changed. Data versions are a compact JSON
-- object of the current data version by document type name. first_version is the version the owner was first recorded
-- in: an entry needing action of an older release was never this server's to act on, so it is not listed as open.
-- Rows are never deleted: an owner whose jar was removed keeps the last version it ran in.
CREATE TABLE release_owner (
    owner                   VARCHAR(64)              PRIMARY KEY,
    version                 VARCHAR(64)              NOT NULL,
    since                   TIMESTAMP WITH TIME ZONE NOT NULL,
    previous_version        VARCHAR(64),
    data_versions           TEXT                     NOT NULL,
    previous_data_versions  TEXT,
    seen_at                 TIMESTAMP WITH TIME ZONE NOT NULL,
    first_version           VARCHAR(64)
);

-- The version of each owner up to which a person has heard the news, on any device. A person without a row for an
-- owner gets one the first time the server reads it, at the installed version, so nobody new is told about a past
-- they never had.
CREATE TABLE release_seen (
    user_id  UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    owner    VARCHAR(64)              NOT NULL,
    version  VARCHAR(64)              NOT NULL,
    seen_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, owner)
);

-- One row per entry a person has heard above the version recorded for its owner in release_seen. What concerns a
-- person is decided per project, so hearing an entry in one project must not end news that concerns them only in
-- another; the version in release_seen rises only once nothing up to it is left unheard in any of their projects.
CREATE TABLE release_heard (
    user_id   UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    owner     VARCHAR(64)              NOT NULL,
    version   VARCHAR(64)              NOT NULL,
    entry_id  VARCHAR(64)              NOT NULL,
    heard_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, owner, version, entry_id)
);

-- The entries that needed action and an administrator marked done, once for the whole server. An entry without a
-- row is still open.
CREATE TABLE release_action_done (
    owner     VARCHAR(64)              NOT NULL,
    version   VARCHAR(64)              NOT NULL,
    entry_id  VARCHAR(64)              NOT NULL,
    done_by   UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    done_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (owner, version, entry_id)
);

-- Whether a person wants the page of news when they enter a project after an update. No row reads as yes.
CREATE TABLE whats_new_setting (
    user_id     UUID                     PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    show_page   BOOLEAN                  NOT NULL,
    changed_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

-- =====================================================================================================================
-- Legal documents
-- =====================================================================================================================

-- The operator's legal documents (privacy policy, terms of use, imprint and the like), their versions with one text
-- per language, and who agreed to which version. Everything here is optional: a server without rows asks nobody for
-- anything.
--
-- One row per document. needs_agreement: people must agree to its current version before they continue in the
-- browser. public_reading: readable without signing in. current_version_id points at a published version or is NULL
-- while none is current; its foreign key is added below, once the version table exists.
CREATE TABLE legal_document (
    id                  UUID                     PRIMARY KEY,
    slug                VARCHAR(48)              NOT NULL,
    kind                VARCHAR(16)              NOT NULL,
    needs_agreement     BOOLEAN                  NOT NULL,
    public_reading      BOOLEAN                  NOT NULL,
    position            INTEGER                  NOT NULL,
    current_version_id  UUID,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by          UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    CONSTRAINT uq_legal_document_slug UNIQUE (slug)
);

-- A version of a document. label is the operator's own name for it ('2026-12', '3.1', 'v4'), unique per document and
-- part of the version's address. A DRAFT may change and be deleted; a PUBLISHED version never changes. agreement_epoch
-- rises by one when a version is published with reagree, and stays when it is published without: an agreement to any
-- version of the document with an epoch at least the current version's counts as agreement to the current version.
-- revision names the text a draft holds, a new random value at every save (a draft's first revision is its id), so
-- saving, deleting and publishing name the revision their operator saw. first_current_at is when the version became
-- current for the first time, NULL for one that never was, which only administrators read. effective_on is the day
-- the version applies from, the same day for every reader.
CREATE TABLE legal_document_version (
    id                UUID                     PRIMARY KEY,
    document_id       UUID                     NOT NULL REFERENCES legal_document (id) ON DELETE CASCADE,
    label             VARCHAR(64)              NOT NULL,
    state             VARCHAR(12)              NOT NULL,
    reagree           BOOLEAN                  NOT NULL,
    agreement_epoch   INTEGER                  NOT NULL,
    change_note       VARCHAR(500),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by        UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    published_at      TIMESTAMP WITH TIME ZONE,
    published_by      UUID                     REFERENCES app_user (id) ON DELETE SET NULL,
    revision          UUID                     NOT NULL,
    first_current_at  TIMESTAMP WITH TIME ZONE,
    effective_on      DATE,
    CONSTRAINT uq_legal_document_version_label UNIQUE (document_id, label)
);

ALTER TABLE legal_document ADD CONSTRAINT fk_legal_document_current
    FOREIGN KEY (current_version_id) REFERENCES legal_document_version (id);

-- The text of a version in one language, as Markdown. body_sha256 is the SHA-256 of the normalized body (UTF-8, line
-- ends as LF, outer white space trimmed) in lower-case hex: what a person agrees to is identified by it.
CREATE TABLE legal_document_text (
    version_id   UUID         NOT NULL REFERENCES legal_document_version (id) ON DELETE CASCADE,
    language     VARCHAR(8)   NOT NULL,
    title        VARCHAR(120) NOT NULL,
    summary      VARCHAR(600),
    body_md      TEXT         NOT NULL,
    body_sha256  CHAR(64)     NOT NULL,
    PRIMARY KEY (version_id, language)
);

-- One person's agreement to one version, with the language and the hash of the text that was shown. Deleting the
-- account deletes its agreements.
CREATE TABLE legal_agreement (
    id           UUID                     PRIMARY KEY,
    user_id      UUID                     NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    document_id  UUID                     NOT NULL REFERENCES legal_document (id) ON DELETE CASCADE,
    version_id   UUID                     NOT NULL REFERENCES legal_document_version (id) ON DELETE CASCADE,
    label        VARCHAR(64)              NOT NULL,
    language     VARCHAR(8)               NOT NULL,
    body_sha256  CHAR(64)                 NOT NULL,
    accepted_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    via          VARCHAR(12)              NOT NULL,
    CONSTRAINT uq_legal_agreement_version UNIQUE (user_id, version_id)
);

CREATE INDEX ix_legal_agreement_document ON legal_agreement (document_id, user_id);
