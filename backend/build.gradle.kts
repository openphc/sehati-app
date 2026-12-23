plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "org.openphc.demo"
version = "0.1.0-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

val hapiFhirVersion = "9.0.1"

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    implementation("ca.uhn.hapi.fhir:hapi-fhir-base:$hapiFhirVersion")
    implementation("ca.uhn.hapi.fhir:hapi-fhir-structures-r4:$hapiFhirVersion")

    // Web Push (VAPID). Only the Apache-client PushService is used: the async-http-client (Netty) variant and the
    // command-line parser are left out.
    implementation("nl.martijndwars:web-push:5.1.2") {
        exclude(group = "org.asynchttpclient")
        exclude(group = "com.beust")
    }
    // web-push declares these runtime-only; Sehati uses them directly (BouncyCastle provider, the push response).
    implementation("org.bouncycastle:bcprov-jdk15on:1.70")
    implementation("org.apache.httpcomponents:httpasyncclient:4.1.5")
    implementation("org.bitbucket.b_c:jose4j:0.7.9")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.awaitility:awaitility")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
    useJUnitPlatform()
    // -PpgImage=postgres:16: run the suite against another PostgreSQL (TestcontainersConfiguration)
    project.findProperty("pgImage")?.let { systemProperty("sehati.test.postgres-image", it.toString()) }
}

// The React SPA (../frontend) is built with npm and bundled into the jar as static resources (AD-1).
// -PskipFrontend leaves it out: for backend-only builds, and for the Docker build, which builds the SPA in its own stage.
val skipFrontend = project.hasProperty("skipFrontend")
val frontendDir = layout.projectDirectory.dir("../frontend")
val frontendOut = layout.buildDirectory.dir("generated-resources/frontend")

val npmCi by tasks.registering(Exec::class) {
    group = "frontend"
    workingDir = frontendDir.asFile
    commandLine("npm", "ci")
    inputs.file(frontendDir.file("package-lock.json"))
    outputs.dir(frontendDir.dir("node_modules"))
    onlyIf { !skipFrontend }
}

val buildFrontend by tasks.registering(Exec::class) {
    group = "frontend"
    dependsOn(npmCi)
    workingDir = frontendDir.asFile
    commandLine("npm", "run", "build")
    inputs.dir(frontendDir.dir("src"))
    inputs.dir(frontendDir.dir("public"))
    inputs.files(frontendDir.file("index.html"), frontendDir.file("package.json"), frontendDir.file("vite.config.ts"),
            frontendDir.file("tsconfig.json"), frontendDir.file("tsconfig.sw.json"))
    outputs.dir(frontendDir.dir("dist"))
    onlyIf { !skipFrontend }
}

val copyFrontend by tasks.registering(Copy::class) {
    group = "frontend"
    dependsOn(buildFrontend)
    from(frontendDir.dir("dist"))
    into(frontendOut.map { it.dir("static") })
    onlyIf { !skipFrontend }
}

sourceSets.main {
    resources.srcDir(frontendOut)
}

tasks.processResources {
    dependsOn(copyFrontend)
}

// One runnable jar with a fixed name (the Docker image copies it).
tasks.jar {
    enabled = false
}
tasks.bootJar {
    archiveFileName = "sehati-app.jar"
}
