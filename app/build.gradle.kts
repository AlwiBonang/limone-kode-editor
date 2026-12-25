plugins {
    id("com.android.application")
}

val keystorePath: String? = System.getenv("KEYSTORE_PATH")

android {
    namespace = "id.limone"
    compileSdk { version = release(37) }

    defaultConfig {
        applicationId = "id.limone"
        minSdk = 26
        // Harus 28: Android melarang menjalankan binary unduhan pada target yang lebih baru
        targetSdk = 28
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        // Hanya HP ARM64 (PRD)
        ndk { abiFilters += "arm64-v8a" }
    }

    // Pustaka native terminal (PTY)
    externalNativeBuild {
        ndkBuild { path = file("src/main/jni/Android.mk") }
    }

    signingConfigs {
        if (keystorePath != null) {
            create("limone") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASS")
                keyAlias = "limone"
                keyPassword = System.getenv("KEYSTORE_PASS")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("limone") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Jar lsp4j membawa berkas keterangan dengan nama yang sama
    packaging {
        resources.excludes += setOf("about.html", "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES", "META-INF/{AL2.0,LGPL2.1}")
    }

    lint {
        // targetSdk 28 disengaja (distribusi di luar Play Store)
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("io.github.rosemoe:editor:0.24.7")
    // Dipakai sumber terminal Termux
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("io.github.rosemoe:language-textmate:0.24.7")
    // IntelliSense (LSP)
    implementation("io.github.rosemoe:editor-lsp:0.24.7")
    implementation("org.eclipse.lsp4j:org.eclipse.lsp4j:1.0.0")
    // Dipakai pendengar completion (Completion.kt); versi sama dengan editor-lsp
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Ikon SVG dari tema ikon impor
    implementation("com.caverock:androidsvg-aar:1.4")
    // Mesin regex yang sama dengan VS Code
    implementation("io.github.rosemoe:oniguruma-native:0.24.7")
}
