plugins {
    // AGP ≥ 8.10 requis par KSP 2.3 (addKspConfigurations) ; AGP 8.13 exige Gradle ≥ 8.13.
    id("com.android.application") version "8.13.2" apply false
    // Kotlin ≥ 2.4 requis : LiteRT-LM 0.17.1 est compilé avec Kotlin 2.4, AdMob 25.5 avec 2.3.
    id("org.jetbrains.kotlin.android") version "2.4.20" apply false
    id("com.google.devtools.ksp") version "2.3.12" apply false
}
