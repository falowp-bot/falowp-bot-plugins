version = "3.0.0-alpha.2.1"

mavenPublishing {
    coordinates(project.group.toString(), project.name, project.version.toString())
}

dependencies {
    implementation("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    compileOnly(project(":falowp-bot-utils-db"))
    implementation("org.jetbrains.exposed:exposed-jdbc:1.6.1")
    implementation("org.xerial:sqlite-jdbc:3.54.1.0")
    implementation("io.github.kasukusakura:silk-codec:0.0.5")
    testImplementation(kotlin("test-junit"))
}

val ui = layout.projectDirectory.dir("ui")
val npm = if (System.getProperty("os.name").startsWith("Windows")) "npm.cmd" else "npm"
val installUi = tasks.register<Exec>("installUi") {
    description = "安装QQ Native管理界面的依赖"
    workingDir(ui)
    commandLine(npm, "ci", "--no-audit", "--no-fund")
    inputs.files(ui.file("package.json"), ui.file("package-lock.json"))
    outputs.dir(ui.dir("node_modules"))
}
val buildUi = tasks.register<Exec>("buildUi") {
    description = "构建QQ Native管理界面"
    dependsOn(installUi)
    workingDir(ui)
    commandLine(npm, "run", "build")
    inputs.dir(ui.dir("src"))
    inputs.files(
        ui.file("index.html"),
        ui.file("vite.config.ts"),
        ui.file("tsconfig.json"),
        ui.file("package-lock.json")
    )
    outputs.dir(ui.dir("dist"))
}
tasks.processResources {
    dependsOn(buildUi)
    from(ui.dir("dist")) { into("qq-native/ui") }
}

// 源码包包含原生桥接源码，便于复现构建
tasks.named<Jar>("sourcesJar") {
    from("src/main/native") { into("native") }
}
