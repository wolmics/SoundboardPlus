package org.wolmics.soundboardplus

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.util.Util
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.gui.SoundboardScreen
import org.wolmics.soundboardplus.util.ToastRenderer
import java.awt.Color
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class YtDlpManager {

    private val isWindows = Util.getPlatform().name.contains("windows", ignoreCase = true)
    private val logger: Logger = LoggerFactory.getLogger("YtDlpManager")

    val ytDlpFile: File
        get() = File(SoundboardConfig.data.ytDlpPath).takeIf { it.exists() && it.isFile() && it.canExecute() }
            ?: File(SoundboardPlusClient.modDependencyDir, if (isWindows) "yt-dlp.exe" else "yt-dlp")

    private val isArm = System.getProperty("os.arch")?.lowercase()
        ?.let { it.contains("aarch64") || it.startsWith("arm") } ?: false

    private val ytDlpUrl = if (isWindows)
        "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe"
    else
        "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp"

    private val ytDlpNightlyUrl = if (isWindows)
        "https://github.com/yt-dlp/yt-dlp-nightly-builds/releases/latest/download/yt-dlp.exe"
    else
        "https://github.com/yt-dlp/yt-dlp-nightly-builds/releases/latest/download/yt-dlp"

    private val ffmpegDir = File(SoundboardPlusClient.modDependencyDir, "ffmpeg")

    val ffmpegFile: File
        get() = File(SoundboardConfig.data.ffmpegPath).takeIf { it.exists() && it.isFile() && it.canExecute() }
            ?: File(ffmpegDir, if (isWindows) "ffmpeg.exe" else "ffmpeg")

    private val ffmpegUrl = if (isWindows)
        "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-gpl-shared.zip"
    else
        "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-linux64-gpl-shared.tar.xz"

    private val denoDir = File(SoundboardPlusClient.modDependencyDir, "deno")

    val denoFile: File
        get() = File(SoundboardConfig.data.denoPath).takeIf { it.exists() && it.isFile() && it.canExecute() }
            ?: File(denoDir, if (isWindows) "deno.exe" else "deno")

    private val denoUrl = "https://github.com/denoland/deno/releases/latest/download/" +
            if (isWindows) {
                if (isArm) "deno-aarch64-pc-windows-msvc.zip" else "deno-x86_64-pc-windows-msvc.zip"
            } else {
                if (isArm) "deno-aarch64-unknown-linux-gnu.zip" else "deno-x86_64-unknown-linux-gnu.zip"
            }

    val logFile = File(SoundboardPlusClient.modDependencyDir, "yt-dlp.log")
    private val maxLogFileBytes = 5_000_000L // ~5MB, then start over

    private companion object {
        // How long a single YouTube search may take before it is killed.
        private const val SEARCH_TIMEOUT_SECONDS = 90L

        // FFmpeg has no comparable version, so it is refreshed once the binary is this old.
        private const val FFMPEG_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    }

    // ---------------------------
    // Install / uninstall / update / status
    // ---------------------------

    fun isYtDlpInstalled() = ytDlpFile.exists() && ytDlpFile.canExecute()
    fun isFfmpegInstalled() = ffmpegFile.exists() && ffmpegFile.canExecute()
    fun isDenoInstalled() = denoFile.exists() && denoFile.canExecute()

    fun ytDlpVersion(): String? = readVersion(ytDlpFile, "--version", Regex("""([\d.]+)"""))
    fun ffmpegVersion(): String? = readVersion(ffmpegFile, "-version", Regex("""ffmpeg version (\S+)"""))
    fun denoVersion(): String? = readVersion(denoFile, "--version", Regex("""deno (\d+\.\d+\.\d+)"""))

    fun ensureBinariesPresent(toast: ToastRenderer.ProgressToast? = null): Boolean {
        val ytDlpOk = isYtDlpInstalled() || installYtDlp(toast)
        val ffmpegOk = isFfmpegInstalled() || installFfmpeg(toast)
        if (!isDenoInstalled()) installDeno(toast)
        return ytDlpOk && ffmpegOk
    }

    fun installYtDlp(toast: ToastRenderer.ProgressToast? = null): Boolean {
        return try {
            toast?.updateMessage("Downloading yt-dlp...")
            downloadFile(ytDlpUrl, ytDlpFile)
            ytDlpFile.setExecutable(true, false)
            if (!isDenoInstalled()) installDeno(toast)
            return isYtDlpInstalled() && isDenoInstalled()
        } catch (t: Throwable) {
            failure(toast, "Could not install yt-dlp")
            t.printStackTrace()
            false
        }
    }

    fun installFfmpeg(toast: ToastRenderer.ProgressToast? = null): Boolean {
        return try {
            toast?.updateMessage("Downloading FFmpeg...")
            if (!ffmpegDir.exists()) ffmpegDir.mkdirs()

            val archiveFile = File(ffmpegDir, if (isWindows) "ffmpeg.zip" else "ffmpeg.tar.xz")
            downloadFile(ffmpegUrl, archiveFile)

            if (isWindows) extractZip(archiveFile, ffmpegDir) else extractTarXz(archiveFile, ffmpegDir)
            archiveFile.delete()

            ffmpegFile.setExecutable(true, false)
            return isFfmpegInstalled()
        } catch (t: Throwable) {
            failure(toast, "Could not install FFmpeg")
            t.printStackTrace()
            false
        }
    }

    fun installDeno(toast: ToastRenderer.ProgressToast? = null): Boolean {
        return try {
            toast?.updateMessage("Downloading Deno...")
            if (!denoDir.exists()) denoDir.mkdirs()

            val archiveFile = File(denoDir, "deno.zip")
            downloadFile(denoUrl, archiveFile)
            extractDeno(archiveFile, denoDir)
            archiveFile.delete()

            denoFile.setExecutable(true, false)
            return isDenoInstalled()
        } catch (t: Throwable) {
            failure(toast, "Could not install Deno")
            t.printStackTrace()
            false
        }
    }

    fun uninstallYtDlp(): Boolean {
        ytDlpFile.delete()
        if (SoundboardConfig.data.ytDlpPath.isNotBlank()) {
            SoundboardConfig.data.ytDlpPath = ""
            SoundboardConfig.save()
        }
        return !isYtDlpInstalled()
    }

    fun uninstallFfmpeg(): Boolean {
        ffmpegDir.deleteRecursively()
        if (SoundboardConfig.data.ffmpegPath.isNotBlank()) {
            SoundboardConfig.data.ffmpegPath = ""
            SoundboardConfig.save()
        }
        return !isFfmpegInstalled()
    }

    fun uninstallDeno(): Boolean {
        denoDir.deleteRecursively()
        if (SoundboardConfig.data.denoPath.isNotBlank()) {
            SoundboardConfig.data.denoPath = ""
            SoundboardConfig.save()
        }
        return !isDenoInstalled()
    }

    fun uninstallAll(): Boolean {
        val a = uninstallYtDlp()
        val b = uninstallFfmpeg()
        val c = uninstallDeno()
        return a && b && c
    }

    fun updateYtDlp(): Boolean {
        uninstallYtDlp()
        return installYtDlp()
    }

    fun updateFfmpeg(): Boolean {
        uninstallFfmpeg()
        return installFfmpeg()
    }

    fun updateDeno(): Boolean {
        uninstallDeno()
        return installDeno()
    }

    fun updateYtDlpNightly(): Boolean {
        return try {
            uninstallYtDlp()
            downloadFile(ytDlpNightlyUrl, ytDlpFile)
            ytDlpFile.setExecutable(true, false)
            true
        } catch (t: Throwable) {
            failure(null, "Could not install the yt-dlp nightly build")
            t.printStackTrace()
            false
        }
    }

    // ---------------------------
    // Automatic updates at launch
    // ---------------------------

    fun autoUpdateDependencies(): Boolean {
        // Logged before any early return: "no log line" must mean "the check never ran", not "the
        // check decided to do nothing".
        logger.info(
            "Dependency update check: yt-dlp={} (installed={}), FFmpeg={} (installed={}), Deno={} (installed={})",
            ytDlpFile.path, isYtDlpInstalled(),
            ffmpegFile.path, isFfmpegInstalled(),
            denoFile.path, isDenoInstalled()
        )

        if (!isYtDlpInstalled() && !isFfmpegInstalled() && !isDenoInstalled()) {
            logger.info("Dependency update check skipped: no dependency is installed yet")
            return false
        }

        var updateYtDlp = false
        var updateDeno = false
        var updateFfmpeg = false

        try {
            if (isYtDlpInstalled() && SoundboardConfig.data.ytDlpPath.isBlank()) {
                val latest = latestReleaseTag("yt-dlp/yt-dlp")
                val current = ytDlpVersion()
                updateYtDlp = latest != null && current != null && isNewer(latest, current)
                logger.info("yt-dlp update check: installed={} latest={} update={}", current, latest, updateYtDlp)
            } else if (isYtDlpInstalled()) {
                logger.info("yt-dlp update check skipped: custom path {}", SoundboardConfig.data.ytDlpPath)
            }

            if (isDenoInstalled() && SoundboardConfig.data.denoPath.isBlank()) {
                val latest = latestReleaseTag("denoland/deno")?.removePrefix("v")
                val current = denoVersion()
                updateDeno = latest != null && current != null && isNewer(latest, current)
                logger.info("Deno update check: installed={} latest={} update={}", current, latest, updateDeno)
            }

            // BtbN publishes rolling "latest" builds with no comparable version number, so FFmpeg is
            // refreshed by age instead.
            updateFfmpeg = isFfmpegInstalled() &&
                    SoundboardConfig.data.ffmpegPath.isBlank() &&
                    isOlderThan(ffmpegFile, FFMPEG_MAX_AGE_MS)
            if (isFfmpegInstalled() && SoundboardConfig.data.ffmpegPath.isBlank()) {
                logger.info("FFmpeg update check: age={}d update={}", (System.currentTimeMillis() - ffmpegFile.lastModified()) / 86_400_000L, updateFfmpeg)
            }
        } catch (t: Throwable) {
            logger.warn("Dependency update check failed", t)
            return false
        }

        val names = listOfNotNull(
            "yt-dlp".takeIf { updateYtDlp },
            "Deno".takeIf { updateDeno },
            "FFmpeg".takeIf { updateFfmpeg }
        )
        if (names.isEmpty()) return false

        val toast = ToastRenderer.showProgress("Updating ${names.joinToString(", ")}...", 0.05f)
        var changed = false

        if (updateYtDlp) {
            toast.updateMessage("Downloading yt-dlp...")
            toast.updateProgress(0.20f)
            if (installYtDlp(toast)) changed = true
        }
        if (updateDeno) {
            toast.updateMessage("Downloading Deno...")
            toast.updateProgress(0.55f)
            if (installDeno(toast)) changed = true
        }
        if (updateFfmpeg) {
            toast.updateMessage("Downloading FFmpeg...")
            toast.updateProgress(0.70f)
            if (installFfmpeg(toast)) changed = true
        }

        if (changed) {
            toast.updateProgress(1f)
            toast.updateMessage(
                Component.literal("Dependencies updated!")
                    .withStyle(ChatFormatting.BOLD)
                    .withColor(Color(0, 210, 0).rgb)
            )
            toast.completeAfter(2500L)
        } else {
            toast.updateMessage(Component.literal("Dependency update failed").withStyle(ChatFormatting.RED))
            toast.completeAfter(2500L)
        }
        return changed
    }

    private fun latestReleaseTag(repo: String): String? =
        latestTagFromRedirect(repo) ?: latestTagFromApi(repo)

    private fun latestTagFromRedirect(repo: String): String? {
        return try {
            val conn = (URI("https://github.com/$repo/releases/latest").toURL().openConnection() as HttpURLConnection).apply {
                // The tag is in the Location header, so the 302 itself is the answer.
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "SimpleSoundboard-Updater")
            }
            conn.connect()
            val code = conn.responseCode
            val location = conn.getHeaderField("Location")
            conn.disconnect()

            if (code !in 300..399 || location == null) return null
            val path = URI(location).path ?: return null
            if (!path.contains("/releases/tag/")) return null
            path.substringAfterLast("/releases/tag/").takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
            null
        }
    }

    // Fallback for networks that do not answer the redirect: the REST API.
    private fun latestTagFromApi(repo: String): String? {
        return try {
            val conn = (URI("https://api.github.com/repos/$repo/releases/latest").toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "SimpleSoundboard-Updater")
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            conn.connect()
            if (conn.responseCode != 200) {
                conn.disconnect()
                return null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        } catch (t: Throwable) {
            null
        }
    }

    /** Numeric segment-wise comparison; "2026.11.12" beats "2026.10.26". */
    private fun isNewer(latest: String, current: String): Boolean {
        val a = latest.split('.', '-', '+', '_').mapNotNull { it.toIntOrNull() }
        val b = current.split('.', '-', '+', '_').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun isOlderThan(file: File, maxAgeMs: Long) =
        System.currentTimeMillis() - file.lastModified() > maxAgeMs

    fun setFfmpegPath(path: String): Boolean {
        val file = validateExecutable(
            path,
            expectedName = "ffmpeg",
            versionArg = "-version",
            versionRegex = Regex("""ffmpeg version (\S+)""")
        ) ?: return false

        SoundboardConfig.data.ffmpegPath = file.path
        SoundboardConfig.save()
        return true
    }

    fun setYtDlpPath(path: String): Boolean {
        val file = validateExecutable(
            path,
            expectedName = "yt-dlp",
            versionArg = "--version",
            versionRegex = Regex("""([\d.]+)""")
        ) ?: return false

        SoundboardConfig.data.ytDlpPath = file.path
        SoundboardConfig.save()

        return true
    }

    fun setDenoPath(path: String): Boolean {
        val file = validateExecutable(
            path,
            expectedName = "deno",
            versionArg = "--version",
            versionRegex = Regex("""deno (\d+\.\d+\.\d+)""")
        ) ?: return false

        SoundboardConfig.data.denoPath = file.path
        SoundboardConfig.save()

        return true
    }


    // ---------------------------
    // YouTube search
    // ---------------------------

    data class SearchResult(
        val videoId: String,
        val title: String,
        val durationSeconds: Int,
        val channel: String,
    ) {
        val url: String get() = "https://www.youtube.com/watch?v=$videoId"
    }

    fun searchYouTube(query: String, limit: Int = 10): List<SearchResult>? {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()

        if (!isYtDlpInstalled()) {
            val toast = ToastRenderer.showProgress("Downloading yt-dlp...")
            val installed = installYtDlp(toast)
            toast.completeAfter(800L)
            if (!installed) return null
        }

        logFile.parentFile?.mkdirs()

        val args = listOf(
            ytDlpFile.absolutePath,
            "--no-warnings",
            "--flat-playlist",
            "--dump-single-json",
            "ytsearch$limit:$term"
        )

        return try {
            // Errors land in the same log the downloads use, so a failed search leaves a trace.
            val builder = ProcessBuilder(args)
                .redirectError(ProcessBuilder.Redirect.appendTo(logFile))
            applyDenoPath(builder)

            val (exitCode, json) = runWithTimeout(builder, SEARCH_TIMEOUT_SECONDS) ?: run {
                logger.warn("yt-dlp search timed out after {}s", SEARCH_TIMEOUT_SECONDS)
                return null
            }
            if (exitCode != 0) return null

            parseSearchResults(json)
        } catch (t: Throwable) {
            t.printStackTrace()
            null
        }
    }

    private fun parseSearchResults(json: String): List<SearchResult> {
        val entries = try {
            JsonParser.parseString(json).asJsonObject.getAsJsonArray("entries")
        } catch (t: Throwable) {
            null
        } ?: return emptyList()

        return entries.mapNotNull { element ->
            val entry = element.asJsonObject
            val id = entry.stringOrNull("id") ?: return@mapNotNull null
            val title = entry.stringOrNull("title") ?: return@mapNotNull null
            val duration = entry.get("duration")?.takeUnless { it.isJsonNull }?.asInt ?: 0
            val channel = entry.stringOrNull("channel") ?: entry.stringOrNull("uploader") ?: ""

            SearchResult(id, title, duration, channel)
        }
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        get(key)?.takeUnless { it.isJsonNull }?.asString

    // Download into sound dir

    fun downloadUrlIntoSoundDir(url: String, category: String?): Pair<Boolean, String> {
        if (url.isBlank()) return Pair(false, "No URL entered")
        val toast = ToastRenderer.showProgress("Preparing Download...")

        if (!ensureBinariesPresent(toast)) {
            return failure(toast, "Download needs yt-dlp and FFmpeg")
        }

        return try {
            val proc = startDownloadProcess(url, category)
            streamProcessOutput(proc, toast)
            awaitProcess(proc, toast)
        } catch (t: Throwable) {
            t.printStackTrace()
            failure(toast, "Exception: ${t.message}")
        }
    }

    private fun startDownloadProcess(url: String, category: String?): Process {
        val soundDir = SoundboardPlusClient.soundDir.also { if (!it.exists()) it.mkdirs() }

        val outputPattern = if (category == null)
            File(soundDir, "%(title)s.%(ext)s").absolutePath
        else
            File(soundDir, "/$category/%(title)s.%(ext)s").absolutePath

        val args = listOf(
            ytDlpFile.absolutePath,
            "--ffmpeg-location", ffmpegFile.absolutePath,
            "-x", "--audio-format", "mp3",
            "-o", outputPattern,
            url
        )

        val builder = ProcessBuilder(args)
            .directory(soundDir)
            .redirectErrorStream(true)

        applyDenoPath(builder)

        return builder.start()
    }

    private fun applyDenoPath(builder: ProcessBuilder) {
        if (!isDenoInstalled()) return
        // denoFile resolves the custom path first, so its folder is the one yt-dlp has to see.
        val denoParent = denoFile.parentFile?.absolutePath ?: return
        val env = builder.environment()
        env["PATH"] = denoParent + File.pathSeparator + (env["PATH"] ?: "")
    }

    private fun streamProcessOutput(proc: Process, toast: ToastRenderer.ProgressToast) {
        toast.updateMessage("Downloading...")
        toast.updateProgress(0.20f)

        logFile.parentFile?.mkdirs()
        if (logFile.exists() && logFile.length() > maxLogFileBytes) logFile.delete()

        BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
            FileWriter(logFile, true).buffered().use { log ->
                log.appendLine("----- ${LocalDateTime.now()} -----")
                reader.forEachLine { line ->
                    log.appendLine(line)
                    when {
                        line.startsWith("[download]") -> handleDownloadLine(line, toast)
                        line.startsWith("[ExtractAudio]") -> toast.updateMessage("Converting to mp3...")
                    }
                    logger.debug(line)
                }
            }
        }
    }

    private fun handleDownloadLine(line: String, toast: ToastRenderer.ProgressToast) {
        val percent = Regex("""([\d.]+)%""")
            .find(line)
            ?.groupValues?.get(1)
            ?.toFloatOrNull()
            ?.div(100f)
            ?: return

        // first 20% is reserved for the "preparing" phase
        if (percent > 0.20f) toast.updateProgress(percent)
    }

    private fun awaitProcess(proc: Process, toast: ToastRenderer.ProgressToast): Pair<Boolean, String> {
        val finished = proc.waitFor(3, TimeUnit.MINUTES)

        if (!finished) {
            proc.destroyForcibly()
            return failure(toast, "Download timed out")
        }

        return if (proc.exitValue() == 0) {
            toast.updateMessage(
                Component.literal("Download Complete!")
                    .withStyle(ChatFormatting.BOLD)
                    .withColor(Color(0, 210, 0).rgb)
            )
            toast.completeAfter(2000L)
            Minecraft.getInstance().execute {
                val screen = Minecraft.getInstance().gui.screen()
                if (screen is SoundboardScreen) screen.scanSounds()
            }

            Pair(true, "Download complete")
        } else {
            failure(toast, "Download failed (yt-dlp exit code ${proc.exitValue()})")
        }
    }

    // Shared helpers

    private fun downloadFile(urlStr: String, destination: File) {
        val conn = (URI(urlStr).toURL().openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "SimpleSoundboard-Downloader")
        }

        conn.connect()
        val code = conn.responseCode
        if (code >= 400) {
            conn.disconnect()
            throw RuntimeException("Failed to download from $urlStr: HTTP $code")
        }

        BufferedInputStream(conn.inputStream).use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        }

        conn.disconnect()
    }

    private fun extractDeno(zipFile: File, destinationDir: File) {
        val binaryName = if (isWindows) "deno.exe" else "deno"

        java.util.zip.ZipFile(zipFile).use { zip ->
            val entry = zip.entries().asSequence().firstOrNull {
                !it.isDirectory && it.name.substringAfterLast('/') == binaryName
            } ?: throw RuntimeException("$binaryName not found in archive")

            zip.getInputStream(entry).use { input ->
                File(destinationDir, binaryName).outputStream().use { output -> input.copyTo(output) }
            }
        }
    }

    private fun extractZip(zipFile: File, destinationDir: File) {
        java.util.zip.ZipFile(zipFile).use { zip ->
            zip.entries().asSequence().forEach { entry ->
                val name = entry.name
                if (!entry.isDirectory && (name.contains("/bin/") || name.startsWith("bin/"))) {
                    val fileName = name.substringAfterLast('/')
                    zip.getInputStream(entry).use { input ->
                        File(destinationDir, fileName).outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
        }
    }

    private fun extractTarXz(archiveFile: File, destinationDir: File) {
        val listProc = ProcessBuilder("tar", "-tJf", archiveFile.absolutePath).start()
        val rootDir = BufferedReader(InputStreamReader(listProc.inputStream)).readLine()?.substringBefore('/') ?: ""
        listProc.waitFor()

        if (rootDir.isNotEmpty()) {
            ProcessBuilder(
                "tar", "-xJf", archiveFile.absolutePath,
                "--strip-components=2",
                "-C", destinationDir.absolutePath,
                "$rootDir/bin"
            ).start().waitFor(2, TimeUnit.MINUTES)
        }
    }

    private fun runWithTimeout(builder: ProcessBuilder, timeoutSeconds: Long): Pair<Int, String>? {
        val proc = builder.start()
        val output = AtomicReference("")
        val drain = Thread({
            try {
                output.set(proc.inputStream.bufferedReader().readText())
            } catch (_: IOException) {
                // stream closed because the process was killed
            }
        }, "SoundboardPlus-ProcessOutput").apply { isDaemon = true; start() }

        if (!proc.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            proc.descendants().forEach { it.destroyForcibly() } // e.g. ffmpeg spawned by yt-dlp
            proc.destroyForcibly()
            return null
        }
        drain.join(2_000) // process is gone; give the reader a moment to hit EOF
        return proc.exitValue() to output.get()
    }

    private fun readVersion(binary: File, versionArg: String, regex: Regex): String? {
        if (!binary.exists() || !binary.canExecute()) return null
        return try {
            val builder = ProcessBuilder(binary.absolutePath, versionArg).redirectErrorStream(true)
            val (_, output) = runWithTimeout(builder, 10) ?: return null
            regex.find(output)?.groupValues?.get(1)
        } catch (t: Throwable) {
            null
        }
    }

    private fun validateExecutable(path: String, expectedName: String, versionArg: String, versionRegex: Regex): File? {
        val file = File(path)

        if (!file.exists()) return null
        if (file.nameWithoutExtension != expectedName) return null
        if (!file.canExecute()) return null
        readVersion(file, versionArg, versionRegex) ?: return null

        return file
    }

    private fun failure(toast: ToastRenderer.ProgressToast?, msg: String): Pair<Boolean, String> {
        toast?.updateMessage(Component.literal(msg).withStyle(ChatFormatting.RED))
        toast?.completeAfter(2000L)
        return Pair(false, msg)
    }
}