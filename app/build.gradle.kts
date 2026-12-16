import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// debug.keystore.b64 为项目自带调试签名(公开 debug 密钥,详见 README);
// 首次构建时解码为 debug.keystore,保证所有构建产物签名一致,可直接覆盖安装。
val keystoreFile = file("debug.keystore")
val keystoreB64 = file("debug.keystore.b64")
if (!keystoreFile.exists() && keystoreB64.exists()) {
    keystoreFile.outputStream().use { out ->
        out.write(Base64.getMimeDecoder().decode(keystoreB64.readText().trim()))
    }
}
val hasCustomKeystore = keystoreFile.exists()

android {
    namespace = "com.xu.adbpad"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.xu.adbpad"
        minSdk = 21
        targetSdk = 34
        versionCode = 8
        versionName = "1.7"
    }

    signingConfigs {
        if (hasCustomKeystore) {
            create("debugCustom") {
                storeFile = keystoreFile
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = if (hasCustomKeystore) signingConfigs.getByName("debugCustom") else null
        }
        release {
            isMinifyEnabled = false
            signingConfig = if (hasCustomKeystore) signingConfigs.getByName("debugCustom") else null
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("org.conscrypt:conscrypt-android:2.5.2")
}
