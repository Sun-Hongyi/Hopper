plugins {
    java
    id("org.springframework.boot") version "4.1.1"           // NEW: bootRun / bootJar tasks
    id("io.spring.dependency-management") version "1.1.7"   // NEW: picks compatible Spring library versions
}

group = "com.hopper"
version = "0.1.0"

repositories {
    mavenCentral()
}

dependencies {
    // NEW: web server (Tomcat), JSON, REST controllers
    implementation("org.springframework.boot:spring-boot-starter-webmvc")

    // CHANGED: Spring's test starter already includes JUnit, so the separate JUnit lines are gone
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    // NEW: for embeddings model
    implementation("com.microsoft.onnxruntime:onnxruntime:1.23.0")
    implementation("ai.djl.huggingface:tokenizers:0.36.0")
}

tasks.withType<JavaCompile> {
    options.release = 21
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("passed", "failed", "skipped") }
}

// ./gradlew benchmark -Pdataset=data/sift
tasks.register<JavaExec>("benchmark") {
    group = "verification"
    description = "Benchmarks HnswIndex on a SIFT-format dataset"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.hopper.SiftBenchmark")
    jvmArgs("-Xmx6g")
    args(
        project.findProperty("dataset")?.toString() ?: "data/siftsmall",
        project.findProperty("m")?.toString() ?: "16",
        project.findProperty("efConstruction")?.toString() ?: "200"
    )
}

// NEW: the project has two programs with a main method (the server and SiftBenchmark),
// so tell Spring Boot which one is the server
springBoot {
    mainClass.set("com.hopper.server.HopperServerApplication")
}
