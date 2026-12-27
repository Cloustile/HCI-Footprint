plugins {
    id("com.android.application") version "9.1.1"
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("com.amap.api:3dmap-location-search:11.3.100_loc11.3.000_sea9.8.1")
    implementation("com.baidu.lbsyun:BaiduMapSDK_Map:9.0.4")
    implementation("com.baidu.lbsyun:BaiduMapSDK_Search:9.0.4")
}

android {
    namespace = "com.mapnote.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mapnote.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 7
        versionName = "0.4.2"
        // AMap ships only ARM libraries. Keep both services available on every supported ABI.
        ndk.abiFilters += setOf("arm64-v8a", "armeabi-v7a")
    }

    // Keep the fingerprint used for local AMap testing consistent across debug builds.
    val localDebugKeystore = rootProject.file(".signing/debug.keystore")
    if (localDebugKeystore.isFile) {
        signingConfigs.getByName("debug").storeFile = localDebugKeystore
    }
}
