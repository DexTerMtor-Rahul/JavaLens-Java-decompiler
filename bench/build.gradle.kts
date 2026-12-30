plugins {

    application
}
dependencies {
    implementation(project(":javalens-core"))
    implementation(project(":javalens-testkit"))
    implementation(libs.asm)
    implementation(libs.jmh.core)
    annotationProcessor(libs.jmh.annprocess)
}
application {
    mainClass = "org.openjdk.jmh.Main"
    applicationDefaultJvmArgs = listOf("-Xmx4g")
}
tasks.register<JavaExec>("speedGate") {
    group = "verification"
    description = "Runs the Phase 1 speed-gate measurements against the corpus."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.javalens.bench.SpeedGate"
    maxHeapSize = "4g"
    systemProperty("javalens.debugBuild", "true")
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }
    args = (project.findProperty("corpus") as String?)?.let { listOf(it) } ?: emptyList()
}
