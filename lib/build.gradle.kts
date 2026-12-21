@file:Suppress("UnstableApiUsage")

import com.vanniktech.maven.publish.AndroidSingleVariantLibrary

plugins {
    id("com.android.library")
    id("kotlin-android")
    id("kotlin-parcelize")
    id("com.vanniktech.maven.publish")
    signing
}

android {
    namespace = "se.gustavkarlsson.track"
    compileSdk = Versions.compileSdk

    compileOptions {
        sourceCompatibility = Versions.java
        targetCompatibility = Versions.java
    }

    kotlinOptions {
        jvmTarget = Versions.jvmTarget
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    defaultConfig {
        minSdk = Versions.minLibSdk
        aarMetadata {
            minCompileSdk = Versions.compileSdk
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    lint {
        @Suppress("UnstableApiUsage")
        checkDependencies = true
    }
}

mavenPublishing {
    publishToMavenCentral()
    configure(AndroidSingleVariantLibrary(variant = "release", sourcesJar = true, publishJavadocJar = true))
    coordinates("se.gustavkarlsson.track", "track", findProperty("releaseVersion") as String)
    pom {
        name.set("Track")
        description.set("Simple on-device event tracking for Android")
        inceptionYear.set("2019")
        url.set("https://github.com/gustavkarlsson/track/")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/license/mit")
            }
        }
        developers {
            developer {
                id.set("gustavkarlsson")
                name.set("Gustav Karlsson")
                url.set("https://github.com/gustavkarlsson/")
            }
        }
        scm {
            url.set("https://github.com/gustavkarlsson/track/")
            connection.set("scm:git:git://github.com/gustavkarlsson/track.git")
            developerConnection.set("scm:git:ssh://git@github.com/gustavkarlsson/track.git")
        }
    }
}

signing {
    val signingKey = findProperty("signingKey") as? String
    val signingPassword = findProperty("signingPassword") as? String
    isRequired = signingKey != null && signingPassword != null
    useInMemoryPgpKeys(signingKey, signingPassword)
}

dependencies {
    implementation(kotlin("stdlib", Versions.kotlin))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:${Versions.coroutines}")
    implementation("androidx.annotation:annotation:${Versions.annotations}")

    lintPublish(project(":lint"))

    testImplementation("junit:junit:${Versions.junit}")
    testImplementation("io.strikt:strikt-core:${Versions.strikt}")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:${Versions.coroutines}")
    testImplementation("org.mockito:mockito-core:${Versions.mockito}")
    testImplementation("com.nhaarman.mockitokotlin2:mockito-kotlin:${Versions.mockitoKotlin}")

    androidTestImplementation("io.strikt:strikt-core:${Versions.strikt}")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:${Versions.coroutines}")
    androidTestImplementation("androidx.test:runner:${Versions.androidTest}")
}
