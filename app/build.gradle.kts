import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

version = "0.1.1"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":pdf-core"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("org.pdfeditor.app.MainKt")
    applicationName = "pdf_editor"
    applicationDefaultJvmArgs = listOf("-Xmx2g", "-Dawt.useSystemAAFontSettings=on", "-Dsun.java2d.uiScale.enabled=true")
}

tasks.named<JavaExec>("run") {
    // files named on the command line: bash gradlew :app:run --args="/path/a.pdf"
    workingDir = rootDir
}

tasks.test { useJUnitPlatform() }
