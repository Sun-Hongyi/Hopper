plugins {
    java
    id("org.springframework.boot") version "4.1.1"           // bootRun / bootJar tasks
    id("io.spring.dependency-management") version "1.1.7"   // picks compatible Spring library versions
}

group = "com.hopper"
version = "0.1.0"

repositories {
    mavenCentral()
}

dependencies {
    // web server (Tomcat), JSON, REST controllers
    implementation("org.springframework.boot:spring-boot-starter-webmvc")

    // text embeddings: runs the all-MiniLM-L6-v2 model locally
    implementation("com.microsoft.onnxruntime:onnxruntime:1.23.0")
    implementation("ai.djl.huggingface:tokenizers:0.36.0")

    // Spring's test starter includes JUnit
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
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

// ./gradlew loadDemo   (start the server first)
tasks.register<JavaExec>("loadDemo") {
    group = "application"
    description = "Loads the AG News demo dataset into a running Hopper server"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.hopper.demo.LoadNews")
    args(
        project.findProperty("file")?.toString() ?: "data/ag_news_test.csv",
        project.findProperty("url")?.toString() ?: "http://localhost:8080"
    )
}

// the project has several programs with a main method (the server, SiftBenchmark, LoadNews),
// so tell Spring Boot which one is the server
springBoot {
    mainClass.set("com.hopper.server.HopperServerApplication")
}

// one predictable jar name, so the Dockerfile can find it
tasks.bootJar {
    archiveFileName.set("hopper.jar")
}
