val awsSdkVersion = "2.60.0"

dependencies {
    implementation("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    api("software.amazon.awssdk:s3:$awsSdkVersion") {
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
    }
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactive:1.11.0")
}
