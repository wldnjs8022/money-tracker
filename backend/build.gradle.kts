plugins {
    java
    id("org.springframework.boot") version "4.1.3"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.moneytracker"
version = "0.1.0"

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    // NimbusJwtEncoder / NimbusJwtDecoder for the session JWT
    implementation("org.springframework.security:spring-security-oauth2-jose")
    implementation("org.flywaydb:flyway-mysql")
    implementation("com.anthropic:anthropic-java:3.12.0")
    runtimeOnly("com.mysql:mysql-connector-j")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-mysql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Compile for Java 21 with whatever JDK 21+ runs Gradle.
tasks.withType<JavaCompile> {
    options.release = 21
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:unchecked"))
}

tasks.withType<Test> {
    useJUnitPlatform()
    jvmArgs("-Duser.timezone=UTC")
}

tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    jvmArgs("-Duser.timezone=UTC")
}

// Bundles the built SPA (../frontend/dist) into the jar: npm --prefix ../frontend run build && ./gradlew bootJar -PwithFrontend
if (project.hasProperty("withFrontend")) {
    tasks.named<ProcessResources>("processResources") {
        from("../frontend/dist") {
            into("static")
        }
    }
}

// Fills the demo account (local development only): ./gradlew seed
tasks.register<org.springframework.boot.gradle.tasks.run.BootRun>("seed") {
    group = "application"
    description = "Seeds the local demo account with about five months of records."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.moneytracker.MoneyTrackerApplication"
    args("--app.seed=true", "--spring.main.web-application-type=none")
    jvmArgs("-Duser.timezone=UTC")
}
