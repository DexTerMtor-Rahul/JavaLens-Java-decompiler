import java.util.zip.ZipFile

// The desktop application (JavaFX) and its packages: JavaLens.exe, runnable jar, installer.
plugins {
    application
}

val javafxPlatform = System.getProperty("os.name").lowercase().let {
    when {
        it.contains("windows") -> "win"
        it.contains("mac") -> if (System.getProperty("os.arch") == "aarch64") "mac-aarch64" else "mac"
        else -> "linux"
    }
}

/** JavaFX publishes its classes and native libraries under a platform classifier; the plain artifacts are empty. */
fun javafx(module: String) = "org.openjfx:javafx-$module:${libs.versions.javafx.get()}:$javafxPlatform"

dependencies {
    implementation(project(":javalens-ui-common"))
    implementation(javafx("base")) { isTransitive = false }
    implementation(javafx("graphics")) { isTransitive = false }
    implementation(javafx("controls")) { isTransitive = false }
    implementation(javafx("web")) { isTransitive = false }
    // Never referenced directly: WebEngine's static initializer still needs it on the classpath.
    runtimeOnly(javafx("media")) { isTransitive = false }
    implementation(libs.atlantafx) { exclude(group = "org.openjfx") }
    // Only the font files inside these jars are used.
    runtimeOnly(libs.flatlaf.fonts.inter) { isTransitive = false }
    runtimeOnly(libs.flatlaf.fonts.jbmono) { isTransitive = false }
    // Packaged with the app so the bundle also offers the "javalens" command-line launcher.
    runtimeOnly(project(":javalens-cli"))
    testImplementation(project(":javalens-testkit"))
    // Draws into memory, so the tests need no screen and open no windows.
    testRuntimeOnly(libs.monocle) { isTransitive = false }
}

/**
 * Heap settings: start small, allow up to half the RAM, and hand unused heap back to Windows when
 * the app is idle (periodic G1 cycle every 30 s, shrink when more than 30% of the heap is free).
 */
val jvmMemoryOptions = listOf(
    "-Xms64m", "-XX:MaxRAMPercentage=50", "-XX:+UseG1GC", "-XX:G1PeriodicGCInterval=30000",
    "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30", "-XX:+UseStringDeduplication",
)

/** The title bar is coloured by a call to Windows. */
val nativeAccess = "--enable-native-access=ALL-UNNAMED"

application {
    mainClass = "com.javalens.fx.Main"
    applicationName = "javalens-fx"
    applicationDefaultJvmArgs = jvmMemoryOptions + nativeAccess
}

val appVersion = "0.1.0"
val isWindows = System.getProperty("os.name").lowercase().contains("windows")
val jdk21 = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }

tasks.named<JavaExec>("run") {
    // Not the default folder in the user's profile.
    systemProperty("javafx.cachedir", layout.buildDirectory.dir("javafx").get().asFile.path)
}

// Every component in every state, in a window of its own: ./gradlew :javalens-ui-fx:gallery
val gallery: SourceSet = sourceSets.create("gallery") {
    compileClasspath += sourceSets.main.get().output + configurations.compileClasspath.get()
    runtimeClasspath += sourceSets.main.get().output + configurations.runtimeClasspath.get()
}
sourceSets.test {
    compileClasspath += gallery.output
    runtimeClasspath += gallery.output
}

// Most of these tests start the whole app. Two processes with half the memory each take half the time.
tasks.test {
    maxParallelForks = 2
    maxHeapSize = "512m"
}

tasks.register<JavaExec>("gallery") {
    group = "application"
    description = "Shows the design system. -Pshots=<folder> saves pictures and exits; -Pscale=1.0 sets the screen scaling."
    classpath = gallery.runtimeClasspath
    mainClass = "com.javalens.fx.gallery.GalleryMain"
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
    systemProperty("javafx.cachedir", layout.buildDirectory.dir("javafx").get().asFile.path)
    (findProperty("shots") as String?)?.let { args(rootProject.file(it).path) }
    (findProperty("scale") as String?)?.let { systemProperty("glass.win.uiScale", it) }
}

// ---------------------------------------------------------------- runnable jar: java -jar javalens-<v>.jar

/** ServiceLoader files from every jar, concatenated, so all engines and archive handlers survive the merge. */
val mergeServiceFiles by tasks.registering {
    val classpath = configurations.runtimeClasspath
    val out = layout.buildDirectory.dir("merged-services")
    inputs.files(classpath)
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile.resolve("META-INF/services")
        dir.deleteRecursively()
        dir.mkdirs()
        val merged = sortedMapOf<String, LinkedHashSet<String>>()
        classpath.get().files.filter { it.isFile && it.name.endsWith(".jar") }.forEach { jar ->
            ZipFile(jar).use { z ->
                z.entries().asSequence()
                    .filter { !it.isDirectory && it.name.startsWith("META-INF/services/") }
                    .forEach { e ->
                        val lines = z.getInputStream(e).bufferedReader().readLines()
                            .map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
                        merged.getOrPut(e.name.removePrefix("META-INF/services/")) { linkedSetOf() }.addAll(lines)
                    }
            }
        }
        merged.forEach { (service, impls) -> dir.resolve(service).writeText(impls.joinToString("\n", postfix = "\n")) }
    }
}

val fatJar by tasks.registering(Jar::class) {
    group = "distribution"
    description = "Builds a single runnable jar: java -jar javalens-$appVersion.jar"
    archiveBaseName = "javalens"
    archiveVersion = appVersion
    destinationDirectory = layout.buildDirectory.dir("dist")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes(
            "Main-Class" to "com.javalens.fx.Main",
            "Implementation-Title" to "JavaLens",
            "Implementation-Version" to appVersion,
            "Multi-Release" to "true",
            "Enable-Native-Access" to "ALL-UNNAMED", // for the title bar; Java 22 and later read it
        )
    }
    from(sourceSets.main.get().output)
    from(mergeServiceFiles)
    from(configurations.runtimeClasspath.map { cp -> cp.map { if (it.isDirectory) it else zipTree(it) } }) {
        exclude(
            "META-INF/services/**", "META-INF/MANIFEST.MF", "META-INF/INDEX.LIST",
            "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/*.EC",
            "module-info.class", "META-INF/versions/*/module-info.class",
        )
    }
}

// ---------------------------------------------------------------- native app: JavaLens.exe + bundled Java runtime

val jpackageInput by tasks.registering(Sync::class) {
    from(tasks.jar)
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("jpackage/input"))
}

/**
 * The native libraries of JavaFX. It looks for them in ../bin, seen from its jars. Without them there it
 * would unpack them into the user's profile at the first start.
 */
val nativeLibraries by tasks.registering(Sync::class) {
    from(configurations.runtimeClasspath.map { cp -> cp.filter { it.name.startsWith("javafx-") }.map { zipTree(it) } }) {
        include("*.dll")
    }
    into(layout.buildDirectory.dir("jpackage/bin"))
}

val cliLauncherProps by tasks.registering {
    val f = layout.buildDirectory.file("jpackage/resources/javalens-cli.properties")
    outputs.file(f)
    doLast {
        f.get().asFile.writeText(
            """
            main-class=com.javalens.cli.JavaLensCli
            win-console=true
            java-options=${jvmMemoryOptions.joinToString(" ")}
            description=JavaLens command line
            """.trimIndent() + "\n"
        )
    }
}

fun jpackageExe(): String {
    val home = jdk21.get().metadata.installationPath.asFile
    return home.resolve("bin/" + if (isWindows) "jpackage.exe" else "jpackage").absolutePath
}

val appImage by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Builds build/jpackage/image/JavaLens: JavaLens.exe (desktop), javalens-cli.exe (CLI) and a bundled Java runtime."
    dependsOn(jpackageInput, nativeLibraries, cliLauncherProps)
    val dest = layout.buildDirectory.dir("jpackage/image")
    val res = layout.buildDirectory.dir("jpackage/resources")
    val input = layout.buildDirectory.dir("jpackage/input")
    val natives = layout.buildDirectory.dir("jpackage/bin")
    val icon = file("src/packaging/JavaLens.ico")
    // Declared inputs: rebuild the image whenever the app jars, icon or launcher config change.
    inputs.dir(input)
    inputs.dir(res)
    inputs.dir(natives)
    inputs.file(icon)
    outputs.dir(dest)
    doFirst {
        dest.get().asFile.resolve("JavaLens").deleteRecursively()
        executable = jpackageExe()
        val args = mutableListOf(
            "--type", "app-image",
            "--name", "JavaLens",
            "--app-version", appVersion,
            "--vendor", "JavaLens",
            // Becomes the exe's FileDescription, which Task Manager and Windows show as the app's name.
            "--description", "JavaLens",
            "--input", input.get().asFile.absolutePath,
            "--main-jar", tasks.jar.get().archiveFileName.get(),
            "--main-class", "com.javalens.fx.Main",
            "--add-launcher", "javalens-cli=" + res.get().file("javalens-cli.properties").asFile.absolutePath,
            "--dest", dest.get().asFile.absolutePath,
        )
        (jvmMemoryOptions + nativeAccess).forEach { args += listOf("--java-options", it) }
        if (isWindows) {
            args += listOf("--icon", icon.absolutePath)
        }
        setArgs(args)
    }
    doLast {
        natives.get().asFile.copyRecursively(dest.get().asFile.resolve("JavaLens/bin"), overwrite = true)
    }
}

val appImageZip by tasks.registering(Zip::class) {
    group = "distribution"
    description = "Zips the app image: unzip anywhere and run JavaLens.exe, no Java needed."
    dependsOn(appImage)
    from(layout.buildDirectory.dir("jpackage/image"))
    archiveFileName = "JavaLens-$appVersion-" + (if (isWindows) "windows" else System.getProperty("os.name").lowercase()) + "-x64.zip"
    destinationDirectory = layout.buildDirectory.dir("dist")
}

/** Windows installer (.exe with Start menu entry and shortcut); needs WiX Toolset 3.x on PATH. */
val installer by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Builds a Windows installer (needs WiX Toolset 3.x on PATH). Use -PinstallerType=msi for an MSI."
    dependsOn(appImage)
    val dest = layout.buildDirectory.dir("dist")
    doFirst {
        val wix = System.getenv("PATH").split(File.pathSeparator).any { File(it, "candle.exe").exists() }
        if (!isWindows || !wix) {
            throw GradleException(
                "The installer needs Windows and WiX Toolset 3.x (candle.exe, light.exe) on PATH. " +
                    "Install it from https://github.com/wixtoolset/wix3/releases, or ship the app image instead: " +
                    "./gradlew :javalens-ui-fx:appImageZip"
            )
        }
        executable = jpackageExe()
        setArgs(listOf(
            "--type", (project.findProperty("installerType") as String?) ?: "exe",
            "--app-image", layout.buildDirectory.dir("jpackage/image/JavaLens").get().asFile.absolutePath,
            "--name", "JavaLens",
            "--app-version", appVersion,
            "--vendor", "JavaLens",
            "--win-menu", "--win-shortcut", "--win-dir-chooser", "--win-per-user-install",
            "--win-upgrade-uuid", "6f1f8a52-3c0e-4c55-9a7e-2b1d7c4e9a10",
            "--file-associations", layout.buildDirectory.file("jpackage/resources/associations.properties").get().asFile.absolutePath,
            "--dest", dest.get().asFile.absolutePath,
        ))
        layout.buildDirectory.file("jpackage/resources/associations.properties").get().asFile.writeText(
            "extension=ear\nmime-type=application/java-archive\ndescription=Java enterprise archive\n"
        )
    }
}
