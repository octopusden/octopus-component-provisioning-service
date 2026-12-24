package org.octopusden.octopus.provisioning.service.service

import org.octopusden.octopus.provisioning.common.dto.error.ErrorCode
import org.octopusden.octopus.provisioning.common.dto.provisioning.ProvisioningState
import org.octopusden.octopus.provisioning.service.client.ArtifactoryTemplateClient
import org.octopusden.octopus.provisioning.service.client.VcsFacadeRepositoryClient
import org.octopusden.octopus.provisioning.service.exception.ProvisioningException
import org.octopusden.octopus.provisioning.service.model.RepositoryInspection
import org.octopusden.octopus.provisioning.service.model.RepositoryTarget
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import java.io.IOException

@Service
class RepositoryProvisioner(
    private val artifactoryClient: ArtifactoryTemplateClient,
    private val templateFiller: TemplateFiller,
    private val vcsClient: VcsFacadeRepositoryClient,
) {
    /**
     * Downloads and fills the template of [inspection]; null when it has no selection, so the repository is created
     * empty. Writes nothing. [inspection] must be `NOT_STARTED` or `IN_PROGRESS`.
     *
     * @throws ProvisioningException with [ErrorCode.TEMPLATE_INVALID] when the template zip cannot be read; the
     * failure of the download propagates unchanged
     */
    fun prepare(inspection: RepositoryInspection): ByteArray? {
        requireCreatable(inspection)
        return inspection.selection?.let { filledTemplate(it.gav, it.values) }
    }

    /**
     * Creates the repository of [target] with the marker of [inspection], and pushes [content] (from [prepare]) when
     * it is not null. Whether vcs-facade created it or found it done, the repository is done.
     * [inspection] must be `NOT_STARTED` or `IN_PROGRESS`. The failures of vcs-facade propagate unchanged.
     */
    fun create(
        target: RepositoryTarget,
        inspection: RepositoryInspection,
        content: ByteArray?,
    ) {
        requireCreatable(inspection)
        val marker = requireNotNull(inspection.marker) { "The inspection has no marker" }
        vcsClient.create(target.url, marker, target.branch, content)
    }

    private fun requireCreatable(inspection: RepositoryInspection) =
        require(inspection.state == ProvisioningState.NOT_STARTED || inspection.state == ProvisioningState.IN_PROGRESS) {
            "Nothing to create for state ${inspection.state}"
        }

    @Suppress("SwallowedException") // the cause message is part of the answer
    private fun filledTemplate(
        gav: String,
        values: Map<String, String>,
    ): ByteArray {
        val zip = artifactoryClient.download(gav)
        return try {
            templateFiller.fill(zip, values)
        } catch (e: IOException) {
            throw ProvisioningException(
                HttpStatus.BAD_GATEWAY,
                ErrorCode.TEMPLATE_INVALID,
                "Template '$gav' is not a readable zip: ${e.message}",
            )
        }
    }
}
