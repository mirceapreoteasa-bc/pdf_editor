import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// PDFBox 2 from the Ubuntu package libpdfbox2-java (sudo apt install libpdfbox2-java)
val systemJars = listOf("pdfbox2.jar", "fontbox2.jar", "commons-logging.jar").map { "/usr/share/java/$it" }

dependencies {
    api(project(":ods-core"))
    api(files(systemJars))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "2g"
}
