package io.github.kerynex.android.core

enum class CoreCode {
  UNKNOWN, INTERNAL, UNAVAILABLE, DEADLINE_EXCEEDED, UNAUTHENTICATED, RESOURCE_EXHAUSTED,
  PERMISSION_DENIED, NOT_FOUND, INVALID_ARGUMENT, ALREADY_EXISTS, UNIMPLEMENTED,
  FAILED_PRECONDITION, ABORTED, OUT_OF_RANGE, DATA_LOSS, CANCELLED, STORAGE
}

class CoreException(
  val code: CoreCode,
  reason: String?,
  cause: Throwable? = null
) : Exception(reason, cause)
