package org.octopusden.octopus.provisioning.service.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain
import org.octopusden.octopus.provisioning.common.dto.configuration.Origin
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainStatus
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningRequest
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningStatus
import org.octopusden.octopus.provisioning.common.dto.provisioning.RepositoryStatus
import org.octopusden.octopus.provisioning.service.client.ComponentsRegistryClient
import org.octopusden.octopus.provisioning.service.client.dto.ComponentConfiguration
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.client.dto.ComponentOrigin
import org.octopusden.octopus.provisioning.service.client.dto.ComponentOriginType
import org.octopusden.octopus.provisioning.service.client.dto.VcsEntry
import org.octopusden.octopus.provisioning.service.configuration.BuildChainSettings
import org.octopusden.octopus.provisioning.service.configuration.ComponentProvisioningProperties
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.BuildChainInspection
import org.octopusden.octopus.provisioning.service.model.RepositoryInspection
import org.octopusden.octopus.provisioning.service.model.RepositoryTarget
import org.springframework.http.HttpStatus

class ProvisioningServiceTest {
    private val forbidden = ProvisioningException(HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN, "no")
    private val urlA = "ssh://git@git.example.com/team/a.git"
    private val urlB = "ssh://git@git.example.com/team/b.git"
    private val urlC = "ssh://git@git.example.com/team/c.git"
    private val component =
        ComponentDetail(
            "id-1",
            "comp",
            canEdit = true,
            origin = ComponentOrigin(ComponentOriginType.PROFILE, "regular"),
            configurations = listOf(ComponentConfiguration(listOf(VcsEntry(urlA, "main"), VcsEntry(urlA, "main"), VcsEntry(urlB, "main")))),
        )
    private val configuration =
        ProvisioningConfiguration(
            id = "cfg",
            version = 4,
            origins = listOf(Origin(profile = "regular")),
            buildChain = BuildChain(parentProjectId = "Root"),
        )
    private val openChain = configuration.copy(buildChain = BuildChain())
    private val selectable = ProvisioningConfiguration(id = "chosen", version = 2, selectable = true)
    private val request = ProvisioningRequest()
    private val openFields = BuildChainRequest(minorVersion = "1.0", createRcForce = false, createChecklist = true)
    private val chainRequest = ProvisioningRequest(buildChain = openFields)
    private val effectiveChain = configuration.buildChain.filledFrom(openFields)
    private var authorizerFails = false
    private var parentRefused = false
    private var authorizedParent: String? = null
    private var served = component

    private val authorizer =
        mock(ProvisioningAuthorizer::class.java) { invocation ->
            if (authorizerFails) throw forbidden
            if (invocation.method.name == "authorizeBuildChainParent") {
                if (parentRefused) throw forbidden
                authorizedParent = invocation.arguments[0] as String
                return@mock null
            }
            served
        }
    private val registry = mock(ComponentsRegistryClient::class.java)
    private val targets = mock(RepositoryTargets::class.java)
    private val inspector = mock(RepositoryInspector::class.java)
    private val buildChainInspector = mock(BuildChainInspector::class.java)
    private val provisioner = mock(RepositoryProvisioner::class.java)
    private val buildChainProvisioner = mock(BuildChainProvisioner::class.java)
    private val configurationService =
        ProvisioningConfigurationService(ComponentProvisioningProperties(configurations = listOf(configuration, selectable)))
    private val service = serviceWith(enabled = false)

    private fun serviceWith(enabled: Boolean): ProvisioningService {
        val properties = ComponentProvisioningProperties(buildChain = BuildChainSettings(enabled))
        return ProvisioningService(
            authorizer,
            registry,
            configurationService,
            RequestFieldChecker(configurationService, properties),
            targets,
            inspector,
            buildChainInspector,
            provisioner,
            buildChainProvisioner,
            properties,
        )
    }

    private fun target(url: String) = RepositoryTarget(url, "main", false, null)

    private fun inspection(
        state: ProvisioningState,
        detail: String? = null,
        errorCode: ErrorCode? = null,
        marker: String? = null,
    ) = RepositoryInspection(state, detail, marker, errorCode = errorCode)

    /** Plans [urls] for the component: each gets its target and the given inspection. */
    private fun plan(
        vararg planned: Pair<String, RepositoryInspection>,
        used: ProvisioningConfiguration = configuration,
        asked: ProvisioningRequest = request,
    ) {
        val list = planned.map { target(it.first) }
        `when`(targets.of(component, used, asked)).thenReturn(list)
        planned.forEach { (url, inspection) -> `when`(inspector.inspect(target(url), component, used)).thenReturn(inspection) }
    }

    private fun calls(
        mock: Any,
        name: String,
    ) = mockingDetails(mock).invocations.filter { it.method.name == name }

    private fun assertProblem(
        status: HttpStatus,
        errorCode: ErrorCode,
        block: () -> Unit,
    ): ProvisioningException {
        val e = assertThrows<ProvisioningException>(block)
        assertEquals(status, e.status)
        assertEquals(errorCode, e.errorCode)
        return e
    }

    private fun assertNothingWritten() {
        assertEquals(0, calls(provisioner, "prepare").size)
        assertEquals(0, calls(provisioner, "create").size)
    }

    @Test
    fun aForbiddenCallerNeverReachesTheLaterSteps() {
        authorizerFails = true
        assertProblem(HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN) { service.provision("id-1", "token", request) }
        verifyNoInteractions(targets, inspector, provisioner)
    }

    @Test
    fun authorisesWithTheCallersToken() {
        plan()
        service.provision("id-1", "token", request)
        assertEquals("token", calls(authorizer, "authorize").single().arguments[1])
    }

    @Test
    fun withTheBuildChainEnabledTheFixedParentProjectIsAuthorisedEvenWhenTheRequestGivesNone() {
        val asked = ProvisioningRequest(buildChain = openFields)
        plan(asked = asked)
        chainIs(ProvisioningState.DONE)
        serviceWith(enabled = true).provision("id-1", "token", asked)
        assertEquals("Root", authorizedParent)
    }

    @Test
    fun aRefusedParentProjectIsForbiddenBeforeAnythingIsPreparedWrittenOrCreated() {
        parentRefused = true
        assertProblem(HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN) { serviceWith(enabled = true).provision("id-1", "token", chainRequest) }
        verifyNoInteractions(targets, inspector, buildChainInspector, provisioner, buildChainProvisioner)
    }

    @Test
    fun withTheBuildChainEnabledAnOpenParentProjectIsTheRequestedOne() {
        val asked = ProvisioningRequest(configurationId = "chosen", buildChain = openFields.copy(parentProjectId = "Requested"))
        served = component.copy(origin = null)
        `when`(targets.of(served, selectable, asked)).thenReturn(emptyList())
        `when`(buildChainInspector.inspect(served, selectable, "Requested", "1.0")).thenReturn(BuildChainInspection(ProvisioningState.DONE))
        serviceWith(enabled = true).provision("id-1", "token", asked)
        assertEquals("Requested", authorizedParent)
    }

    @Test
    fun withTheBuildChainEnabledAnOpenFieldWithoutAValueIsInvalidBeforeAnyInspection() {
        assertProblem(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST) {
            serviceWith(enabled = true).provision("id-1", "token", request)
        }
        verifyNoInteractions(targets, inspector, provisioner)
    }

    @Test
    fun withTheBuildChainDisabledTheParentProjectIsNeverAuthorised() {
        val asked = ProvisioningRequest(buildChain = BuildChainRequest(parentProjectId = "Root"))
        plan(asked = asked)
        service.provision("id-1", "token", asked)
        plan()
        service.provision("id-1", "token", request)
        assertEquals(0, calls(authorizer, "authorizeBuildChainParent").size)
    }

    private fun enabledService() = serviceWith(enabled = true)

    private fun chainIs(
        state: ProvisioningState,
        detail: String? = null,
    ) {
        `when`(buildChainInspector.inspect(component, configuration, "Root", "1.0")).thenReturn(BuildChainInspection(state, detail))
    }

    private fun assertNoChainCall() {
        verifyNoInteractions(buildChainProvisioner)
    }

    @Test
    fun withTheBuildChainEnabledTheRepositoriesAreCreatedBeforeTheChainAndTheChainIsDone() {
        val missing = inspection(ProvisioningState.NOT_STARTED, marker = "ma")
        plan(urlA to missing, asked = chainRequest)
        chainIs(ProvisioningState.NOT_STARTED)
        val status = enabledService().provision("id-1", "token", chainRequest)
        val order = inOrder(provisioner, buildChainProvisioner)
        order.verify(provisioner).create(target(urlA), missing, null)
        order.verify(buildChainProvisioner).create(component, configuration, effectiveChain)
        assertEquals(BuildChainStatus(ProvisioningState.DONE), status.buildChain)
        assertEquals(listOf(RepositoryStatus(urlA, ProvisioningState.DONE)), status.repositories)
    }

    @Test
    fun theChainIsReadWithTheEffectiveValuesBeforeAnythingIsPrepared() {
        plan(urlA to inspection(ProvisioningState.NOT_STARTED, marker = "ma"), asked = chainRequest)
        chainIs(ProvisioningState.DONE)
        enabledService().provision("id-1", "token", chainRequest)
        verify(buildChainInspector).inspect(component, configuration, "Root", "1.0")
    }

    @Test
    fun aRetryAfterAFailedChainCreateTouchesNoFinishedRepositoryAndCreatesTheChain() {
        plan(urlA to inspection(ProvisioningState.DONE), urlB to inspection(ProvisioningState.EXISTING), asked = chainRequest)
        chainIs(ProvisioningState.NOT_STARTED)
        val failure = ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.TEAMCITY_AUTOMATION_ERROR, "down")
        doThrow(failure).`when`(buildChainProvisioner).create(component, configuration, effectiveChain)
        assertEquals(failure, assertThrows<ProvisioningException> { enabledService().provision("id-1", "token", chainRequest) })
        assertNothingWritten()
    }

    @Test
    fun aRepositoryCreateThatFailsLeavesTheChainUncreated() {
        val first = inspection(ProvisioningState.NOT_STARTED, marker = "ma")
        plan(urlA to first, asked = chainRequest)
        chainIs(ProvisioningState.NOT_STARTED)
        val failure = ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.VCS_FACADE_ERROR, "down")
        `when`(provisioner.create(target(urlA), first, null)).thenThrow(failure)
        assertEquals(failure, assertThrows<ProvisioningException> { enabledService().provision("id-1", "token", chainRequest) })
        assertNoChainCall()
    }

    @Test
    fun aConflictingChainIs409BeforeAnythingIsPreparedOrWritten() {
        plan(urlA to inspection(ProvisioningState.NOT_STARTED, marker = "ma"), asked = chainRequest)
        chainIs(ProvisioningState.CONFLICT, "Project 'P' differs")
        val e =
            assertProblem(HttpStatus.CONFLICT, ErrorCode.BUILD_CHAIN_CONFLICT) {
                enabledService().provision("id-1", "token", chainRequest)
            }
        assertEquals("Project 'P' differs", e.message)
        assertNothingWritten()
        assertNoChainCall()
    }

    @Test
    fun anUnreadableChainIs502BeforeAnythingIsPreparedOrWritten() {
        plan(urlA to inspection(ProvisioningState.NOT_STARTED, marker = "ma"), asked = chainRequest)
        chainIs(ProvisioningState.UNKNOWN, "teamcity-automation-service failed")
        val e =
            assertProblem(HttpStatus.BAD_GATEWAY, ErrorCode.TEAMCITY_AUTOMATION_ERROR) {
                enabledService().provision("id-1", "token", chainRequest)
            }
        assertEquals("teamcity-automation-service failed", e.message)
        assertNothingWritten()
        assertNoChainCall()
    }

    @Test
    fun aFinishedChainIsNotCreatedAgain() {
        plan(asked = chainRequest)
        chainIs(ProvisioningState.DONE)
        val status = enabledService().provision("id-1", "token", chainRequest)
        assertEquals(BuildChainStatus(ProvisioningState.DONE), status.buildChain)
        assertNoChainCall()
    }

    @Test
    fun anExistingChainIsNotCreatedAndItsDetailIsReported() {
        plan(asked = chainRequest)
        chainIs(ProvisioningState.EXISTING, "Older build chains exist: 'P_1'")
        val status = enabledService().provision("id-1", "token", chainRequest)
        assertEquals(BuildChainStatus(ProvisioningState.EXISTING, "Older build chains exist: 'P_1'"), status.buildChain)
        assertNoChainCall()
    }

    private fun existingTarget(url: String) = RepositoryTarget(url, "main", true, null)

    private fun planExisting(
        url: String,
        confirmed: RepositoryInspection,
    ) {
        `when`(targets.of(component, configuration, chainRequest)).thenReturn(listOf(existingTarget(url)))
        `when`(inspector.confirmExists(existingTarget(url))).thenReturn(confirmed)
        `when`(inspector.inspect(existingTarget(url), component, configuration)).thenReturn(inspection(ProvisioningState.EXISTING))
    }

    @Test
    fun aUseExistingRepositoryIsConfirmedWhileTheStepIsEnabledAndTheChainIsCreatedOnIt() {
        planExisting(urlA, inspection(ProvisioningState.EXISTING))
        chainIs(ProvisioningState.NOT_STARTED)
        val status = enabledService().provision("id-1", "token", chainRequest)
        verify(inspector).confirmExists(existingTarget(urlA))
        verify(inspector, never()).inspect(existingTarget(urlA), component, configuration)
        verify(buildChainProvisioner).create(component, configuration, effectiveChain)
        assertEquals(listOf(RepositoryStatus(urlA, ProvisioningState.EXISTING)), status.repositories)
        assertEquals(BuildChainStatus(ProvisioningState.DONE), status.buildChain)
        assertNothingWritten()
    }

    @Test
    fun aMissingUseExistingRepositoryIsInvalidAndNothingIsPreparedWrittenOrCreated() {
        planExisting(urlA, inspection(ProvisioningState.EXISTING))
        val missing = ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST, "missing $urlA")
        `when`(inspector.confirmExists(existingTarget(urlA))).thenThrow(missing)
        val e = assertProblem(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST) {
            enabledService().provision("id-1", "token", chainRequest)
        }
        assertTrue(e.message!!.contains(urlA), e.message)
        assertNothingWritten()
        verifyNoInteractions(buildChainInspector)
        assertNoChainCall()
    }

    @Test
    fun anUnreadableUseExistingRepositoryIsBadGatewayAndNothingIsWritten() {
        planExisting(urlA, inspection(ProvisioningState.UNKNOWN, "vcs-facade failed"))
        val e = assertProblem(HttpStatus.BAD_GATEWAY, ErrorCode.VCS_FACADE_ERROR) {
            enabledService().provision("id-1", "token", chainRequest)
        }
        assertEquals("Repository $urlA: vcs-facade failed", e.message)
        assertNothingWritten()
        assertNoChainCall()
    }

    @Test
    fun withTheBuildChainDisabledAUseExistingRepositoryIsNotConfirmed() {
        `when`(targets.of(component, configuration, request)).thenReturn(listOf(existingTarget(urlA)))
        `when`(inspector.inspect(existingTarget(urlA), component, configuration)).thenReturn(inspection(ProvisioningState.EXISTING))
        service.provision("id-1", "token", request)
        verify(inspector, never()).confirmExists(existingTarget(urlA))
    }

    @Test
    fun statusNeverConfirmsAUseExistingRepositoryEvenWithTheStepEnabled() {
        `when`(registry.getComponent("id-1", "token")).thenReturn(component)
        `when`(targets.of(component, configuration, request)).thenReturn(listOf(existingTarget(urlA)))
        `when`(inspector.inspect(existingTarget(urlA), component, configuration)).thenReturn(inspection(ProvisioningState.EXISTING))
        enabledService().getStatus("id-1", "token")
        verify(inspector, never()).confirmExists(existingTarget(urlA))
    }

    @Test
    fun aRepositoryConflictCreatesNoChain() {
        plan(urlA to inspection(ProvisioningState.CONFLICT, "foreign", ErrorCode.REPOSITORY_EXISTS), asked = chainRequest)
        assertProblem(HttpStatus.CONFLICT, ErrorCode.REPOSITORY_EXISTS) { enabledService().provision("id-1", "token", chainRequest) }
        assertNoChainCall()
    }

    @Test
    fun withTheBuildChainDisabledTheChainIsNeitherReadNorCreated() {
        plan(urlA to inspection(ProvisioningState.NOT_STARTED, marker = "ma"))
        val status = service.provision("id-1", "token", request)
        assertEquals(BuildChainStatus(ProvisioningState.NOT_STARTED), status.buildChain)
        verifyNoInteractions(buildChainInspector)
        assertNoChainCall()
    }

    @Test
    fun filledFromTakesOpenFieldsFromTheRequestAndKeepsFixedOnes() {
        val chain = BuildChain(parentProjectId = "Root", createChecklist = false)
        assertEquals(
            BuildChain(parentProjectId = "Root", minorVersion = "1.0", createRcForce = false, createChecklist = false),
            chain.filledFrom(BuildChainRequest("Other", "1.0", createRcForce = false, createChecklist = true)),
        )
        assertEquals(chain, chain.filledFrom(null))
    }

    @Test
    fun theConfigurationIsSelectedByTheOriginOfTheComponent() {
        plan()
        val status = service.provision("id-1", "token", request)
        assertEquals("cfg", status.configurationId)
        assertEquals(4, status.configurationVersion)
    }

    @Test
    fun aComponentWithoutOriginUsesTheConfigurationIdOfTheRequest() {
        val withoutOrigin = component.copy(origin = null)
        val asked = ProvisioningRequest(configurationId = "chosen")
        val noOriginAuthorizer = mock(ProvisioningAuthorizer::class.java) { withoutOrigin }
        `when`(targets.of(withoutOrigin, selectable, asked)).thenReturn(emptyList())
        val status =
            ProvisioningService(
                noOriginAuthorizer,
                registry,
                configurationService,
                RequestFieldChecker(configurationService, ComponentProvisioningProperties()),
                targets,
                inspector,
                buildChainInspector,
                provisioner,
                buildChainProvisioner,
                ComponentProvisioningProperties(),
            ).provision("id-1", "token", asked)
        assertEquals("chosen", status.configurationId)
        assertEquals(2, status.configurationVersion)
    }

    @Test
    fun aFixedFieldMismatchIsInvalidBeforeAnyInspection() {
        val asked = ProvisioningRequest(buildChain = BuildChainRequest(parentProjectId = "Other"))
        assertProblem(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST) { service.provision("id-1", "token", asked) }
        verifyNoInteractions(targets, inspector, provisioner)
    }

    @Test
    fun aConflictIsFailedWithTheFirstCodeAndNamesEveryConflictingRepository() {
        plan(
            urlA to inspection(ProvisioningState.CONFLICT, "foreign", ErrorCode.REPOSITORY_EXISTS),
            urlB to inspection(ProvisioningState.NOT_STARTED, marker = "m"),
            urlC to inspection(ProvisioningState.CONFLICT, "inputs differ", ErrorCode.REPOSITORY_CONFLICT),
        )
        val e = assertProblem(HttpStatus.CONFLICT, ErrorCode.REPOSITORY_EXISTS) { service.provision("id-1", "token", request) }
        assertEquals("Repository $urlA: foreign\nRepository $urlC: inputs differ", e.message)
        assertNothingWritten()
    }

    @Test
    fun anUnreadableRepositoryIsBadGatewayAndNothingIsWritten() {
        plan(
            urlA to inspection(ProvisioningState.UNKNOWN, "vcs-facade failed"),
            urlB to inspection(ProvisioningState.NOT_STARTED, marker = "m"),
        )
        val e = assertProblem(HttpStatus.BAD_GATEWAY, ErrorCode.VCS_FACADE_ERROR) { service.provision("id-1", "token", request) }
        assertEquals("Repository $urlA: vcs-facade failed", e.message)
        assertNothingWritten()
    }

    @Test
    fun aFailedPrepareStopsBeforeAnyWrite() {
        val first = inspection(ProvisioningState.NOT_STARTED, marker = "ma")
        val second = inspection(ProvisioningState.IN_PROGRESS, marker = "mb")
        plan(urlA to first, urlB to second)
        val failure = ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.TEMPLATE_NOT_FOUND, "missing")
        `when`(provisioner.prepare(first)).thenReturn(null)
        `when`(provisioner.prepare(second)).thenThrow(failure)
        assertEquals(failure, assertThrows<ProvisioningException> { service.provision("id-1", "token", request) })
        assertEquals(0, calls(provisioner, "create").size)
    }

    @Test
    fun aFailedWriteStopsTheLoop() {
        val first = inspection(ProvisioningState.NOT_STARTED, marker = "ma")
        val second = inspection(ProvisioningState.NOT_STARTED, marker = "mb")
        plan(urlA to first, urlB to second)
        val failure = ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.VCS_FACADE_ERROR, "down")
        `when`(provisioner.create(target(urlA), first, null)).thenThrow(failure)
        assertEquals(failure, assertThrows<ProvisioningException> { service.provision("id-1", "token", request) })
        assertEquals(listOf(target(urlA)), calls(provisioner, "create").map { it.arguments[0] })
    }

    @Test
    fun reportsDoneExistingAndCreatedRepositoriesAndWritesOnlyWhatIsNeeded() {
        val content = "zip".toByteArray()
        val missing = inspection(ProvisioningState.NOT_STARTED, marker = "mc")
        plan(
            urlA to inspection(ProvisioningState.DONE),
            urlB to inspection(ProvisioningState.EXISTING),
            urlC to missing,
        )
        `when`(provisioner.prepare(missing)).thenReturn(content)
        val status = service.provision("id-1", "token", request)
        assertEquals(
            ProvisioningStatus(
                componentId = "id-1",
                configurationId = "cfg",
                configurationVersion = 4,
                repositories =
                    listOf(
                        RepositoryStatus(urlA, ProvisioningState.DONE),
                        RepositoryStatus(urlB, ProvisioningState.EXISTING),
                        RepositoryStatus(urlC, ProvisioningState.DONE),
                    ),
                buildChain = BuildChainStatus(ProvisioningState.NOT_STARTED),
            ),
            status,
        )
        assertEquals(1, calls(provisioner, "prepare").size)
        verify(provisioner).create(target(urlC), missing, content)
        assertEquals(1, calls(provisioner, "create").size)
    }

    @Test
    fun aComponentWithoutVcsEntriesGivesAnEmptyList() {
        plan()
        val status = service.provision("id-1", "token", request)
        assertTrue(status.repositories.isEmpty())
        assertEquals(ProvisioningState.NOT_STARTED, status.buildChain?.state)
        assertNothingWritten()
    }

    private fun planStatus(vararg planned: Pair<String, RepositoryInspection>) {
        `when`(registry.getComponent("id-1", "token")).thenReturn(component)
        plan(*planned)
    }

    private fun assertNoWriteAndNoAuthorization() {
        verifyNoInteractions(authorizer, provisioner)
    }

    @Test
    fun statusReadsTheComponentWithTheCallersTokenAndSelectsTheConfigurationByOrigin() {
        planStatus(urlA to inspection(ProvisioningState.DONE))
        val status = service.getStatus("id-1", "token")
        assertEquals("id-1", status.componentId)
        assertEquals("cfg", status.configurationId)
        assertEquals(4, status.configurationVersion)
        assertEquals(listOf(RepositoryStatus(urlA, ProvisioningState.DONE)), status.repositories)
        assertEquals(ProvisioningState.NOT_STARTED, status.buildChain?.state)
        verify(registry).getComponent("id-1", "token")
        assertNoWriteAndNoAuthorization()
    }

    @Test
    fun statusOfAComponentWithoutOriginHasNoConfiguration() {
        `when`(registry.getComponent("id-1", "token")).thenReturn(component.copy(origin = null))
        assertProblem(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.CONFIGURATION_NOT_FOUND) { service.getStatus("id-1", "token") }
        verifyNoInteractions(targets, inspector)
        assertNoWriteAndNoAuthorization()
    }

    @Test
    fun statusReportsAnInvalidRepositoryAsUnknownAndStillReportsTheOthers() {
        val first = inspection(ProvisioningState.DONE)
        planStatus(urlA to first, urlB to first, urlC to first)
        `when`(inspector.inspect(target(urlB), component, configuration))
            .thenThrow(ProvisioningException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.INVALID_REQUEST, "no template"))
        val status = service.getStatus("id-1", "token")
        assertEquals(
            listOf(
                RepositoryStatus(urlA, ProvisioningState.DONE),
                RepositoryStatus(urlB, ProvisioningState.UNKNOWN, "no template"),
                RepositoryStatus(urlC, ProvisioningState.DONE),
            ),
            status.repositories,
        )
    }

    @Test
    fun statusLetsOtherFailuresOfTheInspectorPropagate() {
        planStatus(urlA to inspection(ProvisioningState.DONE))
        val failure = ProvisioningException(HttpStatus.BAD_GATEWAY, ErrorCode.TEMPLATE_NOT_FOUND, "missing")
        `when`(inspector.inspect(target(urlA), component, configuration)).thenThrow(failure)
        assertEquals(failure, assertThrows<ProvisioningException> { service.getStatus("id-1", "token") })
    }

    @Test
    fun statusShowsConflictAndInProgressAsGiven() {
        planStatus(
            urlA to inspection(ProvisioningState.CONFLICT, "foreign", ErrorCode.REPOSITORY_EXISTS),
            urlB to inspection(ProvisioningState.IN_PROGRESS, marker = "m"),
        )
        assertEquals(
            listOf(
                RepositoryStatus(urlA, ProvisioningState.CONFLICT, "foreign"),
                RepositoryStatus(urlB, ProvisioningState.IN_PROGRESS),
            ),
            service.getStatus("id-1", "token").repositories,
        )
        assertNoWriteAndNoAuthorization()
    }

    @Test
    fun statusOfAComponentWithoutVcsEntriesGivesAnEmptyList() {
        planStatus()
        assertTrue(service.getStatus("id-1", "token").repositories.isEmpty())
    }

    private fun statusWithChain(
        enabled: Boolean,
        used: ProvisioningConfiguration,
        asked: BuildChainRequest = BuildChainRequest(),
    ): ProvisioningStatus {
        `when`(registry.getComponent("id-1", "token")).thenReturn(component)
        val configurations = ProvisioningConfigurationService(ComponentProvisioningProperties(configurations = listOf(used)))
        val properties = ComponentProvisioningProperties(buildChain = BuildChainSettings(enabled))
        val chainService =
            ProvisioningService(
                authorizer,
                registry,
                configurations,
                RequestFieldChecker(configurations, properties),
                targets,
                inspector,
                buildChainInspector,
                provisioner,
                buildChainProvisioner,
                properties,
            )
        `when`(targets.of(component, used, request)).thenReturn(emptyList())
        return chainService.getStatus("id-1", "token", asked)
    }

    @Test
    fun statusOfTheBuildChainIsNotStartedAndNotReadWhileTheStepIsDisabled() {
        val status = statusWithChain(enabled = false, used = configuration.copy(buildChain = BuildChain("Root", "1.0")))
        assertEquals(BuildChainStatus(ProvisioningState.NOT_STARTED), status.buildChain)
        verifyNoInteractions(buildChainInspector)
    }

    @Test
    fun statusReadsTheBuildChainWithTheFixedValues() {
        val fixed = configuration.copy(buildChain = BuildChain("Root", "1.0"))
        `when`(buildChainInspector.inspect(component, fixed, "Root", "1.0"))
            .thenReturn(BuildChainInspection(ProvisioningState.CONFLICT, "differs"))
        val status = statusWithChain(enabled = true, used = fixed)
        assertEquals(BuildChainStatus(ProvisioningState.CONFLICT, "differs"), status.buildChain)
    }

    @Test
    fun statusReadsTheBuildChainWithTheOpenValuesOfTheCaller() {
        `when`(buildChainInspector.inspect(component, openChain, "Team", "2.1")).thenReturn(BuildChainInspection(ProvisioningState.DONE))
        val status = statusWithChain(enabled = true, used = openChain, asked = BuildChainRequest("Team", "2.1"))
        assertEquals(BuildChainStatus(ProvisioningState.DONE), status.buildChain)
    }

    @Test
    fun statusFixedBuildChainValuesWinOverDifferentOnesOfTheCaller() {
        val fixed = configuration.copy(buildChain = BuildChain("Root", "1.0"))
        `when`(buildChainInspector.inspect(component, fixed, "Root", "1.0")).thenReturn(BuildChainInspection(ProvisioningState.DONE))
        val status = statusWithChain(enabled = true, used = fixed, asked = BuildChainRequest("Other", "9.9"))
        assertEquals(ProvisioningState.DONE, status.buildChain?.state)
    }

    @Test
    fun statusOfTheBuildChainIsUnknownWithoutAnOpenValueAndNotRead() {
        val status = statusWithChain(enabled = true, used = openChain, asked = BuildChainRequest(parentProjectId = " "))
        assertEquals(ProvisioningState.UNKNOWN, status.buildChain?.state)
        assertTrue(status.buildChain!!.detail!!.contains("parentProjectId and minorVersion"), status.buildChain?.detail)
        verifyNoInteractions(buildChainInspector)
    }

    @Test
    fun statusNamesOnlyTheMissingBuildChainValue() {
        val status = statusWithChain(enabled = true, used = openChain, asked = BuildChainRequest(parentProjectId = "Team"))
        assertTrue(status.buildChain!!.detail!!.contains("minorVersion") && !status.buildChain!!.detail!!.contains("parentProjectId"))
        verifyNoInteractions(buildChainInspector)
    }
}
