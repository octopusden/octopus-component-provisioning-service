package org.octopusden.octopus.provisioning.service.configuration

/**
 * Where provisioning may create things. The list is empty by default, which allows nothing.
 *
 * @property buildChainParentProjects the build server projects a build chain may be created under (compared exactly, including case)
 */
data class AllowedTargets(
    val buildChainParentProjects: List<String> = emptyList(),
)
