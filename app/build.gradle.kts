plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.pig810.smartpen2gun"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.pig810.smartpen2gun"
        // 最低 Android 7.0；目标设备是 Android 8.1（API 27）32 位。
        // 工程不含任何 .so 原生库，所以 armeabi-v7a / arm64 / x86 都能装。
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 方便直接安装测试；要上商店请换成自己的签名
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    testOptions {
        // GunSim 的单元测试会间接碰到 android.opengl.Matrix 的桩实现，让桩安静地返回默认值
        unitTests.isReturnDefaultValues = true
    }
}

// 只用框架 API（Activity / GLSurfaceView / SoundPool / CameraManager），不依赖 AndroidX
dependencies {
    testImplementation("junit:junit:4.13.2")
}
