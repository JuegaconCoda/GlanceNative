plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// GlanceNative for Android. This public tree builds only the Official variant (`release`); the development builds of
// the project are not part of it. Kotlin is provided by AGP 9.2 (built-in KGP 2.2.10).
android {
    namespace = "com.glancenative"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "com.glancenative"
        minSdk = 26
        targetSdk = 37
        versionCode = 64
        versionName = "0.9.5"
    }
    buildFeatures { compose = true; buildConfig = true }
    // Per-app language (Android 13+ system settings), generated from res/values-*; res/values is English, see res/resources.properties.
    androidResources { generateLocaleConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            buildConfigField("boolean", "ADVANCED_EXTRACTION", "true")
            manifestPlaceholders["eiReleaseLabel"] = "@string/app_name"
            manifestPlaceholders["eiReleaseListenerLabel"] = "@string/listener_name"
        }
    }
    testBuildType = "release"
    testOptions.unitTests.all {
        val repoRoot = rootProject.projectDir.parentFile.parentFile
        it.systemProperty("ei.repoRoot", repoRoot.absolutePath)
        // 19E.2: AppStringsTest, PluralsTest and TestStrings read the resource files, manifests and sources themselves.
        it.inputs.files(fileTree("src") { include("*/res/values*/*.xml", "*/AndroidManifest.xml", "*/java/**/*.kt") }).withPropertyName("appStrings")
        // Shared wire fixtures must invalidate JVM test results when changed outside this module.
        it.inputs.dir(repoRoot.resolve("apps/even-hub/test/fixtures")).withPropertyName("wireFixtures")
        it.inputs.file(repoRoot.resolve("apps/android/app/src/main/assets/presentation/hud.json")).withPropertyName("hudDesignCatalog")
        it.inputs.files(repoRoot.resolve("scripts/durable-interop.mjs"), fileTree(repoRoot.resolve("apps/even-hub/src")) {
            include("**/*.ts", "**/*.json")
        }).withPropertyName("durableInteropClient")
    }
}
// Only the Official build exists in this tree.
androidComponents.beforeVariants(androidComponents.selector().withBuildType("debug")) { it.enable = false }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.08.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.compose.material3:material3")
    testImplementation("junit:junit:4.13.2")
}
