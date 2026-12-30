package io.github.kerynex.android.core

data class ServiceFeatures(
    val verification: Boolean = true,
    val media: Boolean = true,
    val push: Boolean = true
) {
    companion object {
        val Pending = ServiceFeatures(verification = false, media = false, push = false)

        fun fromHeaders(headers: Map<String, List<String>>): ServiceFeatures {
            val disabled = headers.entries
                .filter { it.key.equals("Kerynex-Disabled-Features", ignoreCase = true) }
                .flatMap { it.value }
                .flatMap { it.split(',') }
                .map { it.trim().lowercase() }
            return ServiceFeatures("verification" !in disabled, "media" !in disabled, "push" !in disabled)
        }
    }
}
