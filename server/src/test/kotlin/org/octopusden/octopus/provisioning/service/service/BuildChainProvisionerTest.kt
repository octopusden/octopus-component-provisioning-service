package org.octopusden.octopus.provisioning.service.service

import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain
import org.octopusden.octopus.provisioning.common.dto.configuration.ExtraStage
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.common.dto.provisioning.BuildChainRequest
import org.octopusden.octopus.provisioning.service.client.TeamcityAutomationClient
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.CreateBuildChainRequest
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.ExtraStageDTO
import java.util.UUID
import org.octopusden.octopus.provisioning.common.dto.configuration.StageCheckout as CatalogueCheckout
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.StageCheckout as AutomationCheckout

class BuildChainProvisionerTest {
    private val uuid = UUID.fromString("11111111-1111-1111-1111-111111111111")
    private val component = ComponentDetail(uuid.toString(), "comp")
    private val client = mock(TeamcityAutomationClient::class.java)
    private val provisioner = BuildChainProvisioner(client)
    private val uatParameters = mapOf("COMPILE" to listOf("A", "B"), "RC" to listOf("C"))

    private fun configuration(buildChain: BuildChain) = ProvisioningConfiguration(id = "solution", version = 4, buildChain = buildChain)

    private fun create(
        buildChain: BuildChain,
        requested: BuildChainRequest? = null,
    ) = provisioner.create(component, configuration(buildChain), buildChain.filledFrom(requested))

    @Test
    fun aFullyFixedConfigurationIsPassedOnAsItIs() {
        create(
            BuildChain(
                parentProjectId = "Root",
                minorVersion = "1.2",
                createRcForce = true,
                createChecklist = false,
                branchSpec = "+:refs/heads/*",
                stageOrder = listOf("COMPILE", "UAT", "RC", "RELEASE"),
                extraStages =
                    listOf(
                        ExtraStage("UAT", "uat-template", CatalogueCheckout.COMPILE, uatParameters),
                        ExtraStage("Docs"),
                    ),
            ),
        )
        verify(client).create(
            CreateBuildChainRequest(
                parentProjectId = "Root",
                component = "comp",
                minorVersion = "1.2",
                componentId = uuid,
                provisioningConfiguration = "solution@4",
                createChecklist = false,
                createRcForce = true,
                branchSpec = "+:refs/heads/*",
                extraStages =
                    listOf(
                        ExtraStageDTO("UAT", "uat-template", AutomationCheckout.COMPILE, uatParameters),
                        ExtraStageDTO("Docs", null, AutomationCheckout.NONE, emptyMap()),
                    ),
                stageOrder = listOf("COMPILE", "UAT", "RC", "RELEASE"),
            ),
        )
    }

    @Test
    fun openFieldsAreTakenFromTheRequestAndNullsPassThrough() {
        create(BuildChain(), BuildChainRequest("Team", "2.1", createRcForce = false, createChecklist = true))
        verify(client).create(
            CreateBuildChainRequest(
                parentProjectId = "Team",
                component = "comp",
                minorVersion = "2.1",
                componentId = uuid,
                provisioningConfiguration = "solution@4",
                createChecklist = true,
                createRcForce = false,
                branchSpec = null,
                extraStages = emptyList(),
                stageOrder = null,
            ),
        )
    }

    @Test
    fun fixedFieldsWinOverDifferentRequestedOnes() {
        create(
            BuildChain(parentProjectId = "Root", minorVersion = "1.2", createRcForce = true, createChecklist = true),
            BuildChainRequest("Other", "9.9", createRcForce = false, createChecklist = false),
        )
        verify(client).create(
            CreateBuildChainRequest(
                parentProjectId = "Root",
                component = "comp",
                minorVersion = "1.2",
                componentId = uuid,
                provisioningConfiguration = "solution@4",
                createChecklist = true,
                createRcForce = true,
                branchSpec = null,
                extraStages = emptyList(),
                stageOrder = null,
            ),
        )
    }
}
