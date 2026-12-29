plugins {
    kotlin("jvm") version "2.1.10"
    application
}

// One copy of each reader: compile the Android app's plain Kotlin files from where they are.
val android = "../android/app/src"
val shared = listOf("Article.kt", "PublicationDates.kt", "account/CancellableCall.kt", "discovery/ArticleText.kt",
    "discovery/PublicWeb.kt", "discovery/StructuredDate.kt", "discovery/XPost.kt")
val sharedTests = listOf("discovery/ArticleTextTest.kt", "discovery/XPostTest.kt", "account/CancellableCallTest.kt")
val copyShared = tasks.register<Sync>("copyShared") {
    from("$android/main/java/dev/parallax/app") { include(shared); into("main/dev/parallax/app") }
    from("$android/test/java/dev/parallax/app") { include(sharedTests); into("test/dev/parallax/app") }
    into(layout.buildDirectory.dir("shared"))
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.srcDir(copyShared.map { it.destinationDir.resolve("main") })
    sourceSets["test"].kotlin.srcDir(copyShared.map { it.destinationDir.resolve("test") })
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.google.api-client:google-api-client:2.9.4")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("org.xerial:sqlite-jdbc:3.55.0.0")
    runtimeOnly("org.slf4j:slf4j-nop:1.7.36")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
}

application {
    // Windows reaches a server inside WSL only through a plain IPv4 socket. Java opens an IPv6 one by default.
    applicationDefaultJvmArgs = listOf("-Djava.net.preferIPv4Stack=true")
    mainClass.set("dev.parallax.desk.MainKt")
    applicationName = "parallax-desk"
}
tasks.test {
    useJUnit()
    // The crash test starts its own JVM so it can kill the worker without shutting down Gradle.
    doFirst { systemProperty("desk.test.classpath", classpath.asPath) }
}

// Serves an invented story for check-page.mjs.
tasks.register<JavaExec>("demo") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.parallax.desk.Demo")
    args(providers.gradleProperty("port").getOrElse("4799"))
}

// Compare the read-only TypeScript API with Kotlin on a disposable desk.
tasks.register<JavaExec>("readContract") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.parallax.desk.ReadContract")
    args(layout.buildDirectory.dir("read-contract").get().asFile.absolutePath)
}

// The reference binary keeps its legacy API while the standalone page uses v1.
tasks.processResources {
    from("web") {
        include("*.html", "*.js", "*.css", "*.svg", "story.webp")
        into("web")
        filesMatching("index.html") {
            filter { line -> line.replace(" data-api=\"v1\"", "").replace("<link rel=\"manifest\" href=\"/manifest.webmanifest\">", "") }
        }
    }
}
