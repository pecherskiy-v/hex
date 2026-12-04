plugins {
    id("com.android.application") version "8.10.1" apply false
    kotlin("android") version "2.1.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20" apply false
    // Settings › Приватность › Лицензии открытого ПО: the list of every library's licence, made at build time
    // from the dependencies' POM files and embedded licences, and the activity that shows it.
    id("com.google.android.gms.oss-licenses-plugin") version "0.10.10" apply false
}
