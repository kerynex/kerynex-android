buildscript {
    dependencies {
        classpath(libs.kotlin.compiler.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}

tasks.register("generateProtocol") {
    group = "code generation"
    description = "Generate Kotlin protobuf and Connect clients from kerynex-proto."
    dependsOn(":protocol:generateKerynexProtocol")
}
