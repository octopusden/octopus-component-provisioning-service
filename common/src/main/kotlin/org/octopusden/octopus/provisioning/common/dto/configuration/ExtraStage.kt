package org.octopusden.octopus.provisioning.common.dto.configuration

/**
 * A build chain stage added to the standard ones.
 *
 * @property parametersFrom the parameter names to take from an earlier stage, `COMPILE` or `RC`, by stage
 */
data class ExtraStage(
    val name: String,
    val template: String? = null,
    val checkout: StageCheckout = StageCheckout.NONE,
    val parametersFrom: Map<String, List<String>> = emptyMap(),
)
