# Architecture

The component provisioning service serves the provisioning-configuration catalogue: for each kind of component, which repository templates, build chain options and extra stages it gets when it is provisioned. It also provisions the repositories of a component and creates their build chain while that step is enabled, and reports their state and that of the build chain. This page says which module owns what and how a request flows. Class-level detail is left to the code.

## Modules

```mermaid
flowchart TD
    client["client (later)"] -.-> common
    portal["portal (another repository, later)"] -.-> client
    ft["ft (later)"] -.-> client
    server --> common
    server --> registry["components registry"]
    server --> vcs["vcs-facade"]
    server --> automation["build chain automation service"]
    server --> artifactory["Artifactory: template zips"]
```

An arrow means "depends on". Dashed parts do not exist yet.

| Module | Owns | May depend on | Must never depend on |
| --- | --- | --- | --- |
| `common` | The wire contract: the catalogue types, the provisioning request, status and resolved-configuration types, and the error codes | only Jackson annotations | anything |
| `server` | The Spring Boot service | `common`, later the clients of the services it calls | `client`, `ft` |
| `client` (later) | The Feign client for the API | `common` | `server` |
| `ft` (later) | The functional tests, run against a started server | `client` | `server` |

Why each rule:

- **`common` depends only on Jackson annotations**, because every caller imports it: whatever it depends on, every caller pulls in.
- **`server` never sees `client` or `ft`.** The service does not call itself and knows nothing about who calls it.
- **`client` never sees `server`.** A caller needs the HTTP contract, not Spring Boot and Tomcat.
- **`ft` talks to the service over HTTP** through `client`, like any other caller.

Gradle enforces the dependency rules: a module cannot import what its build file does not declare. This page holds the reasons.

### What `common` holds

`common` holds only types that cross the wire: what callers send and receive. Types that never leave the service (what it reads from other systems, parsed markers, template descriptors, internal plans) live in `server`.

The types sit in `org.octopusden.octopus.provisioning.common.dto`, in sub-packages by API area:

| Package | For |
| --- | --- |
| `dto.configuration` | The catalogue: `ProvisioningConfiguration` and its parts (`Origin`, `RepositoryEntry`, `TemplateRef`, `TemplateSpec`, `TemplateValue`, `BuildChain`, `ExtraStage`) |
| `dto.resolved` | The answer to "which configuration serves this origin": `ResolvedConfiguration`, with each field marked fixed or open |
| `dto.provisioning` | Provisioning: the request a caller sends (`ProvisioningRequest`) and the status it gets back (`ProvisioningStatus`, `ProvisioningState`) |
| `dto.error` | `ErrorCode`, the codes clients branch on |

## Request flow

The service declares these endpoints:

| Endpoint | Answers |
| --- | --- |
| `GET /rest/api/1/configurations` | The catalogue, as configured |
| `GET /rest/api/1/configurations?profile=…` or `?componentTemplate=…[&componentTemplateVersion=…]`, with `url=…` repeatable | The `ResolvedConfiguration` for that origin: each field fixed or open, and the repository entry that matched each URL: the first whose `urlRegex` matches the whole URL, else the default entry. Reads the catalogue only. Answers 400 for a parameter combination that is not allowed, and 422 when the origin has no configuration |
| `GET /rest/api/1/components/{id}/provisioning` | The `ProvisioningStatus`: the state of each repository, read from the markers on them, and the build chain, read from the build chain automation service while `component-provisioning.build-chain.enabled` is true (else `not-started`, and the service is not called). Optional query parameters `parentProjectId` and `minorVersion` give the build chain fields the configuration leaves open; without them the chain is `unknown`. Open to any authenticated user and read-only. Answers 404 for an unknown component and 422 when the component has no origin or its origin has no configuration; a repository whose template cannot be selected is `unknown`, and a conflict, of a repository or of the build chain, is shown as `conflict`, not 409 |
| `POST /rest/api/1/components/{id}/provisioning` | Provisions the repositories, or continues after a failure, from a `ProvisioningRequest`; safe to repeat. While `component-provisioning.build-chain.enabled` is true it also confirms with vcs-facade that each `useExisting` repository exists (422 when it does not), reads the build chain first and creates it, after the repositories, when it is `not-started`; a `done` or `existing` chain is left alone and reported as found. Answers 409 when a repository or the build chain conflicts and 502 when one cannot be read (or a template cannot be prepared), and then writes nothing; it answers 422 from the chain create for a component teamcity-automation-service cannot build a chain for, after the repositories are created; a failed or partial chain create leaves the repositories, and the next request answers 409 for a partial chain. While the setting is false the build chain is neither read nor created and is reported `not-started` |

`{id}` is the component's id in the components registry. One handler serves `GET .../configurations`: with `profile` or `componentTemplate` it resolves the origin, otherwise it returns the catalogue. An origin with no configuration answers 422, not 404.

```
caller ── GET /rest/api/1/configurations ──► security library: valid token?
                                               └─► ProvisioningConfigurationController
                                                     └─► ProvisioningConfigurationService
                                                           └─► ComponentProvisioningProperties
                                                                 (bound from Spring Cloud Config)

caller ── /rest/api/1/components/{id}/provisioning ──► security library ──► ProvisioningController
                                                                              └─► ProvisioningService
                                                                                    (GET: ComponentsRegistryClient with the caller's token → configuration
                                                                                     → RepositoryTargets → RepositoryInspector, read-only
                                                                                     → BuildChainInspector, read-only, only while the build chain step is enabled)
                                                                                    (POST: ProvisioningAuthorizer → configuration
                                                                                     → RequestFieldChecker → RepositoryTargets
                                                                                     → RepositoryInspector, all read-only
                                                                                     → BuildChainInspector, read-only, only while the build chain step is enabled
                                                                                     → RepositoryProvisioner: prepare all, then create
                                                                                     → BuildChainProvisioner: create the chain, only while the step is enabled
                                                                                       and the chain is not started)
```

Every endpoint except the actuator and the Swagger UI needs a valid Keycloak token. The shared security library checks it before the controller runs. Any authenticated user may read the catalogue and the provisioning status.

Only `common` types cross the wire, in both directions.

Errors are Spring `ProblemDetail` (`application/problem+json`, `type` `about:blank`) with an `errorCode` member, built in one `@RestControllerAdvice`, `ExceptionInfoHandler`.

Provisioning adds these parts behind a provisioning API. Built: the authorization, the configuration selector, the repository targets, inspector and provisioner, the build chain inspector and provisioner, the status reader and the coordinator.

- **Authorization** (`ProvisioningAuthorizer`, built): before anything else, checks that the caller holds the `PROVISION_COMPONENTS` permission and that the components registry says they may edit the component. Once the configuration is selected, and only while `component-provisioning.build-chain.enabled` is true, `authorizeBuildChainParent` checks that the build chain parent project in effect (the fixed one of the configuration, else the requested one) is in the allowed parent projects from `component-provisioning.allowed-targets`. Any failed check answers 403 with `FORBIDDEN`.
- **Configuration Selector** (`ProvisioningConfigurationService`, built): picks the provisioning configuration by the component's origin, or by an explicit id for a component without one.
- **Repository Initializer** (`RepositoryTargets`, `RepositoryInspector`, `RepositoryProvisioner`, built): for a repository that still needs it, downloads the template zip, fills it in and asks vcs-facade to create the repository.
- **Build Chain Initializer** (`BuildChainProvisioner`, built): builds the request for the build chain automation service from the build chain of the configuration with its open fields filled from the request (`filledFrom`), and calls it once.
- **Coordinator** (`ProvisioningService`): runs the steps in order, repositories first, then the build chain, which is read before anything is written and created only while the build chain step is enabled and the chain is not started; stops on a conflict and never rolls a step back. A caller retries by repeating the request.
- **Status Reader** (`ProvisioningService.getStatus` with `RepositoryInspector` and `BuildChainInspector`, built): reads the state of each created resource and interprets the marker the service left on it. `BuildChainInspector` asks the build chain automation service, only while the build chain step is enabled, and compares what it recorded (component, minor version, parent project, configuration id; not the configuration version) with what is expected.

They call, with the caller's token, the components registry; with a technical account (HTTP Basic auth through the gateway, which turns it into a Bearer token), vcs-facade (through `VcsFacadeRepositoryClient`, which turns its answers into `ProvisioningException`s) and the build chain automation service (through `TeamcityAutomationClient`, which turns its answers into `ProvisioningException`s; read by the status and by provisioning, which also creates the chain through it once); and, with a bearer token, Artifactory for the template zips.

## Inside the server

The server's packages are grouped by role, so a new piece has one obvious place:

```
org.octopusden.octopus.provisioning.service
├── controller/      HTTP only: ProvisioningConfigurationController, ProvisioningController, advice/ExceptionInfoHandler
├── service/         the use case: ProvisioningConfigurationService, ProvisioningService, ProvisioningAuthorizer,
│                    RequestFieldChecker (a fixed field given a different value, or while the build chain step is enabled an open one missing or blank, or a requested minor version with characters other than letters, digits and dots, is a 422), TemplateFiller (fills a template zip), RepositoryTargets (which repositories and what each
│                    should be), TemplateSelector (picks the template and its values), RepositoryInspector (classifies
│                    a repository from vcs-facade's state, read-only), RepositoryProvisioner (prepares the filled template of a repository, then creates it),
│                    BuildChainInspector (classifies the build chain from teamcity-automation's state, read-only),
│                    BuildChainProvisioner (creates the build chain in teamcity-automation), EffectiveBuildChain.kt (`filledFrom`: the open build chain fields filled from the request)
├── client/          calls to other services: ComponentsRegistryClient, ArtifactoryTemplateClient, VcsFacadeRepositoryClient, TeamcityAutomationClient
│   └── dto/         the registry's response types: ComponentDetail, ComponentConfiguration, VcsEntry, ComponentOrigin, ComponentOriginType
├── security/        the caller's permissions, on octopus-security-common: ProvisioningPermissionEvaluator
├── model/           plain domain value types: ProvisioningMarker, ConfigurationRef, RepositoryTarget, TemplateSelection, RepositoryInspection, BuildChainInspection
├── exception/       the failure the API reports with an HTTP status and error code: ProvisioningException
└── configuration/   properties and wiring: ComponentProvisioningProperties, ArtifactoryProperties, VcsFacadeProperties,
                     TechnicalAccountProperties, WebSecurityConfig
```

| Package | May use | Never uses |
| --- | --- | --- |
| `controller` | `service`, `exception`; only `common` types in and out | `configuration` |
| `service` | `configuration` (the catalogue properties), `client`, `security`, `model`, `exception` | `controller` |
| `client` | `configuration` (the service URL), `exception` | `controller`, `service` |
| `security` | only `octopus-security-common` | `controller`, `service`, `client`, `configuration` |
| `model` | only `common` | `controller`, `service`, `client`, `configuration`, `security` |
| `exception` | only the `common` error codes | `controller`, `service`, `client`, `configuration` |
| `configuration` | everything, to wire it (its catalogue check uses `model`) | — |

Dependencies point one way: `controller → service → client → configuration`; `security` is a leaf used by `service`, `model` is a leaf used by `configuration` and `service`, and `exception` is the shared failure type, used by all of them. The `common` catalogue types double as the properties model, so the service returns them without mapping.

What each part does on a request:

- the controller only translates HTTP;
- the service returns the catalogue;
- the properties hold the catalogue as the configuration server provides it.

## Boundaries

- **The catalogue is per-environment configuration.** It is validated at startup (an invalid catalogue stops the application); adding a kind of component is a configuration change, not a code change.
- **There is no database.** The state of a provisioning is read from markers on the resources the service created.
- **The service never talks to the VCS or the build server directly.** It goes through vcs-facade and the build chain automation service, so their rules stay in one place each.