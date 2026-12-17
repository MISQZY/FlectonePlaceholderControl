plugins {
    id("java-library")
}

java {
    withSourcesJar()
}

dependencies {
    api(project(":api"))

    implementation("com.google.inject:guice:${project.findProperty("guiceVersion")}") {
        exclude(group = "com.google.guava", module = "guava")
    }
    implementation("com.google.guava:guava:${project.findProperty("guavaVersion")}")
    implementation("com.github.ben-manes.caffeine:caffeine:${project.findProperty("caffeineVersion")}")
    implementation("net.kyori:adventure-api:${project.findProperty("adventureVersion")}")
    implementation("net.kyori:adventure-text-minimessage:${project.findProperty("adventureVersion")}")
    implementation("org.yaml:snakeyaml:${project.findProperty("snakeyamlVersion")}")

    compileOnly("org.jetbrains:annotations:${project.findProperty("annotationsVersion")}")

    testImplementation(platform("org.junit:junit-bom:${project.findProperty("junitVersion")}"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    systemProperty(
        "localizations.dir",
        rootProject.file("minecraft/bukkit/src/main/resources/localizations").absolutePath
    )
}
