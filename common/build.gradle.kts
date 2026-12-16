// Catalogue and wire DTOs; the only dependency is the Jackson annotations they carry.
apply(from = rootProject.file("gradle/publishing.gradle.kts"))

dependencies {
    api("com.fasterxml.jackson.core:jackson-annotations:2.21")
}
