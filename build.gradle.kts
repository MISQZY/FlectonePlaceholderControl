plugins {
    java
}

allprojects {
    group = "org.misqzy.flectoneplaceholdercontrol"
    version = providers.gradleProperty("pluginVersion").get()

    repositories {
        mavenCentral()
        mavenLocal()
    }
}

subprojects {
    apply(plugin = "java")

    val targetJava = providers.gradleProperty("javaVersion").get().toInt()
    java {
        sourceCompatibility = JavaVersion.toVersion(targetJava)
        targetCompatibility = JavaVersion.toVersion(targetJava)
    }

    dependencies {
        "compileOnly"("org.projectlombok:lombok:${rootProject.findProperty("lombokVersion")}")
        "annotationProcessor"("org.projectlombok:lombok:${rootProject.findProperty("lombokVersion")}")
    }

    tasks.withType<JavaCompile> {
        options.encoding = "UTF-8"
        options.release.set(targetJava)
    }

    tasks.withType<ProcessResources> {
        filteringCharset = "UTF-8"
    }

    val buildVersionPackages = mapOf(
        "bukkit" to "org.misqzy.flectoneplaceholdercontrol.bukkit",
    )
    buildVersionPackages[project.name]?.let { packageName ->
        val outputDir = layout.buildDirectory.dir("generated/sources/buildVersion/java/main")
        val generateBuildVersion = tasks.register("generateBuildVersion") {
            val version = project.version.toString()
            inputs.property("version", version)
            outputs.dir(outputDir)
            doLast {
                val packageDir = outputDir.get().dir(packageName.replace('.', '/')).asFile
                packageDir.mkdirs()
                packageDir.resolve("BuildVersion.java").writeText(
                    """
                    package $packageName;

                    /** Generated from the {@code pluginVersion} gradle property - do not edit by hand. */
                    public final class BuildVersion {
                        public static final String VERSION = "$version";
                        private BuildVersion() {}
                    }
                    """.trimIndent()
                )
            }
        }
        extensions.getByType<JavaPluginExtension>().sourceSets["main"].java.srcDir(generateBuildVersion)
    }

    if (buildVersionPackages.containsKey(project.name)) {
        extensions.configure<BasePluginExtension> {
            archivesName.set("FlectonePlaceholderControl-${project.name.replaceFirstChar(Char::uppercase)}")
        }
    }
}
