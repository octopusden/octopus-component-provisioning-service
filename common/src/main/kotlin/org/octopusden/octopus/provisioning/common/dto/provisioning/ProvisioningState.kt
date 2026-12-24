package org.octopusden.octopus.provisioning.common.dto.provisioning

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * The state of a repository or of the build chain. On the wire each constant is its kebab-case name:
 * `not-started`, `in-progress`, `done`, `existing`, `conflict` and `unknown`.
 */
enum class ProvisioningState {
    /** Nothing has been created yet. */
    @JsonProperty("not-started")
    NOT_STARTED,

    /** A repository whose content is still pending. An incomplete build chain is a `conflict`, not in progress. */
    @JsonProperty("in-progress")
    IN_PROGRESS,

    /** The step is finished. */
    @JsonProperty("done")
    DONE,

    /** A repository or an older build chain that this service did not create. */
    @JsonProperty("existing")
    EXISTING,

    /** What was found conflicts with the request; the finding is in `detail`. */
    @JsonProperty("conflict")
    CONFLICT,

    /** Reading the state failed. */
    @JsonProperty("unknown")
    UNKNOWN,
}
