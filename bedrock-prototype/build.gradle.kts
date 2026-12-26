plugins { java }

group = "ca.saboor"
version = "0.2.10"

repositories {
    mavenCentral()
    maven("https://repo.opencollab.dev/main/")
    maven("https://repo.papermc.io/repository/maven-public/")
}

configurations.testImplementation { extendsFrom(configurations.compileOnly.get()) }

dependencies {
    testImplementation("org.mockito:mockito-core:5.23.0")
    compileOnly("org.geysermc.geyser:api:2.11.0-SNAPSHOT")
    compileOnly("io.papermc.paper:paper-api:26.3-pre-2.build.0-alpha")
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java { toolchain.languageVersion.set(JavaLanguageVersion.of(25)) }

tasks.test { useJUnitPlatform() }

val validateResourcePack = tasks.register<Exec>("validateResourcePack") {
    workingDir(projectDir)
    commandLine("python3", "tools/validate_pack.py")
}

tasks.register<Zip>("resourcePack") {
    dependsOn(validateResourcePack)
    from("src/pack")
    archiveFileName.set("LumiTimber-Bedrock-Prototype.mcpack")
    destinationDirectory.set(rootProject.layout.projectDirectory.dir("target"))
}

tasks.jar {
    archiveFileName.set("LumiTimber-Bedrock-Prototype.jar")
    destinationDirectory.set(rootProject.layout.projectDirectory.dir("target"))
}

tasks.named("assemble") { dependsOn("resourcePack") }
