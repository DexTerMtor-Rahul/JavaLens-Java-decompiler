
dependencies {
    api(project(":javalens-vfs"))
    implementation(libs.asm)
    implementation(libs.roaringbitmap)
    testImplementation(project(":javalens-testkit"))
}
