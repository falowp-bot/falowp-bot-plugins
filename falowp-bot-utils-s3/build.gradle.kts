dependencies {
    implementation("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    api(platform("software.amazon.awssdk:bom:2.60.0"))
    api("software.amazon.awssdk:s3")
    implementation("software.amazon.awssdk:netty-nio-client")
}
