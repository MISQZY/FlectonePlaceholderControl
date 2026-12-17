plugins {
    id("java-library")
    id("maven-publish")
}

java {
    withSourcesJar()
}

dependencies {
    compileOnly("org.jetbrains:annotations:${project.findProperty("annotationsVersion")}")
}

publishing {
    publications {
        create<MavenPublication>("api") {
            from(components["java"])
            groupId = rootProject.group.toString()
            artifactId = "api"
            version = rootProject.version.toString()
        }
    }
}
