package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.configuration.BuildChain
import org.octopusden.octopus.provisioning.common.dto.configuration.ExtraStage
import org.octopusden.octopus.provisioning.common.dto.configuration.ProvisioningConfiguration
import org.octopusden.octopus.provisioning.service.client.TeamcityAutomationClient
import org.octopusden.octopus.provisioning.service.client.dto.ComponentDetail
import org.octopusden.octopus.provisioning.service.model.ConfigurationRef
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.CreateBuildChainRequest
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.ExtraStageDTO
import org.springframework.stereotype.Service
import java.util.UUID
import org.octopusden.octopus.provisioning.common.dto.configuration.StageCheckout as CatalogueCheckout
import org.octopusden.octopus.teamcityautomationservice.client.common.dto.StageCheckout as AutomationCheckout

@Service
class BuildChainProvisioner(
    private val client: TeamcityAutomationClient,
) {
    /**
     * Creates the build chain of [component] in teamcity-automation from [buildChain], the build chain of
     * [configuration] with its open fields filled (see [filledFrom]); [configuration] is recorded on the chain.
     * Call it only for a chain that was read as not started. A failed create is not retried here:
     * the failures of [TeamcityAutomationClient] propagate unchanged.
     */
    fun create(
        component: ComponentDetail,
        configuration: ProvisioningConfiguration,
        buildChain: BuildChain,
    ) {
        // the field checker has refused an open field without a value
        client.create(
            CreateBuildChainRequest(
                parentProjectId = requireNotNull(buildChain.parentProjectId),
                component = component.name,
                minorVersion = requireNotNull(buildChain.minorVersion),
                componentId = UUID.fromString(component.id),
                provisioningConfiguration = ConfigurationRef(configuration.id, configuration.version).format(),
                createChecklist = requireNotNull(buildChain.createChecklist),
                createRcForce = requireNotNull(buildChain.createRcForce),
                branchSpec = buildChain.branchSpec,
                extraStages = buildChain.extraStages.map(::toAutomation),
                stageOrder = buildChain.stageOrder,
            ),
        )
    }

    private fun toAutomation(stage: ExtraStage) =
        ExtraStageDTO(
            name = stage.name,
            template = stage.template,
            checkout =
                when (stage.checkout) {
                    CatalogueCheckout.COMPILE -> AutomationCheckout.COMPILE
                    CatalogueCheckout.NONE -> AutomationCheckout.NONE
                },
            parametersFrom = stage.parametersFrom,
        )
}
