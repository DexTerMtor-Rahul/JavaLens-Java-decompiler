
dependencies {
    api(project(":javalens-api"))
    implementation(libs.zero.allocation.hashing)
    testImplementation(project(":javalens-testkit"))
    testRuntimeOnly(project(":javalens-decompiler:engine-vineflower"))
    testRuntimeOnly(project(":javalens-decompiler:engine-cfr"))
    testRuntimeOnly(project(":javalens-decompiler:engine-bytecode"))
}
