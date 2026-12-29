import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 正式签名信息放在仓库外：local.properties 同级的 keystore.properties，或同名环境变量。
// 两者都没有时用调试签名，仍可安装，但不能覆盖安装正式签名的版本。
val signingProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
fun signing(key: String): String? = signingProps.getProperty(key) ?: System.getenv(key)

android {
    namespace = "io.github.lordeve.xgifsaver"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.lordeve.xgifsaver"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (signing("XGIF_KEYSTORE") != null) {
            create("release") {
                storeFile = file(signing("XGIF_KEYSTORE")!!)
                storePassword = signing("XGIF_KEYSTORE_PASSWORD")
                keyAlias = signing("XGIF_KEY_ALIAS")
                keyPassword = signing("XGIF_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
