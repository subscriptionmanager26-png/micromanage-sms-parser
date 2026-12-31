// The SMS parser behind MicroManage: classifies and reads bank, card, UPI, bill and OTP messages.
// Plain Kotlin/JVM: no Android, no network, no storage.
plugins {
    kotlin("jvm") version "2.0.21"
}

group = "app.micromanage"
version = "0.1.0"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
