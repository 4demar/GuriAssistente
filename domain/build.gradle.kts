import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Módulo de domínio JVM puro: sem dependências Android (Requisito 17.2).
plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-test-fixtures`
}

val jvmTargetVersion = libs.versions.jvmTarget.get()

java {
    sourceCompatibility = JavaVersion.toVersion(jvmTargetVersion)
    targetCompatibility = JavaVersion.toVersion(jvmTargetVersion)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(jvmTargetVersion))
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)

    // Fakes e geradores compartilhados com os testes do :app (tarefa 2.3).
    testFixturesApi(libs.kotlinx.coroutines.core)
    testFixturesApi(libs.kotlinx.coroutines.test)
    testFixturesApi(libs.kotest.property)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotest.property)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.mockk)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
