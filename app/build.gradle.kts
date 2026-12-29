plugins { id("com.android.application"); kotlin("android") }
// Default debug/CI identity remains isolated; trusted signing builds supply both values.
val anchorVersionCode = providers.gradleProperty("anchorVersionCode").orNull
val anchorVersionName = providers.gradleProperty("anchorVersionName").orNull
require((anchorVersionCode == null) == (anchorVersionName == null)) { "Specify both Anchor version properties together" }
val resolvedVersionCode = anchorVersionCode?.toIntOrNull() ?: 1
require(anchorVersionCode == null || (anchorVersionCode == resolvedVersionCode.toString() && resolvedVersionCode in 100001..2100000000)) { "Invalid Anchor delivery versionCode" }
require(anchorVersionName == null || Regex("0\\.1\\.[1-9][0-9]*").matches(anchorVersionName)) { "Invalid Anchor delivery versionName" }

android {
    namespace = "com.edenpractical.anchor"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.edenpractical.anchor"
        minSdk = 26
        targetSdk = 36
        versionCode = resolvedVersionCode
        versionName = anchorVersionName ?: "0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        debug { applicationIdSuffix = ".qa"; versionNameSuffix = "-qa" }
        release { isMinifyEnabled = false }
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
