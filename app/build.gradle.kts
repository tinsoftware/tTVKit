plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "net.tinsoftware.tdeskit"
    compileSdk = 35
    defaultConfig {
        applicationId = "net.tinsoftware.tdeskit"
        minSdk = 23
        targetSdk = 35
        // 1.2.3 → mã 10203. TTVKIT_VERSION, TTVKIT_UPDATE_URL: chỉ để thử cập nhật (địa chỉ thử được phép là http)
        val ver = System.getenv("TTVKIT_VERSION") ?: "0.12.0"
        versionName = ver
        versionCode = ver.split('.').fold(0) { a, p -> a * 100 + p.toInt() }
        val testUrl = System.getenv("TTVKIT_UPDATE_URL")
        buildConfigField("String", "UPDATE_URL", "\"" + (testUrl ?: "https://github.com/tinsoftware/tDesKit-releases/releases/download/tv/tDesKit-TV-update.json") + "\"")
        // địa chỉ thử nghiệm (http) chỉ dùng khi build ở máy
        val karaokeUrl = System.getenv("TTVKIT_KARAOKE_URL")
        buildConfigField("String", "KARAOKE_URL", "\"" + (karaokeUrl ?: "https://tkaraokelist.tinsoftware.net/?k=phong-tv&tv=1") + "\"")
        val relayUrl = System.getenv("TTVKIT_RELAY_URL")
        buildConfigField("String", "RELAY_URL", "\"" + (relayUrl ?: "https://tdeskit.tinsoftware.net") + "\"")
        manifestPlaceholders["cleartext"] = (testUrl != null || karaokeUrl != null || relayUrl != null).toString()
    }
    // Khóa ký chính thức lấy từ biến môi trường, không để trong kho mã. Không có thì ký bằng khóa thử của máy build.
    val keyFile = System.getenv("TTVKIT_KEYSTORE")
    if (keyFile != null) signingConfigs.create("official") {
        storeFile = file(keyFile)
        storePassword = System.getenv("TTVKIT_KEYSTORE_PASS")
        keyAlias = System.getenv("TTVKIT_KEY_ALIAS")
        keyPassword = System.getenv("TTVKIT_KEY_PASS")
    }
    packaging { resources.excludes += setOf("META-INF/versions/**", "org/bouncycastle/**") }
    buildTypes {
        release {
            isMinifyEnabled = true
            signingConfig = signingConfigs.getByName(if (keyFile != null) "official" else "debug")
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")   // tạo mã QR – Apache 2.0
    implementation("org.bouncycastle:bcprov-jdk15to18:1.78.1") // X25519, ChaCha20-Poly1305, PBKDF2 cho Android cũ – MIT
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
