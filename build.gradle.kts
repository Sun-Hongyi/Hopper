plugins {
    java
}

group = "com.hopper"
version = "0.1.0"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:5.11.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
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
