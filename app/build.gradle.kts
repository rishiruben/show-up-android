plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
}

// Bump both on every release. versionCode must only ever go up.
val appVersionName = "2.0.0"
val appVersionCode = 2

android {
    namespace = "com.rishiruben.showup"
    compileSdk = 36

    defaultConfig {
        // Permanent: Android treats a different id as a different app.
        applicationId = "com.rishiruben.showup"
        minSdk = 28
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
    }

    // One flavour, kept so the inherited workflows' task names (assembleFossRelease) still work.
    flavorDimensions += "store"
    productFlavors {
        create("foss") {
            dimension = "store"
        }
    }

    signingConfigs {
        create("release") {
            // PKCS#12 keystore decoded from a GitHub Actions secret during the release build; never committed.
            val keystoreFile = file("release.jks")
            if (keystoreFile.exists()) {
                storeFile = keystoreFile
                storeType = "pkcs12"
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        getByName("debug") {
            applicationIdSuffix = ".debug"
        }
        // Debug-signed, minified build: checks the R8 rules in CI without the release key.
        create("minify") {
            initWith(getByName("debug"))
            matchingFallbacks += listOf("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.1"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    // Fixed file name, so https://github.com/rishiruben/show-up-android/releases/latest/download/show-up.apk always works.
    applicationVariants.all {
        if (buildType.name == "release") {
            outputs.all {
                (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName = "show-up.apk"
            }
        }
    }
    dependenciesInfo {
        // Leave out the Google-encrypted dependency block; the source is public anyway.
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.foundation)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.health.connect)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.webkit)

    testImplementation(libs.junit)
    // Android's own org.json only works on a phone.
    testImplementation(libs.json)
}

// On develop, CI also runs the release build on an emulator against the website's branch: see e2e/run.sh.
// This block and e2e/ stay on develop.
if (System.getenv("GITHUB_ACTIONS") == "true" && System.getenv("GITHUB_REF_NAME") == "develop") {
    android.buildTypes.getByName("release").signingConfig = android.signingConfigs.getByName("debug")
    val e2e = tasks.register<Exec>("e2e") {
        dependsOn("assembleFossRelease")
        workingDir = rootDir
        commandLine("bash", "e2e/run.sh")
        isIgnoreExitValue = true
    }
    tasks.matching { it.name == "assembleDebug" }.configureEach { finalizedBy(e2e) }
    val outcome = rootProject.file("e2e/out/result")
    tasks.withType<Test>().configureEach {
        doFirst { check(outcome.readText().trim() == "ok") { "Emulator test: ${outcome.readText()}" } }
    }
}
