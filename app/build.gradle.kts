plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

android {
    namespace = "app.naksha"
    compileSdk = 35
    defaultConfig { applicationId = "app.naksha"; minSdk = 26; targetSdk = 35; versionCode = 11; versionName = "1.8.2"; ndk { abiFilters += "arm64-v8a" } }
    // The key that signs releases is not in the repository. Its place and password come from the environment.
    val key = System.getenv("NAKSHA_KEYSTORE")
    if (key != null) signingConfigs { create("own") { storeFile = file(key); storePassword = System.getenv("NAKSHA_PASSWORD"); keyAlias = "app"; keyPassword = System.getenv("NAKSHA_PASSWORD") } }
    buildTypes { release { isMinifyEnabled = true; proguardFiles("proguard-rules.pro"); if (key != null) signingConfig = signingConfigs["own"] } }
    // BRouter finds the way on the phone. Its source lies in the folder "brouter".
    sourceSets["main"].java.srcDir("../brouter")
    compileOptions { sourceCompatibility = JavaVersion.VERSION_1_8; targetCompatibility = JavaVersion.VERSION_1_8 }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8) } }

dependencies {
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.1")
    implementation("androidx.core:core:1.15.0")
}
