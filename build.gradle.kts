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
            //如果本地gpg采用homebrew安装 需要手动指定位置
            //signing.gnupg.executable=/opt/homebrew/bin/gpg
            //如果本地gpg出现无法输入密码问题 请尝试
            //brew install pinentry-mac
            //echo "pinentry-program /opt/homebrew/bin/pinentry-mac" >> ~/.gnupg/gpg-agent.conf
            //gpgconf --kill gpg-agent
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
