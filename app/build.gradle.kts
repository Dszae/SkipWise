plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "app.skipwise"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.skipwise"
        minSdk = 26
        targetSdk = 36
        versionCode = 14
        versionName = "1.13"
    }
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            isDefault = true
            buildConfigField("boolean", "SELF_UPDATE", "true")
            buildConfigField("String", "INVITE", "\"github.com/Dszae/SkipWise\"")
            buildConfigField("String", "INVITE_URL", "\"https://github.com/Dszae/SkipWise\"")
        }
        create("play") {
            buildConfigField("boolean", "SELF_UPDATE", "false") // Google Play doesn't allow it
            buildConfigField("String", "INVITE", "\"SkipWise on Google Play\"")
            buildConfigField("String", "INVITE_URL", "\"https://play.google.com/store/apps/details?id=app.skipwise\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.setForkEvery(1) // a second test that opens the whole app in one process never gets past loading
            it.maxParallelForks = 2
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0") // scans without camera permission
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform("androidx.compose:compose-bom:2025.02.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
