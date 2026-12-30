plugins {

    application
}
dependencies {
    implementation(project(":javalens-core"))
    implementation(libs.picocli)
    testImplementation(project(":javalens-testkit"))
}
application {
    mainClass = "com.javalens.cli.JavaLensCli"
    applicationName = "javalens"
    applicationDefaultJvmArgs = listOf(
        "-Xms64m", "-XX:MaxRAMPercentage=50", "-XX:+UseG1GC", "-XX:G1PeriodicGCInterval=30000",
        "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30", "-XX:+UseStringDeduplication",
    )
}
