import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Single source of truth for the version (BUGS.md B-07).
val versionProps = Properties().apply {
    file("../version.properties").inputStream().use { load(it) }
}
val versionNameValue: String = versionProps.getProperty("VERSION_NAME") ?: "0.0.0"
val versionBuild: Int = (versionProps.getProperty("VERSION_BUILD") ?: "1").toInt()
val (vMajor, vMinor, vPatch) = versionNameValue.split(".").map { it.toInt() }
val versionCodeValue = vMajor * 1_000_000 + vMinor * 10_000 + vPatch * 100 + versionBuild

android {
    namespace = "ir.royalland.console"
    compileSdk = 35
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "ir.royalland.console"
        minSdk = 24
        targetSdk = 35
        versionCode = versionCodeValue
        versionName = versionNameValue

        ndk {
            // One universal APK. arm64-v8a (ARMv8) + armeabi-v7a (ARMv7) are
            // always included; x86_64 is added with -Px86 for emulator testing.
            abiFilters += if (project.hasProperty("x86")) {
                listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            } else {
                listOf("arm64-v8a", "armeabi-v7a")
            }
        }
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-fexceptions", "-frtti")
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("ROYAL_KEYSTORE")
                ?: providers.gradleProperty("royalKeystore").orNull
            if (ksPath != null) {
                storeFile = file(ksPath)
                storePassword = System.getenv("ROYAL_STORE_PASSWORD")
                    ?: providers.gradleProperty("royalStorePassword").orNull
                keyAlias = System.getenv("ROYAL_KEY_ALIAS")
                    ?: providers.gradleProperty("royalKeyAlias").orNull
                keyPassword = System.getenv("ROYAL_KEY_PASSWORD")
                    ?: providers.gradleProperty("royalKeyPassword").orNull
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // B-06: never silently fall back to the debug key.
            signingConfig = if (System.getenv("ROYAL_KEYSTORE") != null ||
                providers.gradleProperty("royalKeystore").isPresent
            ) {
                signingConfigs.getByName("release")
            } else {
                null
            }
        }
        debug {
            applicationIdSuffix = ""
            isDebuggable = true
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            // Uncompressed libs allow direct mapping from the APK (required for
            // 16 KB page alignment of our own library). Costs APK size (B-35).
            useLegacyPackaging = false
        }
    }

    buildFeatures {
        buildConfig = true
    }

    androidResources {
        noCompress += listOf("ttf")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// B-06: a release build without a keystore must fail, not sign with the debug key.
gradle.taskGraph.whenReady {
    val wantsRelease = allTasks.any { it.name.matches(Regex(".*(assemble|bundle|package)Release.*")) }
    val hasKeystore = System.getenv("ROYAL_KEYSTORE") != null ||
        providers.gradleProperty("royalKeystore").isPresent
    if (wantsRelease && !hasKeystore) {
        throw GradleException(
            "Release build needs ROYAL_KEYSTORE (+ROYAL_STORE_PASSWORD/ROYAL_KEY_ALIAS/ROYAL_KEY_PASSWORD). " +
                "Refusing to sign with the debug key."
        )
    }
}

val fetchNative by tasks.registering(Exec::class) {
    workingDir = project.file("..")
    commandLine("bash", "fetch-native.sh")
    if (project.hasProperty("x86")) environment("RC_WITH_X86", "1")
    inputs.file("../fetch-native.sh")
    outputs.dir("src/main/jniLibs")
}

val syncAssets by tasks.registering(Exec::class) {
    workingDir = project.file("..")
    commandLine("bash", "sync-assets.sh")
    val repoRoot = rootProject.projectDir.parentFile
    inputs.dir(File(repoRoot, "src"))
    inputs.file(File(repoRoot, "android/preload-android.js"))
    inputs.file(File(repoRoot, "android/sync-assets.sh"))
    inputs.file(File(repoRoot, "package-lock.json"))
    outputs.dir("src/main/assets")
}

tasks.named("preBuild") {
    dependsOn(fetchNative)
    dependsOn(syncAssets)
}
