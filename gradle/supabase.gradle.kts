import java.net.HttpURLConnection
import java.net.URI
import java.util.Properties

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

        val maxSingleBytes = 45L * 1024L * 1024L
        val chunkSizeBytes = 40L * 1024L * 1024L
        val appFolder = "rethink-app"
        val apkName = apkFile.name
        val totalSize = apkFile.length()

        fun uploadStream(remotePath: String, contentType: String, contentLength: Long, writeBody: (java.io.OutputStream) -> Unit) {
            val uploadEndpoint = "$supabaseUrl/storage/v1/object/$bucketName/$remotePath"
            val conn = URI.create(uploadEndpoint).toURL().openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 30000
                conn.readTimeout = 120000
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Authorization", "Bearer $serviceRoleKey")
                conn.setRequestProperty("apikey", serviceRoleKey)
                conn.setRequestProperty("Content-Type", contentType)
                conn.setRequestProperty("x-upsert", "true")
                conn.setFixedLengthStreamingMode(contentLength)

                conn.outputStream.use { outs ->
                    writeBody(outs)
                    outs.flush()
                }

                val statusCode = conn.responseCode
                val responseStream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
                val responseBody = responseStream?.bufferedReader()?.use { it.readText() } ?: ""

                if (statusCode !in listOf(200, 201)) {
                    throw GradleException("Failed to upload $remotePath to Supabase: HTTP $statusCode - $responseBody")
                }
            } finally {
                conn.disconnect()
            }
        }

        // Clean up stale single/chunked files in folder before uploading
        val listEndpoint = "$supabaseUrl/storage/v1/object/list/$bucketName"
        val listConn = URI.create(listEndpoint).toURL().openConnection() as HttpURLConnection
        val existingNames = mutableListOf<String>()
        try {
            listConn.connectTimeout = 30000
            listConn.readTimeout = 30000
            listConn.requestMethod = "POST"
            listConn.doOutput = true
            listConn.setRequestProperty("Authorization", "Bearer $serviceRoleKey")
            listConn.setRequestProperty("apikey", serviceRoleKey)
            listConn.setRequestProperty("Content-Type", "application/json")
            val payload = """{"prefix":"$appFolder/","limit":100,"offset":0}""".toByteArray(Charsets.UTF_8)
            listConn.setFixedLengthStreamingMode(payload.size)
            listConn.outputStream.use { it.write(payload) }

            if (listConn.responseCode in 200..299) {
                val body = listConn.inputStream.bufferedReader().use { it.readText() }
                val regex = Regex(""""name"\s*:\s*"([^"]+)"""")
                for (m in regex.findAll(body)) {
                    val name = m.groupValues[1]
                    if (name.isNotEmpty() && !name.endsWith("/")) {
                        existingNames.add(name)
                    }
                }
            }
        } finally {
            listConn.disconnect()
        }

        for (fileName in existingNames) {
            val delEndpoint = "$supabaseUrl/storage/v1/object/$bucketName/$appFolder/$fileName"
            val delConn = URI.create(delEndpoint).toURL().openConnection() as HttpURLConnection
            try {
                delConn.connectTimeout = 30000
                delConn.readTimeout = 30000
                delConn.requestMethod = "DELETE"
                delConn.setRequestProperty("Authorization", "Bearer $serviceRoleKey")
                delConn.setRequestProperty("apikey", serviceRoleKey)
                delConn.responseCode
            } finally {
                delConn.disconnect()
            }
        }

        if (totalSize <= maxSingleBytes) {
            val remotePath = "$appFolder/$apkName"
            println("Uploading $apkName ($totalSize bytes) to Supabase bucket '$bucketName'...")
            uploadStream(remotePath, "application/vnd.android.package-archive", totalSize) { outs ->
                apkFile.inputStream().use { ins ->
                    val buffer = ByteArray(16384)
                    while (true) {
                        val read = ins.read(buffer)
                        if (read == -1) break
                        outs.write(buffer, 0, read)
                    }
                }
            }
            println("Successfully uploaded $apkName to Supabase storage path '$remotePath'")
        } else {
            val totalParts = ((totalSize + chunkSizeBytes - 1L) / chunkSizeBytes).toInt()
            println("Uploading $apkName ($totalSize bytes) in $totalParts chunks to Supabase bucket '$bucketName'...")
            val partNames = mutableListOf<String>()
            apkFile.inputStream().use { ins ->
                val buffer = ByteArray(16384)
                for (partIdx in 0 until totalParts) {
                    val remaining = totalSize - (partIdx * chunkSizeBytes)
                    val thisChunkSize = minOf(chunkSizeBytes, remaining)
                    val partName = "$apkName.part$partIdx"
                    val remotePartPath = "$appFolder/$partName"
                    println("  Uploading chunk ${partIdx + 1}/$totalParts: $partName ($thisChunkSize bytes)...")
                    uploadStream(remotePartPath, "application/octet-stream", thisChunkSize) { outs ->
                        var written = 0L
                        while (written < thisChunkSize) {
                            val toRead = minOf(buffer.size.toLong(), thisChunkSize - written).toInt()
                            val read = ins.read(buffer, 0, toRead)
                            if (read == -1) break
                            outs.write(buffer, 0, read)
                            written += read
                        }
                    }
                    partNames.add(partName)
                }
            }
            val partsJson = partNames.joinToString(",") { "\"$it\"" }
            val manifestJson = """{"fileName":"$apkName","totalSize":$totalSize,"chunkSize":$chunkSizeBytes,"parts":[$partsJson]}"""
            val manifestBytes = manifestJson.toByteArray(Charsets.UTF_8)
            val manifestPath = "$appFolder/$apkName.manifest.json"
            uploadStream(manifestPath, "application/json", manifestBytes.size.toLong()) { outs ->
                outs.write(manifestBytes)
            }
            println("Successfully uploaded $apkName ($totalParts chunks + manifest) to Supabase '$appFolder/'")
        }
    }
}
