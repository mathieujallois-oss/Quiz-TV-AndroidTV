plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Code de version automatique en CI : chaque push construit un code plus
// grand que le precedent, condition pour qu'Android accepte la mise a jour
// par-dessus. En local, code fixe de la version courante.
val ciRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()

android {
    namespace = "com.quiztv.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.quiztv.tv"
        minSdk = 26
        targetSdk = 35
        versionCode = if (ciRunNumber != null) 1000 + ciRunNumber else 4
        versionName = "1.2.1"
    }

    signingConfigs {
        create("stable") {
            storeFile = file("quiztv-release.p12")
            storePassword = "quiztvandroid"
            keyAlias = "quiztv"
            keyPassword = "quiztvandroid"
        }
    }
    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("stable")
        }
        release {
            signingConfig = signingConfigs.getByName("stable")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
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
}
