import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.grandcouncil.remote"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.grandcouncil.remote"
        minSdk = 26
        // targetSdk 37 = Android 17：平台自此强制本地网络访问权限（ACCESS_LOCAL_NETWORK），
        // 已在 Manifest 声明并运行时申请（LocalNetworkPermission.kt）。不靠降 targetSdk 绕过
        //——官方文档写明旧 targetSdk 的隐式授予只是临时过渡。对照实验旋钮 gcTargetSdk 已随
        // 根因定谳移除（20261214）。
        targetSdk = 37
        versionCode = 18
        versionName = "0.1.13"
    }

    // 20261213 诊断通道：真机连接超时定谳为「按应用的网络规则放公网、拦局域网段」，且
    // 彻底卸载重装（新 uid）后规则照常生效——说明规则按包名/侧载身份在安装时重新套用，
    // 不是残留脏状态。diag flavor 换包名（com.grandcouncil.remote.diag）给出全新身份档案：
    // 用于实锤规则键控对象（包名级 vs 全侧载包级），兼作可用后备包。与正式包并存不互覆盖。
    flavorDimensions += "channel"
    productFlavors {
        create("standard") {
            dimension = "channel"
        }
        create("diag") {
            dimension = "channel"
            applicationIdSuffix = ".diag"
            // 应用名区分走 src/diag/res 源集覆盖（AGP 9 默认禁 flavor resValue）
        }
    }

    // 统一 release 签名：本地与 CI 共用一把 key，避免不同签名覆盖安装被拦截。
    // keystore 从环境变量读；缺省回退 debug 签名（开发/未配置密钥时不打断构建）。
    signingConfigs {
        create("release") {
            val storeFileEnv = System.getenv("SIGNING_STORE_FILE")
            val storePassEnv = System.getenv("SIGNING_STORE_PASSWORD")
            val keyAliasEnv = System.getenv("SIGNING_KEY_ALIAS")
            val keyPassEnv = System.getenv("SIGNING_KEY_PASSWORD")
            if (!storeFileEnv.isNullOrBlank() && storePassEnv != null &&
                keyAliasEnv != null && keyPassEnv != null
            ) {
                storeFile = file(storeFileEnv)
                storePassword = storePassEnv
                keyAlias = keyAliasEnv
                keyPassword = keyPassEnv
            }
        }
    }

    buildTypes {
        release {
            // 有统一签名环境变量则用之，否则回退 debug（开发构建不签名也能装）
            signingConfig = if (System.getenv("SIGNING_STORE_FILE") != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            // 20261214：debug 包复用正式签名——可直接覆盖安装到已装 release 的设备
            //（debug key 会冲突，必须卸载重装）。FLAG_DEBUGGABLE 自然为真，
            // DebugApiServer（127.0.0.1:8770）随之启用，用于真机自动化调试。
            signingConfig = if (System.getenv("SIGNING_STORE_FILE") != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // tl2479：BuildConfig.BUILD_STAMP 注入构建日期+commit（关于区显示构建戳辨识装机新旧）
        buildConfig = true
    }
}

// tl2479：构建戳=「yyyyMMdd-<git short sha>」注入 BuildConfig.BUILD_STAMP。
// fork 纪律「版本号不自增」→ versionName 恒 0.1.13，装机新旧靠构建戳辨识。
// 取不到 git（无仓库/无 git 环境）降级 "unknown"——不崩、不阻断构建（验收 A2）。
val buildStamp: String = runCatching {
    val sha = providers.exec {
        commandLine("git", "rev-parse", "--short", "HEAD")
    }.standardOutput.asText.get().trim()
    val date = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    if (sha.isEmpty()) "unknown" else "$date-$sha"
}.getOrDefault("unknown")

androidComponents {
    onVariants { variant ->
        variant.buildConfigFields?.put(
            "BUILD_STAMP",
            com.android.build.api.variant.BuildConfigField("String", "\"$buildStamp\"", "tl2479 build stamp"),
        )
    }
}

// built-in Kotlin：jvmTarget 默认跟随 compileOptions.targetCompatibility（AGP 9 文档），
// 无需单独设置 kotlin.compilerOptions

dependencies {
    // 702：JVM 单元测试（纯逻辑测试，无 Android 依赖）
    testImplementation(libs.junit)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    // Compose（BOM 统一版本）
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // 网络：Retrofit 3 + OkHttp 5（SSE）
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)

    // 序列化与并发
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    // 连接配置持久化（token 安全存储见 M2 Keystore 基线）
    implementation(libs.androidx.datastore.preferences)

    // A4 生物识别锁
    implementation(libs.androidx.biometric)

    // GC-20 扫码配对：CameraX 预览/分析 + ML Kit 条码识别
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)

    // Debug-only embedded API server (BuildConfig.DEBUG builds; see DebugApiServer)
    implementation("org.nanohttpd:nanohttpd:2.3.1") // release builds compile DebugApiServer too (runtime-guarded by FLAG_DEBUGGABLE)

    // 单元测试（任务 542：连接身份归一化等价类）
    testImplementation("junit:junit:4.13.2")
}
