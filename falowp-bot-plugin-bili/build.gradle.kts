dependencies {
    api("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    implementation(project(":falowp-bot-utils-db"))

    //登录二维码仅需生成PNG
    implementation("com.google.zxing:javase:3.5.4") {
        exclude(group = "org.jcommander", module = "jcommander")
        exclude(group = "com.github.jai-imageio", module = "jai-imageio-core")
    }
}
