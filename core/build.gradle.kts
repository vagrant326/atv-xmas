plugins {
    alias(libs.plugins.kotlin.jvm)
}

// No Android dependencies here: effects, frames and the auth arithmetic are tested on the host,
// because the only other way to see them is a release cycle and a look at the TV.
kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}
