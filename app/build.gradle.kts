plugins { id("com.android.application"); kotlin("android") }
// Default debug/CI identity remains isolated; trusted signing builds supply both values.
val anchorVersionCode = providers.gradleProperty("anchorVersionCode").orNull
val anchorVersionName = providers.gradleProperty("anchorVersionName").orNull
require((anchorVersionCode == null) == (anchorVersionName == null)) { "Specify both Anchor version properties together" }
val resolvedVersionCode = anchorVersionCode?.toIntOrNull() ?: 1
require(anchorVersionCode == null || (anchorVersionCode == resolvedVersionCode.toString() && resolvedVersionCode in 100001..2100000000)) { "Invalid Anchor delivery versionCode" }
require(anchorVersionName == null || Regex("0\\.1\\.[1-9][0-9]*").matches(anchorVersionName)) { "Invalid Anchor delivery versionName" }

// A trusted build may supply the verified HTTPS invitation/service origin.
val circleOrigin = providers.gradleProperty("anchorCircleOrigin").orNull ?: ""
require(circleOrigin.isEmpty() || Regex("https://[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?\\.[a-z]{2,}").matches(circleOrigin)) { "Invalid Circle origin" }
val circleHost = circleOrigin.removePrefix("https://").ifEmpty { "anchor-invite.invalid" }

android {
    buildFeatures { buildConfig = true }
    namespace = "com.edenpractical.anchor"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.edenpractical.anchor"
        minSdk = 26
        targetSdk = 36
        versionCode = resolvedVersionCode
        versionName = anchorVersionName ?: "0.1"
        buildConfigField("String", "CIRCLE_ORIGIN", "\"" + circleOrigin + "\"")
        manifestPlaceholders["circleHost"] = circleHost
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        debug { applicationIdSuffix = ".qa"; versionNameSuffix = "-qa" }
        release {
            isMinifyEnabled = false
            // Hosted association and denial smoke run 52886668393 passed. QA remains offline by default.
            val releaseOrigin = circleOrigin.ifEmpty { "https://eden-anchor-circle.playerj-d-eden.workers.dev" }
            buildConfigField("String", "CIRCLE_ORIGIN", "\"" + releaseOrigin + "\"")
            manifestPlaceholders["circleHost"] = releaseOrigin.removePrefix("https://")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core:1.15.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
