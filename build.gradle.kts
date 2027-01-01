import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.external.javadoc.StandardJavadocDocletOptions

repositories {
    mavenLocal()
    mavenCentral()
    maven("https://repo.papermc.io/maven-public/")
    maven("https://repo.erethon.de/snapshots/")
    maven("https://repo.erethon.de/releases/")
}
plugins {
    `java-library`
    `maven-publish`
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.21"
    id("xyz.jpenilla.run-paper") version "3.0.2" // Adds runServer and runMojangMappedServer tasks for testing
}

group = "de.erethon.hephaestus"
version = "26.4.1-SNAPSHOT"
description = "Items"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
    withSourcesJar()
    withJavadocJar()
}

val papyrusVersion = "26.4.1-SNAPSHOT"

val rheaRuntime by configurations.creating {
    isTransitive = false
}
configurations.compileOnly { extendsFrom(rheaRuntime) }
configurations.testRuntimeOnly { extendsFrom(rheaRuntime) }

dependencies {
    // First, because the Hecate jar brings an older copy of the same classes
    compileOnly("de.erethon.rhea:Rhea:0.1.0-SNAPSHOT")
    rheaRuntime("de.erethon.rhea:Rhea:0.1.0-SNAPSHOT")
    paperweight.devBundle("de.erethon.papyrus", papyrusVersion) { isChanging = true}
    compileOnly("de.erethon.hecate:Hecate:1.3-SNAPSHOT")
    compileOnly("de.erethon.tyche:Tyche:1.0-SNAPSHOT")
    compileOnly("de.erethon.aergia:Aergia:1.0.2-SNAPSHOT") { isTransitive = false }
    compileOnly("de.erethon.questsxl:QuestsXL:1.0.6-SNAPSHOT")
    testImplementation("de.erethon.tyche:Tyche:1.0-SNAPSHOT") { isTransitive = false }
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("de.erethon.hecate:Hecate:1.3-SNAPSHOT") { isTransitive = false }
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val rheaCompiler = file("../Rhea/compiler")
val rheaSource = layout.buildDirectory.dir("rhea-source")
val rheaOutput = layout.buildDirectory.dir("rhea")

val prepareRheaSource by tasks.registering(Sync::class) {
    from("src/main/rhea")
    into(rheaSource)
}

val installRheaCompiler by tasks.registering(Exec::class) {
    workingDir = rheaCompiler
    inputs.files(rheaCompiler.resolve("package.json"), rheaCompiler.resolve("package-lock.json"))
    outputs.dir(rheaCompiler.resolve("node_modules"))
    commandLine(if (System.getProperty("os.name").startsWith("Windows")) "npm.cmd" else "npm", "ci")
}

val installRheaBrowser by tasks.registering(Exec::class) {
    dependsOn(installRheaCompiler)
    workingDir = rheaCompiler
    commandLine("node", "node_modules/playwright/cli.js", "install", "chromium")
}

val compileRhea by tasks.registering(Exec::class) {
    dependsOn(prepareRheaSource, installRheaBrowser)
    workingDir = rheaCompiler
    inputs.files(rheaCompiler.resolve("compile.mjs"), rheaCompiler.resolve("json-comments.mjs"))
    inputs.dir(rheaSource)
    outputs.dir(rheaOutput)
    commandLine("node", "compile.mjs", "--source", rheaSource.get().asFile.absolutePath,
        "--output", rheaOutput.get().asFile.absolutePath)
}

val verifyRhea by tasks.registering(Exec::class) {
    dependsOn(compileRhea)
    workingDir = rheaCompiler
    commandLine("node", "verify.mjs", rheaOutput.get().asFile.absolutePath, "1")
}

val rheaPackFragment by tasks.registering(Zip::class) {
    dependsOn(verifyRhea)
    archiveFileName.set("hephaestus-wardrobe-pack.zip")
    from(rheaOutput.map { it.dir("pack") })
    from("src/wardrobe")
    from("src/main/rhea/assets") {
        include("AlegreyaSans-Bold.ttf", "AlegreyaSans-Medium.ttf")
        rename { it.lowercase() }
        into("assets/hephaestus/font")
    }
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

tasks {
    val webDir = layout.projectDirectory.dir("web")
    val isWindows = System.getProperty("os.name").lowercase().contains("windows")

    val installWebAuctionHouse by registering(Exec::class) {
        group = "build"
        description = "Installs Hephaestus web auction house dependencies with Bun."
        workingDir = webDir.asFile
        commandLine(if (isWindows) listOf("cmd", "/c", "bun", "install") else listOf("bun", "install"))
        inputs.file(webDir.file("package.json"))
        inputs.file(webDir.file("bun.lock"))
        outputs.dir(webDir.dir("node_modules"))
    }

    val buildWebAuctionHouse by registering(Exec::class) {
        group = "build"
        description = "Builds the Hephaestus web auction house into plugin resources."
        dependsOn(installWebAuctionHouse)
        workingDir = webDir.asFile
        commandLine(if (isWindows) listOf("cmd", "/c", "bun", "run", "build") else listOf("bun", "run", "build"))
        inputs.dir(webDir.dir("src"))
        inputs.file(webDir.file("index.html"))
        inputs.file(webDir.file("package.json"))
        inputs.file(webDir.file("vite.config.ts"))
        outputs.dir(layout.projectDirectory.dir("src/main/resources/web"))
    }

    paperweight.reobfArtifactConfiguration = io.papermc.paperweight.userdev.ReobfArtifactConfiguration.MOJANG_PRODUCTION
    runServer {
        if (!project.buildDir.exists()) {
            project.buildDir.mkdir()
        }
        val f = File(project.buildDir, "server.jar");
        uri("https://github.com/DRE2N/Papyrus/releases/download/latest/papyrus-paperclip-26.4.1.jar").toURL().openStream().use { it.copyTo(f.outputStream()) }
        serverJar(f)
        runDirectory.set(file("C:\\Dev\\Erethon"))
    }
    compileJava {
        options.encoding = Charsets.UTF_8.name()
        options.release.set(25)
    }
    processResources {
        dependsOn(buildWebAuctionHouse, rheaPackFragment)
        from(rheaOutput.map { it.dir("templates") }) { into("rhea/templates") }
        from(rheaPackFragment.flatMap { it.archiveFile }) { into("rhea") }
        filteringCharset = Charsets.UTF_8.name()
    }

    named("sourcesJar") { // Gradle 9 needs this for some reason, it is not happy otherwise
        dependsOn(buildWebAuctionHouse)
    }

    withType<Javadoc> {
        options.encoding = Charsets.UTF_8.name()
        (options as StandardJavadocDocletOptions).addBooleanOption("Xdoclint:none", true)
        (options as StandardJavadocDocletOptions).locale = "en"
        isFailOnError = false
    }

    jar {
        dependsOn(rheaRuntime)
        from({ rheaRuntime.map { zipTree(it) } }) { include("de/erethon/rhea/**", "META-INF/LICENSE") }
        manifest {
            attributes(
                "paperweight-mappings-namespace" to "mojang"
            )
        }
    }

}

tasks.register<Copy>("deployToSharedServer") {
    doNotTrackState("")
    group = "Erethon"
    description = "Used for deploying the plugin to the shared server. runServer will do this automatically." +
            "This task is only for manual deployment when running runServer from another plugin."
    dependsOn(":jar")
    from(layout.buildDirectory.file("libs/Hephaestus-$version.jar")) {
        rename { "Hephaestus.jar" }
    }
    into("C:\\Dev\\Erethon\\plugins")
}

publishing {
    repositories {
        maven {
            name = "erethon"
            url = uri("https://repo.erethon.de/snapshots")
            credentials(PasswordCredentials::class)
            authentication {
                create<BasicAuthentication>("basic")
            }
        }
    }
    publications {
        create<MavenPublication>("maven") {
            groupId = "${project.group}"
            artifactId = "Hephaestus"
            version = "${project.version}"

            from(components["java"])
        }
    }
}
