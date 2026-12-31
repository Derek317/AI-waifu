plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.aichan.companion"
    compileSdk = 36
    ndkVersion = "27.2.12479018" // only used to strip the prebuilt native libraries

    defaultConfig {
        applicationId = "dev.aichan.companion"
        minSdk = 29
        targetSdk = 36
        versionCode = 3
        versionName = "0.1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // LiteRT-LM ships only these two.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    // Android installs only signed apps. The build PC's own debug key will do; updates must be signed with the same one.
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // C and C++ API wrappers; the Kotlin API only needs libsherpa-onnx-jni.so and libonnxruntime.so.
        // Unpacked at install: the Irodori voice (native/irodori) is a program, and Android starts programs only from there.
        jniLibs.useLegacyPackaging = true
        jniLibs.excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
    }

    testOptions.unitTests.isReturnDefaultValues = true
}

// The tests read the personas and catalogues from there, so a change to one must run them again.
tasks.withType<Test>().configureEach { inputs.dir("src/main/assets") }

/** The credits screen shows the same notices and licences that the source code carries. */
abstract class CopyLegal : DefaultTask() {
    @get:InputFiles abstract val files: ConfigurableFileCollection
    @get:OutputDirectory abstract val out: DirectoryProperty

    @TaskAction
    fun copy() = files.forEach { it.copyTo(out.file("legal/${it.name}").get().asFile, overwrite = true) }
}

val copyLegal = tasks.register<CopyLegal>("copyLegal") { files.from(rootProject.files("NOTICE.md", "LICENSE")) }

androidComponents.onVariants { it.sources.assets?.addGeneratedSourceDirectory(copyLegal, CopyLegal::out) }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.webkit)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.commons.compress) // the Kokoro voice model ships as .tar.bz2; Android has no bzip2
    implementation(libs.litertlm)
    implementation(libs.sherpa.onnx)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.runner)
}
