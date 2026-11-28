plugins {
    java
}

group = "com.evdawgy"
version = "0.1.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

val javacppVersion = "1.5.11"
val ffmpegVersion = "7.1-$javacppVersion"
// Shockbyte (and most hosts) run Linux x86_64; add more platforms here if needed.
val nativePlatform = "linux-x86_64"

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")

    // FFmpeg through JavaCV, only the pieces we need (keeps the jar much smaller).
    implementation("org.bytedeco:javacv:$javacppVersion") { isTransitive = false }
    implementation("org.bytedeco:javacpp:$javacppVersion")
    implementation("org.bytedeco:javacpp:$javacppVersion:$nativePlatform")
    implementation("org.bytedeco:ffmpeg:$ffmpegVersion")
    implementation("org.bytedeco:ffmpeg:$ffmpegVersion:$nativePlatform")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.processResources {
    filesMatching("plugin.yml") {
        expand("version" to project.version)
    }
}

// Fat jar: bundle FFmpeg + natives inside the plugin.
tasks.jar {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/versions/*/module-info.class", "module-info.class")
}
