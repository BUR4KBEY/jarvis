package dev.burakbey.jarvis.ai

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Checks on AI endpoint addresses: HTTPS only, and keys stay with the origin they were saved for. */
object Endpoints {
    fun secure(url: String): Boolean {
        val u = url.toHttpUrlOrNull() ?: return false
        return u.isHttps && u.username.isEmpty() && u.password.isEmpty() && u.query == null && u.fragment == null
    }

    fun credentialOrigin(url: String): String? {
        val u = url.toHttpUrlOrNull() ?: return null
        return "${u.scheme}://${u.host}:${u.port}"
    }

    fun sameOrigin(first: String, second: String): Boolean {
        val a = first.toHttpUrlOrNull() ?: return false
        val b = second.toHttpUrlOrNull() ?: return false
        return a.scheme == b.scheme && a.host == b.host && a.port == b.port
    }
}
