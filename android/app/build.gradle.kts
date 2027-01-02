plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.kevinwcode.personalapi"
    compileSdk = 36

    defaultConfig {
        // SpecMe 1.0. The package name is permanent once on Google Play. It differs from the 0.21 app
        // (com.kevinwcode.personalapi) and the test build (...personalapi.rework), so all three can sit side by side;
        // moving data between them goes through Settings > Backup (see docs/move-to-specme.md).
        applicationId = "com.kevinwcode.specme"
        minSdk = 29
        targetSdk = 35
        versionCode = 100
        versionName = "1.0"
        manifestPlaceholders["appLabel"] = "SpecMe"
        manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher"
        // -PtestBuild: the same code as the old "Personal API Rework" test app, so it updates that app in place
        // (same package and debug key). Its backup then carries settings too, for moving to SpecMe.
        if (project.hasProperty("testBuild")) {
            applicationId = "com.kevinwcode.personalapi.rework"
            versionNameSuffix = "-test"
            manifestPlaceholders["appLabel"] = "Personal API Rework"
        }
    }

    // The dashboard page is the PC server's own file, bundled so the app can show it without the server.
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/dashboard"))

    // The release (Play Store) key is never in the repository. CI writes it from the repository's secrets
    // (RELEASE_KEYSTORE_BASE64 and the three passwords below); without them a release build is left unsigned.
    val releaseStore = System.getenv("RELEASE_STORE_FILE")?.let { file(it) }?.takeIf { it.exists() }

    signingConfigs {
        // A fixed key so each new APK installs over the last one instead of needing an uninstall.
        // For test downloads only (it's the public debug key); store builds use the release key.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseStore != null) {
            create("release") {
                storeFile = releaseStore
                storePassword = System.getenv("RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            // No shrinking: the page talks to the app through @JavascriptInterface methods, which R8 would rename.
            isMinifyEnabled = false
            if (releaseStore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

val copyDashboard = tasks.register<Copy>("copyDashboard") {
    from(rootProject.file("../app/static/dashboard.html"))
    into(layout.buildDirectory.dir("generated/dashboard"))
}
tasks.named("preBuild") { dependsOn(copyDashboard) }

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.health.connect:connect-client:1.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
