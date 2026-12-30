plugins { id("org.jetbrains.kotlin.jvm") }

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation("org.bouncycastle:bcpg-jdk18on:1.82")
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    // Real requests to the site only when asked: gradle :core:test -Plive
    val live = providers.gradleProperty("live").isPresent
    systemProperty("live", live)
    if (live) outputs.upToDateWhen { false }
    testLogging { showStandardStreams = true; events("failed", "skipped") }
}
