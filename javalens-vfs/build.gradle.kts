
dependencies {
    api(project(":javalens-api"))
    implementation(libs.zero.allocation.hashing)
    testImplementation(project(":javalens-testkit"))
}
