import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
}

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("keystore.properties")
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

android {
    namespace = "com.xsnoopx.snoopblocker"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xsnoopx.snoopblocker"
        minSdk = 26
        targetSdk = 35
        versionCode = 23
        versionName = "1.0.15"
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        val storeFilePath = keystoreProperties.getProperty("storeFile")
        val storePasswordValue = keystoreProperties.getProperty("storePassword")
        val keyAliasValue = keystoreProperties.getProperty("keyAlias")
        val keyPasswordValue = keystoreProperties.getProperty("keyPassword")
        if (!storeFilePath.isNullOrBlank() && !storePasswordValue.isNullOrBlank()
            && !keyAliasValue.isNullOrBlank() && !keyPasswordValue.isNullOrBlank()
            && file(storeFilePath).isFile) {
            create("release") {
                storeFile = file(storeFilePath)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}