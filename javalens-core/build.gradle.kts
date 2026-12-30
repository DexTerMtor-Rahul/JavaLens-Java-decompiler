
dependencies {
    api(project(":javalens-api"))
    api(project(":javalens-vfs"))
    api(project(":javalens-index"))
    api(project(":javalens-decompiler"))
    implementation(libs.gson)
    implementation(libs.asm)
    runtimeOnly(project(":javalens-decompiler:engine-vineflower"))
    runtimeOnly(project(":javalens-decompiler:engine-cfr"))
    api(project(":javalens-decompiler:engine-bytecode"))
    testImplementation(project(":javalens-testkit"))
}
