plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.hiresplayer.core.audio"
    compileSdk = 35
    defaultConfig { minSdk = 21 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:library"))
    implementation(project(":core:decoder-native"))
    implementation(project(":core:usb-dac-native"))
    implementation(libs.media3.common)
    implementation(libs.media3.session)
    implementation(libs.coroutines.android)
}
