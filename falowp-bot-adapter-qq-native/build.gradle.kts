dependencies {
    api("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    implementation("com.webauthn4j:webauthn4j-core:0.32.1.RELEASE")
    implementation("io.github.kasukusakura:silk-codec:0.0.5")

    //共享数据源由应用按需引入，本地消息记录和管理台审计使用SQLite
    compileOnly(project(":falowp-bot-utils-db"))
    runtimeOnly("org.xerial:sqlite-jdbc:3.54.1.0")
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
    inputs.dir(rootProject.layout.projectDirectory.dir("assets/logo"))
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
    from(ui.dir("dist")) {
        include("index.html", "assets/**", "falowp-bot.svg")
        into("qq-native/ui")
    }
}

// 源码包包含原生桥接源码，便于复现构建
tasks.named<Jar>("sourcesJar") {
    from("src/main/native") { into("native") }
}
