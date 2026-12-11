import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val appVersionCode = (project.findProperty("APP_VERSION_CODE") as String?)?.toIntOrNull() ?: 1
val appVersionName = (project.findProperty("APP_VERSION_NAME") as String?) ?: "1.0.0"

android {
    namespace = "com.mrl.headmouse"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mrl.headmouse"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        buildConfigField(
            "String",
            "UPDATE_MANIFEST_URL",
            "\"https://raw.githubusercontent.com/subhoxsaha/head-mouse-android/main/update.json\""
        )
        buildConfigField(
            "String",
            "GITHUB_RELEASES_API",
            "\"https://api.github.com/repos/subhoxsaha/head-mouse-android/releases/latest\""
        )
        buildConfigField(
            "String",
            "MODELS_MANIFEST_URL",
            "\"https://mrl-eye-multitask.vercel.app/models/models.json\""
        )
    }

    val keystorePropsFile = rootProject.file("keystore.properties")
    val hasSigning = keystorePropsFile.isFile
    signingConfigs {
        if (hasSigning) {
            val props = Properties().apply { FileInputStream(keystorePropsFile).use { load(it) } }
            create("release") {
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    androidResources {
        noCompress += listOf("onnx", "json")
    }
}

dependencies {
    val cameraXVersion = "1.4.2"
    implementation("androidx.camera:camera-core:$cameraXVersion")
    implementation("androidx.camera:camera-camera2:$cameraXVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraXVersion")

    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("com.google.android.material:material:1.12.0")
}
