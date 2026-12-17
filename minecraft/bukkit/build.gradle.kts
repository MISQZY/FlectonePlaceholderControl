repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.extendedclip.com/releases/")
    maven("https://jitpack.io")
}

dependencies {
    implementation(project(":api"))
    implementation(project(":core")) {
        isTransitive = false
    }

    // All Maven Central runtime dependencies are downloaded on demand via plugin.yml `libraries:`.
    compileOnly("com.google.inject:guice:${project.findProperty("guiceVersion")}") {
        exclude(group = "com.google.guava", module = "guava")
    }
    compileOnly("com.google.guava:guava:${project.findProperty("guavaVersion")}")
    compileOnly("net.kyori:adventure-api:${project.findProperty("adventureVersion")}")
    compileOnly("net.kyori:adventure-text-minimessage:${project.findProperty("adventureVersion")}")
    compileOnly("org.yaml:snakeyaml:${project.findProperty("snakeyamlVersion")}")
    compileOnly("com.github.ben-manes.caffeine:caffeine:${project.findProperty("caffeineVersion")}")
    compileOnly("org.incendo:cloud-core:${project.findProperty("cloudCoreVersion")}")
    compileOnly("org.incendo:cloud-bukkit:${project.findProperty("cloudBukkitVersion")}")

    compileOnly("org.spigotmc:spigot-api:${project.findProperty("spigotVersion")}")
    compileOnly("me.clip:placeholderapi:${project.findProperty("placeholderapiVersion")}")
    compileOnly("net.flectone.pulse:api:${project.findProperty("flectonePulseVersion")}")
    compileOnly("net.luckperms:api:${project.findProperty("luckPermsVersion")}")
    compileOnly("com.github.MilkBowl:VaultAPI:${project.findProperty("vaultApiVersion")}") {
        exclude(group = "org.bukkit", module = "bukkit")
    }
    compileOnly("com.mojang:brigadier:1.0.500")

    testImplementation(platform("org.junit:junit-bom:${project.findProperty("junitVersion")}"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.spigotmc:spigot-api:${project.findProperty("spigotVersion")}")
    testImplementation("com.google.inject:guice:${project.findProperty("guiceVersion")}")
    testImplementation("net.kyori:adventure-api:${project.findProperty("adventureVersion")}")
    testImplementation("net.kyori:adventure-text-minimessage:${project.findProperty("adventureVersion")}")
    testImplementation("org.yaml:snakeyaml:${project.findProperty("snakeyamlVersion")}")
    testImplementation("com.github.ben-manes.caffeine:caffeine:${project.findProperty("caffeineVersion")}")
    testImplementation("org.incendo:cloud-core:${project.findProperty("cloudCoreVersion")}")
    testImplementation("org.incendo:cloud-bukkit:${project.findProperty("cloudBukkitVersion")}")
}

tasks.test {
    useJUnitPlatform()
}

// Pure thin JAR: packages only :api, :core, and :minecraft:bukkit classes (zero shaded third-party libraries).
tasks.named<Jar>("jar") {
    archiveBaseName.set("FlectonePlaceholderControl-Bukkit")
    archiveClassifier.set("")
    archiveVersion.set(project.version.toString())
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    dependsOn(":api:classes", ":core:classes")
    from(project(":api").extensions.getByType<SourceSetContainer>()["main"].output)
    from(project(":core").extensions.getByType<SourceSetContainer>()["main"].output)
}

tasks.named<ProcessResources>("processResources") {
    val replacements = mapOf(
        "pluginVersion" to project.version.toString(),
        "guiceVersion" to project.findProperty("guiceVersion").toString(),
        "caffeineVersion" to project.findProperty("caffeineVersion").toString(),
        "cloudCoreVersion" to project.findProperty("cloudCoreVersion").toString(),
        "cloudBukkitVersion" to project.findProperty("cloudBukkitVersion").toString(),
        "adventureVersion" to project.findProperty("adventureVersion").toString(),
        "snakeyamlVersion" to project.findProperty("snakeyamlVersion").toString(),
    )
    replacements.forEach { (k, v) -> inputs.property(k, v) }
    filesMatching(listOf("plugin.yml", "config.yml")) {
        filter { line ->
            var out = line
            replacements.forEach { (k, v) -> out = out.replace("\${$k}", v) }
            out
        }
    }
}
