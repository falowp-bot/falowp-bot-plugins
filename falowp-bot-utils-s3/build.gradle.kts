val awsSdkVersion = "2.61.0"

dependencies {
    api("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    api("software.amazon.awssdk:s3:$awsSdkVersion") {
        //异步请求使用Ktor CIO
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
        exclude(group = "software.amazon.awssdk", module = "apache5-client")
    }
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactive:1.11.0")
}
