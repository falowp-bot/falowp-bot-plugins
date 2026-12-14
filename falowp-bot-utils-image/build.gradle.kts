dependencies {
    implementation("com.blr19c.falowp:falowp-bot-system:${rootProject.version}")
    implementation("com.google.zxing:core:3.5.4")
    implementation("org.apache.commons:commons-compress:1.28.0") {
        exclude(group = "commons-codec", module = "commons-codec")
    }

    //显式声明运行时版本，确保仅使用Maven POM的项目也能获得相同版本
    runtimeOnly("commons-codec:commons-codec:1.23.0")
    runtimeOnly("com.twelvemonkeys.imageio:imageio-webp:3.15.3")
}
