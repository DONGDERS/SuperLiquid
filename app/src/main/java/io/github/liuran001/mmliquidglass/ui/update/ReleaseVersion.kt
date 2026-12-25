package io.github.liuran001.mmliquidglass.ui.update

internal object ReleaseVersion {
    private val format = Regex("[vV]?(\\d+(?:\\.\\d+)*)(?:-[rR](\\d+))?")

    fun key(version: String): String {
        val match = requireNotNull(format.matchEntire(version.trim())) { "Unsupported release version" }
        val numbers = match.groupValues[1].split('.').map { it.toBigInteger() }
            .dropLastWhile { it.signum() == 0 }.ifEmpty { listOf(java.math.BigInteger.ZERO) }
        val revision = match.groupValues[2].ifEmpty { "0" }.toBigInteger()
        return numbers.joinToString(".") + "-R" + revision
    }

    fun isNewer(remote: String, installed: String): Boolean {
        val remoteKey = key(remote).split("-R")
        val installedKey = key(installed).split("-R")
        val remoteParts = remoteKey[0].split('.').map { it.toBigInteger() }
        val installedParts = installedKey[0].split('.').map { it.toBigInteger() }
        repeat(maxOf(remoteParts.size, installedParts.size)) { index ->
            val comparison = (remoteParts.getOrNull(index) ?: java.math.BigInteger.ZERO)
                .compareTo(installedParts.getOrNull(index) ?: java.math.BigInteger.ZERO)
            if (comparison != 0) return comparison > 0
        }
        return remoteKey[1].toBigInteger() > installedKey[1].toBigInteger()
    }

    fun shouldPrompt(remote: String, installed: String, shown: Set<String>, manual: Boolean): Boolean =
        isNewer(remote, installed) && (manual || key(remote) !in shown)
}
