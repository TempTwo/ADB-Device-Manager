package com.xu.adbpad.core

import java.io.IOException

data class StorageRow(
    val fs: String,
    val size: String,
    val used: String,
    val free: String,
    val pct: String,
    val mount: String,
)

data class DeviceInfo(
    val props: Map<String, String> = emptyMap(),
    val battery: Map<String, String> = emptyMap(),
    val memTotalKb: Long = 0,
    val memAvailKb: Long = 0,
    val storage: List<StorageRow> = emptyList(),
    val screenSize: String = "",
    val density: String = "",
    val ip: String = "",
    val uptime: String = "",
    val kernel: String = "",
    val cpuCores: Int = 0,
) {
    val model: String get() = props["ro.product.model"] ?: props["ro.product.vendor.model"] ?: ""
    val brand: String get() = props["ro.product.brand"] ?: props["ro.product.vendor.brand"] ?: ""
    val device: String get() = props["ro.product.device"] ?: props["ro.product.vendor.device"] ?: ""
    val androidVersion: String get() = props["ro.build.version.release"] ?: ""
    val sdk: String get() = props["ro.build.version.sdk"] ?: ""
    val patch: String get() = props["ro.build.version.security_patch"] ?: ""
    val fingerprint: String get() = props["ro.build.fingerprint"] ?: ""
    val abi: String get() = props["ro.product.cpu.abi"] ?: ""
    val serial: String get() = props["ro.serialno"] ?: ""
    val board: String get() = props["ro.board.platform"] ?: props["ro.hardware"] ?: ""
}

data class AppPerm(val name: String, val granted: Boolean)

data class AppInfo(
    val pkg: String,
    val versionName: String = "",
    val versionCode: String = "",
    val isSystem: Boolean = false,
    val enabled: Boolean = true,
    val suspended: Boolean = false,
    val codePath: String = "",
    val firstInstall: String = "",
    val lastUpdate: String = "",
    val perms: List<AppPerm> = emptyList(),
)

data class FileRow(
    val name: String,
    val isDir: Boolean,
    val isLink: Boolean,
    val size: Long,
    val sizeText: String,
    val mtime: String,
    val perms: String,
)

/** 一次性采集设备信息(单次 shell,减少往返)。 */
object Collectors {

    fun fetchDeviceInfo(): DeviceInfo {
        val script = listOf(
            "__PAD_PROPS__" to "getprop",
            "__PAD_BATT__" to "dumpsys battery",
            "__PAD_MEM__" to "cat /proc/meminfo",
            "__PAD_DF__" to "df -h",
            "__PAD_WM__" to "wm size; wm density",
            "__PAD_IP__" to "ip -4 addr show",
            "__PAD_UP__" to "cat /proc/uptime",
            "__PAD_UNAME__" to "cat /proc/version",
            "__PAD_NPROC__" to "nproc 2>/dev/null || grep -c ^processor /proc/cpuinfo",
        ).joinToString("; ") { "echo ${it.first}; ${it.second}" }
        val out = AdbManager.shell(script, 40000)
        return parseDeviceInfo(out)
    }

    fun parseDeviceInfo(out: String): DeviceInfo {
        fun section(marker: String, nextMarkers: List<String>): String {
            val start = out.indexOf(marker)
            if (start < 0) return ""
            val from = start + marker.length
            var end = out.length
            for (m in nextMarkers) {
                val idx = out.indexOf(m, from)
                if (idx in from until end) end = idx
            }
            return out.substring(from, end)
        }

        val markers = listOf(
            "__PAD_PROPS__", "__PAD_BATT__", "__PAD_MEM__", "__PAD_DF__", "__PAD_WM__",
            "__PAD_IP__", "__PAD_UP__", "__PAD_UNAME__", "__PAD_NPROC__",
        )
        fun sec(i: Int): String {
            val m = markers[i]
            val next = markers.drop(i + 1)
            return section(m, next)
        }

        // getprop
        val props = HashMap<String, String>()
        Regex("\\[(.*?)\\]:\\s*\\[(.*?)\\]").findAll(sec(0)).forEach {
            props[it.groupValues[1]] = it.groupValues[2]
        }

        // battery
        val battery = HashMap<String, String>()
        sec(1).lines().forEach { line ->
            val t = line.trim()
            val idx = t.indexOf(": ")
            if (idx in 1..40) {
                battery[t.substring(0, idx).trim()] = t.substring(idx + 2).trim()
            }
        }

        // meminfo
        var memTotal = 0L
        var memAvail = 0L
        sec(2).lines().forEach { line ->
            when {
                line.startsWith("MemTotal:") -> memTotal = line.substringAfter(':').trim().removeSuffix(" kB").trim().toLongOrNull() ?: 0L
                line.startsWith("MemAvailable:") -> memAvail = line.substringAfter(':').trim().removeSuffix(" kB").trim().toLongOrNull() ?: 0L
            }
        }

        // df -h(新系统 6 列带挂载点与百分比;Android 6 以前 toolbox 仅 5 列,挂载点即首列)
        val storage = ArrayList<StorageRow>()
        val sizeLike = Regex("^\\d+(\\.\\d+)?[KMGTP]?$")
        val pctLike = Regex("^\\d+(\\.\\d+)?%$")
        sec(3).lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isBlank() || line.startsWith("Filesystem")) return@forEach
            if (line.contains("No such") || line.contains("Permission denied") || line.startsWith("df:")) return@forEach
            val tokens = line.split(Regex("\\s+"))
            val pctIdx = tokens.indexOfFirst { pctLike.matches(it) }
            if (pctIdx == 4 && tokens.size >= 6 && sizeLike.matches(tokens[1])) {
                storage.add(
                    StorageRow(
                        fs = tokens[0], size = tokens[1], used = tokens[2],
                        free = tokens[3], pct = tokens[4], mount = tokens.drop(5).joinToString(" "),
                    ),
                )
            } else if (pctIdx < 0 && tokens.size >= 5 && sizeLike.matches(tokens[1])) {
                // 老版 toolbox:fs/mount, size, used, free, blksize
                storage.add(
                    StorageRow(
                        fs = tokens[0], size = tokens[1], used = tokens[2],
                        free = tokens[3], pct = "", mount = tokens[0],
                    ),
                )
            }
        }

        // wm
        var screenSize = ""
        var density = ""
        sec(4).lines().forEach { line ->
            val t = line.trim()
            if (t.startsWith("Override size:")) screenSize = t.substringAfter(": ").trim()
            else if (screenSize.isEmpty() && t.startsWith("Physical size:")) screenSize = t.substringAfter(": ").trim()
            if (t.startsWith("Override density:")) density = t.substringAfter(": ").trim()
            else if (density.isEmpty() && t.startsWith("Physical density:")) density = t.substringAfter(": ").trim()
        }

        // ip
        var ip = ""
        val inetRegex = Regex("inet\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)")
        val global = Regex("inet\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+).*scope global").find(sec(5))
        ip = global?.groupValues?.get(1)
            ?: inetRegex.find(sec(5))?.groupValues?.get(1)
            ?: ""
        if (ip == "127.0.0.1") ip = ""

        // uptime
        val upSec = sec(6).trim().substringBefore(' ').toDoubleOrNull() ?: 0.0
        val d = (upSec / 86400).toLong()
        val h = ((upSec % 86400) / 3600).toLong()
        val m = ((upSec % 3600) / 60).toLong()
        val uptime = if (d > 0) "${d}天 ${h}小时 ${m}分" else "${h}小时 ${m}分"

        // /proc/version:"Linux version 3.10.x ... "
        val kernel = Regex("Linux version (\\S+)").find(sec(7))?.groupValues?.get(1)
            ?: sec(7).trim().lines().firstOrNull()?.trim() ?: ""
        val cores = sec(8).trim().toIntOrNull() ?: 0

        return DeviceInfo(
            props = props, battery = battery, memTotalKb = memTotal, memAvailKb = memAvail,
            storage = storage, screenSize = screenSize, density = density, ip = ip,
            uptime = uptime, kernel = kernel, cpuCores = cores,
        )
    }

    fun batteryStatusText(status: String?): String = when (status?.trim()?.toIntOrNull()) {
        2 -> "充电中"
        3 -> "放电中"
        4 -> "未充电"
        5 -> "已充满"
        1 -> "未知"
        null -> "未知"
        else -> status
    }
}

/** 应用列表采集(解析 dumpsys package)。 */
object AppCollector {

    private val permRegex = Regex("^\\s+([A-Za-z][\\w.]*): granted=(true|false)")

    fun fetchAll(): List<AppInfo> {
        val text = AdbManager.shell("dumpsys package", 120000)
        val list = parseDumpsys(text)
        if (list.isEmpty()) {
            throw IOException("未从设备解析到应用列表,该系统版本的输出格式可能不受支持")
        }
        return list
    }

    fun fetchOne(pkg: String): AppInfo? {
        val text = AdbManager.shell("dumpsys package $pkg", 60000)
        return parseDumpsys(text).firstOrNull { it.pkg == pkg }
    }

    fun parseDumpsys(text: String): List<AppInfo> {
        val list = ArrayList<AppInfo>()
        var cur: Builder? = null
        var permMode = false
        fun flush() {
            cur?.let { list.add(it.build()) }
            cur = null
        }
        for (raw in text.lines()) {
            val line = raw.replace("\r", "")
            val t = line.trim()
            if (t.startsWith("Package [")) {
                flush()
                val m = Regex("Package \\[([^,\\]]+)").find(t)
                val pkg = m?.groupValues?.get(1)?.trim() ?: continue
                cur = Builder(pkg, t)
                permMode = false
                continue
            }
            val b = cur ?: continue
            when {
                t.startsWith("codePath=") -> b.codePath = t.substringAfter('=')
                t.startsWith("versionName=") -> b.versionName = t.substringAfter('=')
                t.startsWith("versionCode=") -> b.versionCode = t.substringAfter('=').substringBefore(' ').substringBefore("minSdk").trim()
                t.startsWith("firstInstallTime=") -> b.firstInstall = t.substringAfter('=')
                t.startsWith("lastUpdateTime=") -> b.lastUpdate = t.substringAfter('=')
                t.startsWith("flags=[") || t.startsWith("pkgFlags=[") || t.startsWith("pkgPrivateFlags=[") -> {
                    if (t.contains("SYSTEM")) b.isSystem = true
                }
                t.startsWith("User 0:") -> {
                    Regex("enabled=(\\d+)").find(t)?.let { b.enabledState = it.groupValues[1].toInt() }
                    b.suspended = t.contains("suspended=true")
                }
            }
            var matched = false
            permRegex.find(line)?.let {
                b.perms.add(AppPerm(it.groupValues[1], it.groupValues[2] == "true"))
                matched = true
            }
            if (!matched) {
                when {
                    // Android 6 及以前:grantedPermissions: 下是纯权限名列表
                    t == "grantedPermissions:" || t == "install permissions:" || t == "runtime permissions:" ->
                        permMode = true
                    permMode && Regex("^[A-Za-z][A-Za-z0-9_.]*$").matches(t) ->
                        b.perms.add(AppPerm(t, true))
                    t.contains("=") || t.contains(": ") ->
                        permMode = false
                }
            }
        }
        flush()
        return list
    }

    private class Builder(val pkg: String, header: String) {
        var versionName = ""
        var versionCode = ""
        var isSystem = false
        var enabledState = 0
        var suspended = false
        var codePath = ""
        var firstInstall = ""
        var lastUpdate = ""
        val perms = ArrayList<AppPerm>()

        init {
            val f = Regex("flags=\\[([^\\]]*)").findAll(header)
            for (m in f) {
                if (m.groupValues[1].split(Regex("[\\s,]+")).any { it == "SYSTEM" }) isSystem = true
            }
        }

        fun build() = AppInfo(
            pkg = pkg, versionName = versionName, versionCode = versionCode,
            isSystem = isSystem, enabled = enabledState == 0 || enabledState == 1,
            suspended = suspended, codePath = codePath, firstInstall = firstInstall,
            lastUpdate = lastUpdate, perms = perms,
        )
    }
}

/** 文件列表采集(ls -lA 解析,适配 toybox 输出)。 */
object FileCollector {

    fun list(dir: String): List<FileRow> {
        val out = AdbManager.shell("ls -la ${AdbManager.quote(dir)} 2>&1", 25000)
        val rows = ArrayList<FileRow>()
        for (line in out.lines()) {
            val t = line.trim()
            if (t.isBlank() || t.startsWith("total ") || t.endsWith(":")) continue
            if (t.contains("No such file") || t.contains("Permission denied") ||
                t.contains("Unknown option") || t.contains("Aborting")
            ) {
                if (rows.isEmpty()) throw IOException(t)
                continue
            }
            val tokens = t.split(Regex("\\s+"))
            if (tokens.size < 6) continue
            val perms = tokens[0]
            if (perms.length < 10) continue
            val isDir = perms.startsWith("d")
            val isLink = perms.startsWith("l")
            // 通过 ISO 日期列定位,兼容 toybox(新)与 toolbox(老)两种列布局
            var dateIdx = -1
            for (i in 1 until tokens.size) {
                if (Regex("\\d{4}-\\d{2}-\\d{2}").matches(tokens[i])) {
                    dateIdx = i
                    break
                }
            }
            var size = 0L
            var mtime = ""
            var nameStart = -1
            if (dateIdx >= 2 && dateIdx + 1 < tokens.size) {
                size = tokens[dateIdx - 1].toLongOrNull() ?: 0L
                mtime = tokens[dateIdx] + " " + tokens[dateIdx + 1]
                nameStart = dateIdx + 2
            } else if (tokens.size >= 9) {
                size = tokens[4].toLongOrNull() ?: 0L
                mtime = tokens[5] + " " + tokens[6] + " " + tokens[7]
                nameStart = 8
            }
            if (nameStart < 0 || nameStart >= tokens.size) continue
            var name = tokens.drop(nameStart).joinToString(" ")
            if (name.contains(" -> ")) name = name.substringBefore(" -> ")
            if (name.isEmpty() || name == "." || name == "..") continue
            rows.add(
                FileRow(
                    name = name, isDir = isDir, isLink = isLink, size = size,
                    sizeText = if (isDir || isLink) "-" else Util.humanSize(size),
                    mtime = mtime, perms = perms,
                ),
            )
        }
        return rows
    }
}
