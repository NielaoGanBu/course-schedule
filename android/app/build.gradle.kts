import java.util.Properties

plugins {
    id("com.android.application")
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
        versionCode = 4
        versionName = "1.3"
        // 课表网页的地址；小组件的数据由这个网页通过 KbApp 交给 App
        buildConfigField("String", "SITE_URL", "\"https://kb.nyqking.top/\"")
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
            // 模拟器里用本机的开发服务器：DEMO=1 npm run dev，再打开 /?demo
            buildConfigField("String", "SITE_URL", "\"http://10.0.2.2:8310/?demo\"")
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
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation("androidx.webkit:webkit:1.15.0")
}
