// What both desktop UIs share: models and platform services. No Swing, no JavaFX.
dependencies {
    api(project(":javalens-core"))
    implementation(libs.gson)
    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.gfm.tables)
    testImplementation(project(":javalens-testkit"))
}
