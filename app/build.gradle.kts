plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "net.tinsoftware.ttvkit"
    compileSdk = 35
    defaultConfig {
        applicationId = "net.tinsoftware.ttvkit"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
    // Khóa ký chính thức lấy từ biến môi trường, không để trong kho mã. Không có thì ký bằng khóa thử của máy build.
    val keyFile = System.getenv("TTVKIT_KEYSTORE")
    if (keyFile != null) signingConfigs.create("official") {
        storeFile = file(keyFile)
        storePassword = System.getenv("TTVKIT_KEYSTORE_PASS")
        keyAlias = System.getenv("TTVKIT_KEY_ALIAS")
        keyPassword = System.getenv("TTVKIT_KEY_PASS")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            signingConfig = signingConfigs.getByName(if (keyFile != null) "official" else "debug")
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")   // tạo mã QR – Apache 2.0
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
