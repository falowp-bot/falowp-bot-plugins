tasks.jar {
    manifest.attributes["Implementation-Version"] = project.version.toString()
}

dependencies {
    implementation("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    implementation(project(":falowp-bot-utils-db"))
}
