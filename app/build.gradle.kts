import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.zora.gesturescroll"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.zora.gesturescroll"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("androidx.camera:camera-core:1.4.1")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("com.google.mediapipe:tasks-vision:0.10.14")
}

val downloadHandModel by tasks.registering {
    val model = layout.projectDirectory.file("src/main/assets/hand_landmarker.task").asFile
    outputs.file(model)
    doLast {
        if (!model.exists() || model.length() < 1_000_000L) {
            model.parentFile.mkdirs()
            val connection = URL("https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task").openConnection()
            connection.setConnectTimeout(30000)
            connection.setReadTimeout(60000)
            connection.getInputStream().use { input ->
                model.outputStream().use { output -> input.copyTo(output) }
            }
        }
        check(model.exists() && model.length() > 1_000_000L) { "MediaPipe hand model download is incomplete" }
    }
}
tasks.named("preBuild").configure { dependsOn(downloadHandModel) }
