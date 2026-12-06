version = "3.0.0-alpha.1.3"

mavenPublishing {
    coordinates(version = project.version.toString())
}

dependencies {
    implementation("com.blr19c.falowp:falowp-bot-system:3.0.0-alpha.1.1")
    implementation(project(":falowp-bot-utils-db"))
}
