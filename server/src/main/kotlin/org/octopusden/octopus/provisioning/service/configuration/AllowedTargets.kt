package org.octopusden.octopus.provisioning.service.configuration

/**
 * Where provisioning may create things. Both lists are empty by default, which allows nothing.
 *
 * @property repositoryGroups the projects or organisations a new repository may be created in (case-insensitive)
 * @property buildChainParentProjects the build server projects a build chain may be created under (case-insensitive)
 */
data class AllowedTargets(
    val repositoryGroups: List<String> = emptyList(),
    val buildChainParentProjects: List<String> = emptyList(),
)
