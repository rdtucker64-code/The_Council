plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room3)
    alias(libs.plugins.chaquopy)
}

android {
    namespace = "com.dmgallery.campfire"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.dmgallery.campfire"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++17", "-O3", "-ffast-math", "-fno-finite-math-only")
                cFlags += listOf("-O3", "-ffast-math", "-fno-finite-math-only")
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DCMAKE_BUILD_PARALLEL_LEVEL=4"
                )
            }
        }
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11

       }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.javaLauncher.set(
                javaToolchains.launcherFor {
                    languageVersion.set(org.gradle.jvm.toolchain.JavaLanguageVersion.of(25))
                }
            )
        }
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

abstract class VerifyQnnPackagingTask : DefaultTask() {
    @get:InputDirectory
    abstract val jniDir: DirectoryProperty

    @TaskAction
    fun verify() {
        val dir = jniDir.get().asFile
        val requiredFiles = listOf(
            "libQnnHtp.so",
            "libQnnHtpV79Stub.so",
            "libQnnHtpV79Skel.so",
            "libQnnHtpPrepare.so",
            "libQnnSystem.so",
            "libQnnGpu.so",
            "libQnnCpu.so",
            "libstable_diffusion_core.so"
        )

        val missing = requiredFiles.filter { !File(dir, it).exists() }
        if (missing.isNotEmpty()) {
            println("WARNING [QNN Packaging]: Missing required QNN binaries in ${dir.absolutePath}: $missing")
            println("Follow docs/QNN_SETUP.md and run ./scripts/prepare_qnn_libs.sh to prepare QNN SDK libraries.")
        } else {
            println("SUCCESS [QNN Packaging]: All QNN NPU/GPU/CPU binaries verified in ${dir.absolutePath}")
        }
    }
}

tasks.register<VerifyQnnPackagingTask>("verifyQnnPackaging") {
    group = "verification"
    description = "Verifies that QNN NPU native libraries and core binary exist in jniLibs/arm64-v8a."
    jniDir.set(layout.projectDirectory.dir("src/main/jniLibs/arm64-v8a"))
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

chaquopy {
    defaultConfig {
        version = "3.12"
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.androidx.sqlite.bundled)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("org.kiwix.kiwixlib:kiwixlib:11.0.0")
    implementation("com.getkeepsafe.relinker:relinker:1.4.5")
    implementation(libs.androidx.room3.runtime)
    ksp(libs.androidx.room3.compiler)
    implementation(libs.androidx.sqlite.framework)
    implementation(libs.mlkit.text.recognition)
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.18.0")
    implementation("org.jsoup:jsoup:1.18.1")
    implementation(libs.androidx.work.runtime.ktx)
}
