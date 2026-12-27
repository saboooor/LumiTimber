plugins { java }

group = "ca.saboor"
version = "0.2.11"

repositories {
    mavenCentral()
    maven("https://repo.opencollab.dev/main/")
    maven("https://repo.papermc.io/repository/maven-public/")
}

configurations.testImplementation { extendsFrom(configurations.compileOnly.get()) }

dependencies {
    testImplementation("org.mockito:mockito-core:5.23.0")
    compileOnly("org.geysermc.geyser:api:2.11.0-SNAPSHOT")
    compileOnly("io.papermc.paper:paper-api:26.3-rc-3.build.1-alpha")
    testImplementation(platform("org.junit:junit-bom:5.14.5"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java { toolchain.languageVersion.set(JavaLanguageVersion.of(25)) }

tasks.test { useJUnitPlatform() }

val validateResourcePack = tasks.register<Exec>("validateResourcePack") {
    workingDir(projectDir)
    commandLine("python3", "tools/validate_pack.py")
}

val resourcePack = tasks.register<Zip>("resourcePack") {
    dependsOn(validateResourcePack)
    from("src/pack")
    includeEmptyDirs = false
    archiveFileName.set("LumiTimber-Bedrock-Prototype.mcpack")
    destinationDirectory.set(rootProject.layout.projectDirectory.dir("target"))
}

tasks.jar {
    archiveFileName.set("LumiTimber-Bedrock-Prototype.jar")
    destinationDirectory.set(rootProject.layout.projectDirectory.dir("target"))
}

val paperJar = rootProject.tasks.named<Jar>("jar")
val extensionJar = tasks.jar
val bedrockBundle = tasks.register<Zip>("bedrockBundle") {
    group = "build"
    description = "Package the Paper plugin, Geyser-Spigot extension and pack in their server directories."
    archiveFileName.set("LumiTimber-Bedrock-${project.version}.zip")
    destinationDirectory.set(rootProject.layout.projectDirectory.dir("target"))

    into("plugins") { from(paperJar.flatMap { it.archiveFile }) }
    into("plugins/Geyser-Spigot/extensions") { from(extensionJar.flatMap { it.archiveFile }) }
    into("plugins/Geyser-Spigot/packs") { from(resourcePack.flatMap { it.archiveFile }) }
}

val validateBedrockBundle = tasks.register<Exec>("validateBedrockBundle") {
    group = "verification"
    description = "Check the server ZIP against the staged artifacts and release versions."
    dependsOn(bedrockBundle)
    workingDir(projectDir)
    commandLine("python3", "tools/validate_bundle.py", bedrockBundle.get().archiveFile.get().asFile,
            rootProject.version, project.version)
}

tasks.named("assemble") { dependsOn(validateBedrockBundle) }
tasks.named("check") { dependsOn(validateBedrockBundle) }
