// vendored from Termux via SA4C-TERMINAL (Apache License 2.0)
plugins { id("com.android.library") }
android {
    namespace = "com.termux.emulator"
    compileSdk = 35
    defaultConfig { minSdk = 28 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation("androidx.annotation:annotation:1.9.1")
}
android { externalNativeBuild { ndkBuild { path = file("src/main/jni/Android.mk") } } }
