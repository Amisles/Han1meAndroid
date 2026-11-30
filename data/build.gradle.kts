import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// sherpa-onnx 只在本地存在（maven/ 下的 aar 与模型都不入库）：缺它时退回占位实现，其它机器与 CI 仍能构建
val sherpaAar = rootProject.file("maven/com/k2fsa/sherpa/sherpa-onnx/2.0.3/sherpa-onnx-2.0.3.aar")

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    // data 模块不需要 Compose UI
}

android {
    namespace = "app.amisles.hanime.data"
    compileSdk = 37

    defaultConfig {
        minSdk = 30
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        buildConfig = true
    }

    sourceSets {
        getByName("main") {
            val implDir = if (sherpaAar.exists()) "src/sherpa/java" else "src/stub/java"
            // java 与 kotlin 都要登记：KSP 只读 java 源集，Kotlin 编译只读 kotlin 源集
            java.srcDir(implDir)
            kotlin.srcDir(implDir)
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":core:common"))
    api(project(":domain:model"))

    implementation(libs.androidx.core.ktx)

    // 登录态 Cookie 加密存储
    implementation(libs.androidx.security.crypto)

    implementation(libs.okhttp)
    implementation(libs.jsoup)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.androidx.work.runtime.ktx)

    if (sherpaAar.exists()) implementation("com.k2fsa.sherpa:sherpa-onnx:2.0.3@aar")

    // 字幕翻译走 ONNX Runtime（与 sherpa 内置的 ORT 同为 1.28.x）
    implementation(libs.onnxruntime.android)

    testImplementation(libs.junit)
    // Android 的 org.json 在 JVM 单测中是空壳（调用即抛 "not mocked"），
    // 引入真实实现才能验证 GitHub Releases 的 JSON 解析。
    testImplementation(libs.org.json)
}