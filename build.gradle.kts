import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    kotlin("jvm") version "2.5.0"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.5.0"
    id("net.fabricmc.fabric-loom") version "1.20.2"
    id("maven-publish")
}

val modVersion = project.property("mod_version") as String
val archivesBaseName = project.property("archives_base_name") as String

version = modVersion
group = project.property("maven_group") as String

base {
    archivesName.set(archivesBaseName)
}

val targetJavaVersion = 25
java {
    toolchain.languageVersion = JavaLanguageVersion.of(targetJavaVersion)

    withSourcesJar()
}



repositories {
    mavenCentral()
    maven("https://maven.maxhenkel.de/repository/public") {
        name = "henkelmax.public"
    }
    maven("https://api.modrinth.com/maven") {
        name = "Modrinth"
        content {
            includeGroup("maven.modrinth")
        }
    }

    maven("https://maven.terraformersmc.com/") {
        name = "Terraformers"
    }

    maven("https://repo.plasmoverse.com/releases") {
        name = "Plasmoverse"
    }
}

dependencies {
    minecraft("com.mojang:minecraft:${project.property("minecraft_version")}")
    implementation("net.fabricmc:fabric-loader:${project.property("loader_version")}")
    implementation("net.fabricmc:fabric-language-kotlin:${project.property("kotlin_loader_version")}")

    implementation("net.fabricmc.fabric-api:fabric-api:${project.property("fabric_api_version")}")

    // Voice chat is optional at runtime. The APIs are compile-time only; the Simple Voice Chat
    // classes are reached through the "voicechat" entrypoint and the Plasmo Voice classes through a
    // mod-loaded guard, so neither is ever resolved when that voice chat is absent.
    implementation("de.maxhenkel.voicechat:voicechat-api:${project.property("voicechat_api_version")}")
    runtimeOnly("de.maxhenkel.voicechat:voicechat-api:${project.property("voicechat_api_version")}:fabric-stub")

    compileOnly("su.plo.voice.api:client:${project.property("plasmovoice_api_version")}")

    runtimeOnly("maven.modrinth:simple-voice-chat:fabric-${project.property("voicechat_mod_version")}")

    compileOnly("com.terraformersmc:modmenu:${property("modmenu_version")}")
    localRuntime("com.terraformersmc:modmenu:${property("modmenu_version")}")

    include(implementation("javazoom:jlayer:${property("jlayer_version")}")!!)
}

loom {
    runs {
        named("client") {
            jvmArguments.add(
                "-XX:StackShadowPages=32",
            )
        }
    }
}

tasks.processResources {
    // Resolved at configuration time and kept in locals: copy actions run at execution time, where
    // touching `project` is not allowed and a closure that reads the build script itself cannot be
    // serialized by the configuration cache.
    val tokens = mapOf(
        "version" to modVersion,
        "minecraft_version" to project.property("minecraft_version") as String,
        "minecraft_version_range" to project.property("minecraft_version_range") as String,
        "loader_version" to project.property("loader_version") as String,
        "kotlin_loader_version" to project.property("kotlin_loader_version") as String,
        "voicechat_api_version" to project.property("voicechat_api_version") as String,
        "plasmovoice_api_version" to project.property("plasmovoice_api_version") as String,
    )

    inputs.property("version", modVersion)
    inputs.property("minecraft_version", tokens.getValue("minecraft_version"))
    inputs.property("minecraft_version_range", tokens.getValue("minecraft_version_range"))
    inputs.property("loader_version", tokens.getValue("loader_version"))
    filteringCharset = "UTF-8"

    filesMatching("fabric.mod.json") {
        expand(tokens)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(targetJavaVersion)
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.fromTarget(targetJavaVersion.toString()))
}

tasks.jar {
    // Local so the rename action captures data instead of the build script (configuration cache).
    val licenseSuffix = archivesBaseName
    from("LICENSE.txt") {
        rename { "${it}_$licenseSuffix" }
    }
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            artifactId = archivesBaseName
            from(components["java"])
        }
    }

    repositories {

    }
}
