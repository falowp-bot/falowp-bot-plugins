val kotlinVersion: String = project.property("kotlinVersion").toString()
val falowpBotVersion: String = project.property("falowpBotVersion").toString()

plugins {
    kotlin("jvm") version "2.5.0"
    id("io.github.ben-manes.versions") version "0.67.0"
    id("com.vanniktech.maven.publish") version "0.37.0"
    id("maven-publish")
    signing
}


group = "com.blr19c.falowp"
version = falowpBotVersion

repositories {
    mavenCentral()
    mavenLocal()
}

kotlin {
    jvmToolchain(25)
}

subprojects {
    plugins.apply("kotlin")

    kotlin {
        version = kotlinVersion
        jvmToolchain(25)
    }

    plugins.apply("maven-publish")
    plugins.apply("com.vanniktech.maven.publish")
    plugins.apply("signing")

    group = rootProject.group
    version = rootProject.version

    repositories {
        mavenCentral()
        mavenLocal()
    }

    // 模块根包与子项目名一一对应，独立打包与合并打包共用同一份版本信息
    tasks.processResources {
        val component = project.name.removePrefix("falowp-bot-")
        val namespace = if (component.startsWith("adapter-")) "adapter" else "plugins"
        val module = component.substringAfter('-').replace("-", "")
        val packageName = "com.blr19c.falowp.bot.$namespace.$module"
        val moduleVersion = project.version.toString()
        inputs.property("moduleVersion", moduleVersion)
        from(rootProject.layout.projectDirectory.file("gradle/module.version")) {
            into("META-INF/falowp")
            rename { "$packageName.version" }
            expand("version" to moduleVersion)
        }
    }

    tasks.register<Jar>("sourcesJar") {
        description = "sources"
        archiveClassifier.set("sources")
        from(sourceSets.main.get().allSource)
    }

    tasks.named("assemble") {
        dependsOn("plainJavadocJar", "sourcesJar")
    }


    mavenPublishing {
        publishToMavenCentral()
        signAllPublications()
        coordinates(
            groupId = project.group.toString(),
            artifactId = project.name,
            version = project.version.toString()
        )
        pom {
            name.set("${project.group}:${project.name}")
            description.set("FalowpBot plugin")
            url.set("https://github.com/falowp-bot")

            scm {
                url.set("https://github.com/falowp-bot/falowp-bot-plugins")
                connection.set("scm:git:https://github.com/falowp-bot/falowp-bot-plugins.git")
                developerConnection.set("scm:git:ssh://git@github.com/falowp-bot/falowp-bot-plugins.git")
            }

            licenses {
                license {
                    name.set("GPL-3.0 license")
                    url.set("https://www.gnu.org/licenses/agpl-3.0.txt")
                }
            }

            developers {
                developer {
                    id.set("falowp")
                    name.set("falowp")
                    organization.set("falowp")
                    organizationUrl.set("https://falowp.blr19c.com")
                    timezone.set("+8")
                    roles.set(listOf("owner"))
                }
            }
        }
    }

    signing {
        val key = findProperty("signingInMemoryKey") as String?
        val pass = findProperty("signingInMemoryKeyPassword") as String?
        if (!key.isNullOrBlank() && !pass.isNullOrBlank()) {
            useInMemoryPgpKeys(key, pass)
        } else {
            // 本地签名使用 GnuPG，Homebrew 安装时可通过 signing.gnupg.executable 指定路径
            useGpgCmd()
        }
        sign(publishing.publications)
    }
}

/**
 * 两个渲染器共用标识原图，按各自的资源路径独立打包
 */
fun Project.includeLogo(path: String) {
    val logos = copySpec {
        from(rootProject.layout.projectDirectory.dir("assets/logo")) {
            include("falowp-bot.svg", "falowp-bot.png", "falowp-bot.jpg", "falowp-bot.webp")
        }
        into(path)
    }
    tasks.processResources {
        with(logos)
    }
    tasks.named<Jar>("sourcesJar") {
        with(logos)
    }
}

project(":falowp-bot-utils-image").includeLogo("image")
project(":falowp-bot-utils-browser").includeLogo("plugins/browser/logo")
