import java.net.HttpURLConnection
import java.net.URI
import java.util.Properties

// Top-level build file where you can add configuration options common to all sub-projects/modules.

buildscript {
    repositories {
        google()
        // https://jfrog.com/blog/into-the-sunset-bintray-jcenter-gocenter-and-chartcenter/
        // jcenter() is no longer getting updates, instead using mavenCentral
        mavenCentral()
    }
    dependencies {
        // add firebase plugins - will be conditionally applied in app/build.gradle
        val taskNames = gradle.startParameter.taskNames.joinToString(",").lowercase()
        val playBuild = taskNames.contains("play")
        val fdroidBuild = taskNames.contains("fdroid")

        // check for fdroidserver value is set in system env
        val fdroidBuildServer = System.getenv("fdroidserver")
        val isFdroidBuildServer = !fdroidBuildServer.isNullOrEmpty() && fdroidBuildServer != "null"
        val deGoogled = !playBuild || fdroidBuild || isFdroidBuildServer

        println("app-task names: '$taskNames'")
        println("app; deGoogled? $deGoogled (playBuild: $playBuild, fdroidBuild: $fdroidBuild, fdroidBuildServer: $isFdroidBuildServer)")

        if (!deGoogled) {
            classpath(libs.googleGmsGoogleServices)
            classpath(libs.googleFirebaseFirebaseCrashlyticsGradle)
        }
    }
}

plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidTest) apply false
    alias(libs.plugins.kotlinCompose) apply false
    alias(libs.plugins.ksp) apply false
}

allprojects {
    repositories {
        val firestackRepo = project.findProperty("firestackRepo")?.toString() ?: "github"

        when (firestackRepo) {
            "jitpack" -> {
                // jitpack.io/#celzero/firestack
                maven { url = uri("https://jitpack.io") }
            }
            "github" -> {
                // maven.pkg.github.com/celzero/firestack
                maven {
                    name = "GitHubPackages"
                    url = uri("https://maven.pkg.github.com/celzero/firestack")
                    credentials {
                        username =
                            project.findProperty("gpr.user")?.toString() ?: System.getenv("USERNAME_GITHUB")
                        password =
                            project.findProperty("gpr.key")?.toString() ?: System.getenv("TOKEN_GITHUB")
                    }
                }
            }
            else -> {
                // ossrh: https://central.sonatype.com/artifact/com.celzero/firestack/
                // no-op; mavenCentral is already included
            }
        }
    }
}

tasks.register<Delete>("clean") {
    delete(layout.buildDirectory)
}

tasks.register("uploadToSupabase") {
    group = "publishing"
    description = "Uploads fdroidFull universal debug APK to Supabase Storage. Run after :app:assembleFdroidFullDebug."

    val localPropsFile = layout.projectDirectory.file("local.properties").asFile
    val apkFile = layout.projectDirectory.file("app/build/outputs/apk/fdroidFull/debug/app-fdroid-full-universal-debug.apk").asFile

    doLast {
        val localProps = Properties()
        if (localPropsFile.exists()) {
            localPropsFile.inputStream().use { localProps.load(it) }
        }

        val supabaseUrl = (localProps.getProperty("supabase.url") ?: System.getenv("SUPABASE_URL"))
            ?.trim()?.trimEnd('/')
        val serviceRoleKey = (localProps.getProperty("supabase.serviceRoleKey") ?: System.getenv("SUPABASE_SERVICE_ROLE_KEY"))
            ?.trim()
        val bucketName = (localProps.getProperty("supabase.bucketName") ?: System.getenv("SUPABASE_BUCKET_NAME") ?: "apks")
            .trim()

        if (supabaseUrl.isNullOrEmpty() || serviceRoleKey.isNullOrEmpty()) {
            throw GradleException(
                "Supabase credentials not found in local.properties or environment variables.\n" +
                    "Please add the following to local.properties:\n" +
                    "  supabase.url=https://<your-project-ref>.supabase.co\n" +
                    "  supabase.serviceRoleKey=<your-supabase-service-role-key>\n" +
                    "  supabase.bucketName=apks (optional, defaults to 'apks')"
            )
        }

        if (!apkFile.exists()) {
            throw GradleException("APK not found at ${apkFile.absolutePath}. Run ':app:assembleFdroidFullDebug' first.")
        }

        val apkName = apkFile.name
        val remotePath = "rethink-app/$apkName"
        val uploadEndpoint = "$supabaseUrl/storage/v1/object/$bucketName/$remotePath"

        println("Uploading $apkName (${apkFile.length()} bytes) to Supabase bucket '$bucketName'...")

        val conn = URI.create(uploadEndpoint).toURL().openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 30000
            conn.readTimeout = 60000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $serviceRoleKey")
            conn.setRequestProperty("apikey", serviceRoleKey)
            conn.setRequestProperty("Content-Type", "application/vnd.android.package-archive")
            conn.setRequestProperty("x-upsert", "true")
            conn.setFixedLengthStreamingMode(apkFile.length())

            apkFile.inputStream().use { ins ->
                conn.outputStream.use { outs ->
                    val buffer = ByteArray(16384)
                    while (true) {
                        val read = ins.read(buffer)
                        if (read == -1) break
                        outs.write(buffer, 0, read)
                    }
                    outs.flush()
                }
            }

            val statusCode = conn.responseCode
            val responseStream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
            val responseBody = responseStream?.bufferedReader()?.use { it.readText() } ?: ""

            if (statusCode in listOf(200, 201)) {
                println("Successfully uploaded $apkName to Supabase storage path '$remotePath'")
            } else {
                throw GradleException("Failed to upload $apkName to Supabase: HTTP $statusCode - $responseBody")
            }
        } finally {
            conn.disconnect()
        }
    }
}
