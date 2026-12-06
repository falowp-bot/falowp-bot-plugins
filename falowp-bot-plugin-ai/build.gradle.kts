version = "3.0.0-alpha.2.1"

mavenPublishing {
    coordinates(version = project.version.toString())
}

tasks.processResources {
    inputs.property("version", project.version.toString())
    filesMatching("ai-version.properties") {
        expand("version" to project.version.toString())
    }
}

dependencies {
    implementation("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    implementation(project(":falowp-bot-utils-db"))
}
