dependencies {
    implementation(project(":falowp-bot-utils-db"))
    api("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    //登录二维码
    implementation("com.google.zxing:javase:3.5.4")
}
