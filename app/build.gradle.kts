plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.armper"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.armper"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0-alpha01"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:2.8.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")

    // Temporary local-only bridge to the unlicensed offline-translator AAR.
    // The file is gitignored and must not be shipped. The app builds and shows OCR
    // without it; translation becomes available when the file is present.
    val offlineTranslatorAar = file("libs/offline-translator.aar")
    if (offlineTranslatorAar.exists()) {
        implementation(files(offlineTranslatorAar))
    }

    testImplementation("junit:junit:4.13.2")
}
