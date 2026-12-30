plugins {
  id("com.android.library")
}

android {
  namespace = "io.github.kerynex.android.ktv"
  compileSdk = 37

  defaultConfig {
    minSdk = 26
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}
