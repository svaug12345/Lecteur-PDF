plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.svaug.lecteurpdf"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.svaug.lecteurpdf"
        minSdk = 26          // Android 8 minimum
        targetSdk = 35
        // ⚠️ À augmenter à CHAQUE mise à jour (versionCode +1, versionName au choix)
        versionCode = 1
        versionName = "1.0.0"
    }

    // Clé de signature fixe : indispensable pour pouvoir installer une mise à jour
    // par-dessus l'ancienne version sans tout désinstaller.
    signingConfigs {
        create("release") {
            storeFile = file("lecteurpdf.jks")
            storePassword = "lecteurpdf"
            keyAlias = "lecteurpdf"
            keyPassword = "lecteurpdf"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures { buildConfig = true }   // pour afficher la version dans l'appli

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.12.0")
}
