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
        versionCode = 1
        versionName = "1.0.0 Alpha"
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
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.camera:camera-core:1.4.1")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    implementation("com.google.mediapipe:tasks-vision:0.10.14")
}

val downloadHandModel by tasks.registering {
    val modelDir = layout.projectDirectory.dir("src/main/assets")
    outputs.file(modelDir.file("hand_landmarker.task"))
    doLast {
        val dir = modelDir.asFile
        dir.mkdirs()
        val model = dir.resolve("hand_landmarker.task")
        if (!model.exists() || model.length() < 1_000_000L) {
            val url = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
            url.toURL().openStream().use { input -> model.outputStream().use(input::copyTo) }
        }
    }
}
tasks.named("preBuild").configure { dependsOn(downloadHandModel) }
