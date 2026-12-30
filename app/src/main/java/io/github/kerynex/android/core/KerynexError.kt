package io.github.kerynex.android.core

sealed class KerynexError {
    abstract val message: String

    data class Network(
        override val message: String,
        val code: Int = 0,
        val isRetryable: Boolean = true
    ) : KerynexError()

    data class Auth(
        override val message: String,
        val code: Int = 0,
        val requiresRelogin: Boolean = false
    ) : KerynexError()

    data class Business(
        override val message: String,
        val code: Int = 0
    ) : KerynexError()

    data class Storage(
        override val message: String,
        val code: Int = 0
    ) : KerynexError()

    data class Internal(
        override val message: String
    ) : KerynexError()

    companion object {
        fun from(exception: Exception): KerynexError = when (exception) {
            else -> Internal(message = exception.message ?: "Unknown error")
        }

        fun requiresRelogin(exception: Exception): Boolean {
            val error = from(exception)
            return error is Auth && error.requiresRelogin
        }
    }
}

sealed class KerynexResult<out T> {
    data class Success<T>(val data: T) : KerynexResult<T>()
    data class Failure(val error: KerynexError) : KerynexResult<Nothing>()

    val isSuccess: Boolean get() = this is Success
    val isFailure: Boolean get() = this is Failure

    fun getOrNull(): T? = when (this) {
        is Success -> data
        is Failure -> null
    }

    fun errorOrNull(): KerynexError? = when (this) {
        is Success -> null
        is Failure -> error
    }

    inline fun <R> map(transform: (T) -> R): KerynexResult<R> = when (this) {
        is Success -> Success(transform(data))
        is Failure -> this
    }

    inline fun onSuccess(action: (T) -> Unit): KerynexResult<T> {
        if (this is Success) action(data)
        return this
    }

    inline fun onFailure(action: (KerynexError) -> Unit): KerynexResult<T> {
        if (this is Failure) action(error)
        return this
    }
}

inline fun <T> runCatching(block: () -> T): KerynexResult<T> = try {
    KerynexResult.Success(block())
} catch (e: Exception) {
    KerynexResult.Failure(KerynexError.from(e))
}
