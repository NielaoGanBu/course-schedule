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

// 版本：默认是上理课表正式版；`-Pedition=multi` 打多校测试版。
// 多校测试版是另一个独立 App（不同包名、名称、图标、版本号），可以和正式版同时装，不会覆盖正式版，也不走正式版的自动更新。
val edition = (findProperty("edition") as String?)?.trim()?.ifEmpty { null } ?: "usst"
require(edition == "usst" || edition == "multi") { "edition 只能是 usst 或 multi" }
val multi = edition == "multi"
// 多校测试版固定用仓库里的测试签名，任何人打出来的测试包都能互相覆盖升级。
// 这把密钥只给测试版用，和正式版的签名无关；如需更换，在 CI 里设置 MULTI_BETA_STORE_PASSWORD 等变量覆盖。
val betaStore = rootProject.file("beta/multi-beta.jks")

// 仅打包本仓库的课表采集器，不从网络加载可执行脚本。
abstract class SchoolAssets : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val files: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun copyAssets() {
        files.forEach { it.copyTo(output.file(it.name).get().asFile, overwrite = true) }
    }
}

if (multi) androidComponents.onVariants { variant ->
    val assets = tasks.register<SchoolAssets>("prepare" + variant.name.replaceFirstChar { it.uppercase() } + "SchoolAssets") {
        files.from(listOf("grab.js", "schools.json", "template.csv").map { rootProject.file("../web/multi/$it") })
    }
    variant.sources.assets?.addGeneratedSourceDirectory(assets, SchoolAssets::output)
}

android {
    namespace = "top.nyqking.kb"
    compileSdk = 37
    sourceSets.getByName("test").resources.directories.addAll(listOf("../../web/multi", "../../tests/fixtures"))

    defaultConfig {
        applicationId = "top.nyqking.kb"
        minSdk = 26
        targetSdk = 36
        versionCode = 21
        versionName = "2.7.1"
        // 原生课表和应用内更新共用的 HTTPS 服务。
        buildConfigField("String", "SITE_ORIGIN", "\"https://kb.nyqking.top\"")
        buildConfigField("boolean", "MULTI_SCHOOL", "false")
        buildConfigField("boolean", "UPDATES_ENABLED", "true")
        manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher"
        manifestPlaceholders["shareScheme"] = "usstkb"
        // 正式版只走 HTTPS；多校版仅允许上大教务的已知 HTTP 跳转
        manifestPlaceholders["netConfig"] = if (multi) "@xml/network_multi" else "@xml/network_default"

        if (multi) {
            applicationId = "top.nyqking.kb.multi"
            versionCode = 6
            versionName = "2.7.1-multi-beta.1"
            buildConfigField("boolean", "MULTI_SCHOOL", "true")
            buildConfigField("boolean", "UPDATES_ENABLED", "false")
            manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher_multi"
            // 同学分享的 usstkb:// 链接留给正式版打开，测试版不抢
            manifestPlaceholders["shareScheme"] = "usstkbmulti"
        }
    }

    signingConfigs {
        if (multi) {
            create("multiBeta") {
                storeFile = System.getenv("MULTI_BETA_STORE_FILE")?.let(::file) ?: betaStore
                storePassword = System.getenv("MULTI_BETA_STORE_PASSWORD") ?: "multi-beta-test"
                keyAlias = System.getenv("MULTI_BETA_KEY_ALIAS") ?: "multi-beta"
                keyPassword = System.getenv("MULTI_BETA_KEY_PASSWORD") ?: "multi-beta-test"
            }
        }
        if (canSignRelease && !multi) {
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
            // 调试包要连本机开发服务器（http://10.0.2.2:8310）
            manifestPlaceholders["netConfig"] = "@xml/network_debug"
            // 模拟器里用本机的开发服务器。
            buildConfigField("String", "SITE_ORIGIN", "\"http://10.0.2.2:8310\"")
            resValue("string", "app_name", if (multi) "课表多校 调试" else "上理课表 调试")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (multi) {
                signingConfig = signingConfigs.getByName("multiBeta")
            } else if (canSignRelease) {
                signingConfig = signingConfigs.getByName("release")
            }
            resValue("string", "app_name", if (multi) "课表 多校测试版" else "上理课表")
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
