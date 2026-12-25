import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

val useOnnxGpu = project.findProperty("useOnnxGpu")?.toString()?.toBoolean() == true
val ortArtifact = if (useOnnxGpu) {
    "com.microsoft.onnxruntime:onnxruntime_gpu:1.32.0"
} else {
    "com.microsoft.onnxruntime:onnxruntime:1.32.0"
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

sourceSets {
    main {
        resources.srcDir(file("../app/src/main/assets"))
    }
}

val sharedRuntimeDeps by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = false
}

val jvmUiAttr = Attribute.of("ui", String::class.java)

fun Configuration.configureDesktopBundleAttributes() {
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(TargetJvmEnvironment.STANDARD_JVM))
        attribute(org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.attribute, org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.jvm)
        attribute(jvmUiAttr, "awt")
    }
    resolutionStrategy.dependencySubstitution {
        substitute(module("org.jetbrains.skiko:skiko"))
            .using(module("org.jetbrains.skiko:skiko-awt:0.8.18"))
    }
}

val windowsBundle by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    extendsFrom(sharedRuntimeDeps)
    configureDesktopBundleAttributes()
    exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-linux-x64")
    exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-linux-arm64")
    exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-macos-x64")
    exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-macos-arm64")
}

val macosArm64Bundle by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    extendsFrom(sharedRuntimeDeps)
    configureDesktopBundleAttributes()
    exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-linux-x64")
    exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-linux-arm64")
    exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-windows-x64")
    exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-windows-arm64")
    exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-macos-x64")
}

configurations.named("implementation") {
    extendsFrom(sharedRuntimeDeps)
}

dependencies {
    sharedRuntimeDeps(project(":cohere-asr-core"))
    sharedRuntimeDeps(compose.material3)
    sharedRuntimeDeps(compose.materialIconsExtended)
    sharedRuntimeDeps(ortArtifact)
    sharedRuntimeDeps("com.squareup.okhttp3:okhttp:4.12.0")
    sharedRuntimeDeps("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    sharedRuntimeDeps("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    sharedRuntimeDeps("net.java.dev.jna:jna:5.15.0")
    sharedRuntimeDeps("net.java.dev.jna:jna-platform:5.15.0")
    sharedRuntimeDeps("org.json:json:20240303")

    implementation(compose.desktop.currentOs)

    windowsBundle("org.jetbrains.compose.desktop:desktop-jvm-windows-x64:1.7.3")
    macosArm64Bundle("org.jetbrains.compose.desktop:desktop-jvm-macos-arm64:1.7.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

compose.desktop {
    application {
        mainClass = "com.cohere.transcribe.desktop.MainKt"
        jvmArgs += listOf("-Xmx4g", "-Dfile.encoding=UTF-8")

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg)
            packageName = "CohereTranscribe2"
            packageVersion = "1.2.0"
            description = "Cohere Transcribe 2.0 Desktop Real-time Speech Recognition and Bilingual Subtitles"
            vendor = "Cohere Transcribe Local"
            appResourcesRootDir.set(project.layout.projectDirectory.dir("appResources"))
            includeAllModules = true

            windows {
                menuGroup = "Cohere Transcribe 2.0"
                upgradeUuid = "7e41d91e-3d58-4a8e-9b56-08f5a3e6b201"
                shortcut = true
                console = false
            }

            macOS {
                bundleID = "com.cohere.transcribe.desktop"
                appCategory = "public.app-category.productivity"
                dockName = "Cohere Transcribe 2.0"
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSAudioCaptureUsageDescription</key>
                        <string>需要系統音訊錄製權限以擷取正在播放的影音與應用程式音訊，產生即時雙語翻譯字幕。</string>
                        <key>NSMicrophoneUsageDescription</key>
                        <string>需要麥克風權限以進行即時語音辨識與翻譯。</string>
                    """.trimIndent()
                }
            }
        }
    }
}

tasks.test {
    maxHeapSize = "4096m"
    testLogging {
        events("passed", "skipped", "failed", "standardOut", "standardError")
        showStandardStreams = true
    }
}

tasks.register<Jar>("packageWindowsFatJar") {
    group = "distribution"
    description = "Builds a portable Windows x64 fat JAR bundling Compose Skiko and ONNX Runtime Win64 natives."
    archiveBaseName.set("cohere-transcribe-desktop-win-x64")
    archiveClassifier.set("")
    archiveVersion.set("")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    isZip64 = true

    manifest {
        attributes(
            "Main-Class" to "com.cohere.transcribe.desktop.MainKt",
            "Implementation-Title" to "Cohere Transcribe 2.0 Desktop (Windows x64)",
            "Implementation-Version" to "1.2.0"
        )
    }

    dependsOn(tasks.named("classes"))
    from(sourceSets.main.get().output)
    from({
        windowsBundle.filter { it.name.endsWith(".jar") }.map { zipTree(it) }
    }) {
        exclude(
            "META-INF/*.SF",
            "META-INF/*.DSA",
            "META-INF/*.RSA",
            "META-INF/versions/*/module-info.class",
            "module-info.class",
            "ai/onnxruntime/native/linux-*/**",
            "ai/onnxruntime/native/osx-*/**",
            "com/sun/jna/linux-*/**",
            "com/sun/jna/darwin-*/**",
            "com/sun/jna/freebsd-*/**",
            "com/sun/jna/openbsd-*/**",
            "com/sun/jna/sunos-*/**",
            "com/sun/jna/aix-*/**"
        )
    }
}

tasks.register<Jar>("packageMacOsArm64FatJar") {
    group = "distribution"
    description = "Builds a portable macOS Apple Silicon (arm64) fat JAR bundling Compose Skiko and ONNX Runtime macOS arm64 natives."
    archiveBaseName.set("cohere-transcribe-desktop-macos-arm64")
    archiveClassifier.set("")
    archiveVersion.set("")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    isZip64 = true

    manifest {
        attributes(
            "Main-Class" to "com.cohere.transcribe.desktop.MainKt",
            "Implementation-Title" to "Cohere Transcribe 2.0 Desktop (macOS arm64)",
            "Implementation-Version" to "1.2.0"
        )
    }

    dependsOn(tasks.named("classes"))
    from(sourceSets.main.get().output)
    from({
        macosArm64Bundle.filter { it.name.endsWith(".jar") }.map { zipTree(it) }
    }) {
        exclude(
            "META-INF/*.SF",
            "META-INF/*.DSA",
            "META-INF/*.RSA",
            "META-INF/versions/*/module-info.class",
            "module-info.class",
            "ai/onnxruntime/native/linux-*/**",
            "ai/onnxruntime/native/win-*/**",
            "**/*.dSYM/**",
            "com/sun/jna/linux-*/**",
            "com/sun/jna/win32-*/**",
            "com/sun/jna/freebsd-*/**",
            "com/sun/jna/openbsd-*/**",
            "com/sun/jna/sunos-*/**",
            "com/sun/jna/aix-*/**"
        )
    }
}
