version = "3.0.0-alpha.1.2"

mavenPublishing {
    coordinates(version = project.version.toString())
}

dependencies {
    implementation("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    implementation(project(":falowp-bot-utils-db"))
}
