import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

/**
 * Clé de signature de publication. Les mots de passe ne sont pas dans ce fichier mais dans
 * `keystore.properties`, exclu du dépôt. Sans ce fichier, seul le build de debug marche —
 * ce qui est le cas au quotidien.
 */
val signature = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.faciligo.explainme"
    compileSdk = 36

    defaultConfig {
        // Définitif dès la première publication sur le Play Store.
        applicationId = "com.faciligo.explainme"
        minSdk = 26
        targetSdk = 36
        versionCode = 37
        versionName = "0.37"
    }

    signingConfigs {
        // Clé fixe : le conteneur de compilation est éphémère, un debug.keystore généré
        // changerait à chaque build et Android refuserait la mise à jour sur place.
        getByName("debug") {
            storeFile = file("../keystore/explainme-debug.jks")
            storePassword = "explainme"
            keyAlias = "explainme"
            keyPassword = "explainme"
        }
        if (signature.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(signature.getProperty("storeFile"))
                storePassword = signature.getProperty("storePassword")
                keyAlias = signature.getProperty("keyAlias")
                keyPassword = signature.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "IMPORT_MODELE", "true")
        }
        release {
            // Laissé à false volontairement : le gros du poids est dans les bibliothèques
            // natives de LiteRT-LM, que la minification ne réduit pas, et elle risquerait
            // de casser les appels JNI. À reconsidérer une fois la publication rodée.
            isMinifyEnabled = false
            buildConfigField("boolean", "IMPORT_MODELE", "false")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES",
                "META-INF/INDEX.LIST",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Modèle de langage exécuté sur le téléphone (Gemma via LiteRT-LM) : aucune clé, aucun réseau.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.17.1")
    // Achat unique via Google Play
    implementation("com.android.billingclient:billing-ktx:9.1.0")

    // Android
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Mots appris + révision
    // Room ≥ 2.7 requis : 2.6.1 ne lit pas les métadonnées Kotlin 2.4.
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
