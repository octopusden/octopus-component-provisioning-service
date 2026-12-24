# octopus-component-provisioning-service

Serves the provisioning-configuration catalogue: for each kind of component, which repository templates,
build chain options and extra stages it gets when it is provisioned. It also provisions the repositories of a
component and, while the build chain step is enabled, its TeamCity build chain, and reports the state of both.

Endpoints:

- `GET /rest/api/1/configurations` returns the catalogue as configured.
- `GET /rest/api/1/configurations?profile=…` (or `?componentTemplate=…&componentTemplateVersion=…`), with
  `url=…` repeatable, returns the configuration that serves the origin, each field fixed or open, and
  for each URL the repository entry that matched it (the first whose `urlRegex` matches the whole URL, else the
  default entry). It reads the catalogue only. A parameter combination that is not allowed answers 400; an origin with no
  configuration answers 422.
- `GET /rest/api/1/components/{id}/provisioning` returns the provisioning status of a component. Any authenticated
  user may call it. It is read-only and there is no database: the state of each repository comes from the marker on it
  (see below). While `component-provisioning.build-chain.enabled` is true, the build chain state is read from
  teamcity-automation-service (see "The build chain state" below); while it is false, the build chain reports
  `not-started` and teamcity-automation-service is not called. The optional query parameters `parentProjectId` and
  `minorVersion` give the build chain fields the configuration leaves open; a value the configuration fixes wins over
  a different one given. Without a value for an open field the build chain is `unknown`. A repository chosen as `useExisting` when provisioning is not
  remembered, so it shows what is found on it. A component without an origin answers 422, as does an origin with no
  configuration. A repository whose template cannot be selected is shown as `unknown`, with the reason in `detail`;
  the other repositories are still reported. A conflict, of a repository or of the build chain, is shown as `conflict` with `detail`, not as 409.
- `POST /rest/api/1/components/{id}/provisioning` provisions the component, or continues after a failure; it is
  safe to repeat. It authorises the caller, selects the configuration, checks that no fixed field is given a
  different value (and, while the build chain step is enabled, that every open build chain field is given, a blank
  string not counting as given and a minor version limited to letters, digits and dots, and that the build chain parent project in effect, the fixed one or else the requested
  one, is allowed), that every repository in the request is one of the component's, and reads every repository.
  While `component-provisioning.build-chain.enabled` is true it also reads the build chain, with the values in effect,
  and first checks with vcs-facade that every repository chosen as `useExisting` exists, whatever its description or
  content: one that does not answers 422 naming its URL, and one that cannot be read answers 502, so a chain is never
  created on a repository that is not there. While the setting is false such a repository is not read, and the status
  never reads it.
  It writes only if neither a repository nor the build chain conflicts or cannot be read (409 or 502): it then creates
  the missing or unfinished repositories and, once they are done, the build chain, unless that is already `done` or
  `existing`, which are left alone and reported as found. While the setting is false the build chain is neither read
  nor created and is reported `not-started`. If creating the chain fails, the repositories stay and repeating the
  request does not touch them again; if the chain was created only partly, the next request finds it incomplete and
  answers 409, for an operator to resolve. A component whose build system or VCS roots teamcity-automation-service
  cannot turn into a chain answers 422 from the create; this is only found when the chain is created, so its
  repositories already exist by then, and repeating the request does not help.

`{id}` is the component's id in the components registry. Every endpoint except
`/actuator/**` and the Swagger UI needs a valid Keycloak bearer token. Any authenticated user may read the
catalogue.

See [docs/architecture.md](docs/architecture.md) for how the modules and packages fit together.

## Modules

- `common`: the catalogue DTOs, with only Jackson annotations as a dependency. It is published to the shared GitHub Packages
  registry as `org.octopusden.octopus.provisioning:common`.
- `server` (Gradle project `component-provisioning-service`): the Spring Boot service, built into a Docker
  image `octopusden/component-provisioning-service`.

## Build

JDK 25 (Gradle resolves the toolchain), then:

```
./gradlew build
```

`./gradlew dockerBuildImage` builds the image locally; `dockerPushImage` pushes it. The registries come from
the `DOCKER_REGISTRY` and `OCTOPUS_GITHUB_DOCKER_REGISTRY` environment variables, or the `docker.registry`
and `octopus.github.docker.registry` Gradle properties.

`./gradlew :component-provisioning-service:bootRun` starts the service with the `dev` profile, which turns
the Spring Cloud Config client off; the settings below must then be given some other way.

## Configuration

The service reads its settings from Spring Cloud Config (token in `VAULT_TOKEN`).

| Key | Meaning |
|---|---|
| `auth-server.url`, `auth-server.realm` | The Keycloak server and realm; the token issuer (`spring.security.oauth2.resourceserver.jwt.issuer-uri`) is derived from them |
| `technical-account.username`, `technical-account.password` | The technical account (from Vault) for vcs-facade and teamcity-automation-service, sent as HTTP Basic auth through the gateway. The gateway splits the credentials at the first `:`, so the password must not contain a colon. Used for vcs-facade from the repository step on, and for the teamcity-automation-service client |
| `octopus-security.roles` | Role to permission map; by default `ROLE_COMPONENTS_REGISTRY_EDITOR` and `ROLE_COMPONENTS_REGISTRY_TEMPLATE_CREATOR` map to `PROVISION_COMPONENTS`; it must not be empty |
| `component-provisioning.configurations` | The catalogue: a list of provisioning configurations |
| `component-provisioning.allowed-targets.build-chain-parent-projects` | The build server projects a build chain may be created under (compared exactly, including case; it lists these projects only and, unlike teamcity-automation-service's own allow-list, does not include the projects below them); empty allows nothing. Checked only while `component-provisioning.build-chain.enabled` is true |
| `component-provisioning.build-chain.enabled` | Turns the build chain step on; default `false`. While false, provisioning creates repositories only and the status reports the build chain as `not-started` without calling teamcity-automation-service. While true, provisioning also creates the build chain after the repositories and the status reads the build chain state |
| `components-registry.url` | Base URL of the components registry (required: startup fails without it); used for the component detail call, made with the caller's token |
| `vcs-facade.url` | Base URL of vcs-facade (required: startup fails without it) |
| `artifactory.url` | Base URL of Artifactory, where the template zips are downloaded from |
| `artifactory.token` | The token (from Vault) the service authenticates to Artifactory with |
| `artifactory.repository` | The Artifactory repository that holds the template zips |
| `teamcity-automation-service.url` | Base URL of the build chain automation service, the gateway route (required: startup fails without it) |

The allowed parent projects list defaults to empty, so with the build chain step enabled provisioning is refused until it is configured.

The catalogue is validated at startup; an invalid one stops the application with a message listing every problem. A catalogue entry looks like this:

```yaml
component-provisioning:
  configurations:
    - id: solution
      version: 3
      origins:
        - { componentTemplate: solution }
      repositories:
        - template:
            byLabel:
              helm: "<groupId>:helm-template:<version>"
      buildChain:
        parentProjectId: <project id>
        extraStages:
          - name: "UAT"
```

The `buildChain` block holds these fields. Leaving out `buildChain` means every build chain field is open.

- **Fixed or open:** `parentProjectId`, `minorVersion`, `createRcForce` and `createChecklist`. When the catalogue sets
  one, it is fixed and a caller may not give another value; when it is absent, it is open and the caller must give it while
  the build chain step is enabled (`component-provisioning.build-chain.enabled`); a blank string counts as missing.
- **Catalogue only:** `branchSpec`, `stageOrder` and `extraStages`. They are never open and are not part of the
  resolved view.
- **`extraStages`** each have a `name`, an optional `template`, a `checkout` (`compile` or `none`, default `none`) and
  `parametersFrom`: a map from an earlier stage (`COMPILE` or `RC`) to the parameter names taken from it.
  A name is not blank, has no leading or trailing whitespace, is unique and is not `COMPILE`, `RC` or `RELEASE`. Each
  `parametersFrom` source is `COMPILE` or `RC` and comes before the stage in the stage order (`stageOrder` when given,
  else `COMPILE`, the extra stages in list order, `RC`, `RELEASE`; so taking from `RC` needs a `stageOrder` that puts
  the stage after `RC`). A parameter name fully matches `[A-Za-z0-9._-]+`. A catalogue that breaks these rules does not
  load.
- **`stageOrder`** is optional. When given, it must list `COMPILE`, `RC`, `RELEASE` and every extra stage name, each
  once and nothing else, with `COMPILE` before `RC`, `RC` before `RELEASE`, and `RELEASE` last. A catalogue that breaks
  this does not load. `RC` is required in the order, not in the chain: teamcity-automation creates the RC stage only
  for an explicit, external distribution or with `createRcForce`, and the checklist only together with the RC. When no
  RC is created, its position in the order is skipped. Compile and Release are always created.

### Templates

A repository entry's `template` says what a new repository is filled with. Without a `template` the repository is
created empty. A template is a zip of files in Artifactory. It holds no descriptor: which values go where is
declared here in the catalogue, next to the template's coordinates, so the team that owns the catalogue sees the whole
picture in one place.

```yaml
template:
  byLabel:                                   # the component's labels in the components registry pick the entry
    helm:
      gav: "com.example:helm-template:1.0"
      parameters:
        APP_NAME: componentName              # ${APP_NAME} in the files becomes the component's name
        APP_TITLE: componentDisplayName
    ansible: "com.example:ansible-template:2.1"   # a plain string: no parameters, copied as it is
```

A fixed template has the same block without `byLabel`: `template: { gav: "…", parameters: { … } }`, or just
`template: "<groupId>:<artifactId>:<version>"`.

- **`gav`** is the Maven coordinates `<groupId>:<artifactId>:<version>` of the template zip. The file downloaded is
  `<artifactId>-<version>.zip`, without a classifier.
- **`parameters`** maps a placeholder name to where its value comes from. A name is letters, digits and `_`, and does
  not start with a digit. The value comes from this fixed list, all read from the components registry:

  | `from` | Value |
  |---|---|
  | `componentName` | The component's name |
  | `componentDisplayName` | The component's display name |
  | `componentId` | The component's id (UUID) |

  A new source is added to the service when a template needs one. A catalogue with an unknown `from`, an invalid
  placeholder name or a malformed `gav` does not load.
- **Filling.** Only `${NAME}` for a name declared in `parameters` is replaced. Any other `${…}` stays as it is; there are
  no defaults and no escapes. The replacement applies to every file whose content is valid UTF-8; every other file is
  copied byte for byte. Names of files and directories are not changed. If a declared value is empty in the
  registry for this component, the request is refused with 422 before anything is created.
- **`byLabel`** picks the entry by the component's labels. Before the repository has been created, exactly one of the
  listed labels must be on the component, otherwise the request is refused with 422. If the repository was created but
  is not finished, and the component's labels now name a different template than the one recorded on the repository,
  that is a conflict; the template is never switched. For a finished repository the labels are not read.
- **A missing zip** in Artifactory answers 502, and so does a template zip that cannot be read.

#### What is recorded on the repository

When the service creates a repository it writes a marker as the repository description, and vcs-facade also keeps it in
the root commit. It is one line of ASCII, at most 255 characters (vcs-facade's limit):

```
octopus-provisioning/1 c=<component id> p=<configuration id>@<version> t=<template gav, or -> h=<16 hex>
```

`h` is a checksum of the branch, the template and the filled parameter values, so a repeated request can tell whether
anything it was given has changed. The marker is the reference from then on, not the registry:

- a repository with the marker and commits is **done**, and later changes in the registry are ignored;
- a repository created without a template is **done** as soon as it has the marker: there is nothing to push;
- a repository with the marker but no commits, created from a template, is **unfinished**: a request repeats the creation, unless the branch,
  the template or a parameter value now differs from what the marker records, which is a conflict and nothing is pushed;
- a repository with another description, or none, was not created for this component: the answer is 409 with the
  root commit's marker in the detail, and nothing is written. The caller may choose `useExisting` for it.

#### The build chain state

While the build chain step is enabled, the status asks teamcity-automation-service for the build chain of the
component under the parent project and minor version in effect (the fixed ones of the configuration, else the ones
given as query parameters). Provisioning reads it the same way, with the values of the request, and creates the chain
only when it is `not-started`; it then reports `done`. The configuration it was created from is recorded on it as
`<configuration id>@<version>`, for example `solution@3`.

- `not-started`: there is no such chain and no older one.
- `existing`: there is no such chain, but older ones exist; their project ids are in `detail`.
- `done`: the chain is complete, was made for this component and minor version, is now under the parent project
  (compared exactly, including case) and records the configuration id of the selected configuration. The version is not
  compared, so a finished chain stays `done` when the catalogue version is bumped.
- `conflict`: the chain is complete but differs in one of those, or is incomplete (without a marker of this service, or
  its creation did not finish); `detail` says what was found and what was expected. Provisioning answers 409 for it. A
  create that failed part-way leaves such an incomplete chain, which an operator must resolve before a request can go on.
- `unknown`: an open field has no value, teamcity-automation-service failed, or it reported a state this service does
  not know; `detail` says which. Provisioning answers 502 when it cannot read the chain.

After a 502 from the create, for example on a gateway timeout, the create may still be running, so wait and check the
status before treating it as failed. It can show `not-started` until the TeamCity project exists, then `conflict` while
the chain is incomplete, then `done`. Repeating the request too early, with the same `minorVersion`, cannot create a
second chain, as both creates use the same project id, but one of the two may answer 409. If the other open fields
differ between the two requests, the chain may get the values of either.

The catalogue is refused at startup if the longest marker it can produce (the longest `gav`, including those under
`byLabel`) does not fit in 255 characters.
