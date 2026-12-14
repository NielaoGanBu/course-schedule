import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 发布签名：android/keystore.properties（不进仓库）里写 storePassword / keyAlias / keyPassword，
// 密钥文件是 android/keystore.jks。没有这两个文件时只能打 debug 包。
val signing = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val releaseStore = rootProject.file("keystore.jks")
val canSignRelease = releaseStore.exists() && signing.getProperty("storePassword") != null

android {
    namespace = "top.nyqking.kb"
    compileSdk = 37

    defaultConfig {
        applicationId = "top.nyqking.kb"
        minSdk = 26
        targetSdk = 36
        versionCode = 19
        versionName = "2.6.1"
        // 原生课表和应用内更新共用的 HTTPS 服务。
        buildConfigField("String", "SITE_ORIGIN", "\"https://kb.nyqking.top\"")
    }

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = releaseStore
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            // 模拟器里用本机的开发服务器。
            buildConfigField("String", "SITE_ORIGIN", "\"http://10.0.2.2:8310\"")
            resValue("string", "app_name", "上理课表 调试")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (canSignRelease) signingConfig = signingConfigs.getByName("release")
            resValue("string", "app_name", "上理课表")
        }
    }

    buildFeatures {
        buildConfig = true
        resValues = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    // 生成分享二维码（只用编码部分，纯 Java）
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    // 单元测试里用真实的 org.json（Android 自带的那份在 JVM 上只是空壳）
    testImplementation("org.json:json:20250517")
}
