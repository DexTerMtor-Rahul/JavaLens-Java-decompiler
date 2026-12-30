// The first desktop UI. The packages (JavaLens.exe, runnable jar, installer) come from javalens-ui-fx.
plugins {
    application
}

dependencies {
    implementation(project(":javalens-core"))
    implementation(project(":javalens-ui-common"))
    implementation(libs.flatlaf)
    implementation(libs.flatlaf.extras)
    implementation(libs.flatlaf.fonts.inter)
    implementation(libs.flatlaf.fonts.jbmono)
    implementation(libs.jsvg)
    implementation(libs.rsyntaxtextarea)
    testImplementation(project(":javalens-testkit"))
}

/**
 * Heap settings: start small, allow up to half the RAM, and hand unused heap back to Windows when
 * the app is idle (periodic G1 cycle every 30 s, shrink when more than 30% of the heap is free).
 */
val jvmMemoryOptions = listOf(
    "-Xms64m", "-XX:MaxRAMPercentage=50", "-XX:+UseG1GC", "-XX:G1PeriodicGCInterval=30000",
    "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30", "-XX:+UseStringDeduplication",
)

application {
    mainClass = "com.javalens.ui.JavaLensApp"
    applicationName = "javalens-gui"
    applicationDefaultJvmArgs = jvmMemoryOptions + "-Dsun.java2d.uiScale.enabled=true"
}

// Run after a change of the artwork; the pictures are kept with the sources.
tasks.register<JavaExec>("brandingPictures") {
    description = "Draws the window icons and the logo as PNG for the JavaFX UI, which can't draw SVG, and the icon of JavaLens.exe."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "com.javalens.ui.IconExporter"
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
    args("--png", project(":javalens-ui-common").file("src/main/resources/com/javalens/ui/branding/png").absolutePath,
        project(":javalens-ui-fx").file("src/packaging").absolutePath)
    jvmArgs("-Djava.awt.headless=true")
}
