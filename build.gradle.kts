plugins {
    id("com.android.application") version "8.13.2" apply false
    id("io.gitlab.arturbosch.detekt") version "1.23.8"
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    config.setFrom(files("config/detekt/detekt.yml"))
    source.setFrom(
        files(
            "build.gradle.kts",
            "settings.gradle.kts",
            "app/build.gradle.kts",
            "app/src/main/java",
            "app/src/test/java"
        )
    )
    baseline = file("config/detekt/baseline.xml")
}
