
dependencies {
    api(project(":javalens-api"))
    api(libs.asm)
    api(libs.asm.tree)
    api(libs.asm.analysis)
    api(libs.asm.util)
    testImplementation(project(":javalens-testkit"))
}
