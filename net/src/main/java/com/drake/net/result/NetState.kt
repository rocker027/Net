/*
 * MIT License
 * Copyright (c) 2026 rocker027 (maintenance fork)
 */
package com.drake.net.result

/** 單次請求的狀態，不限制應用的整體 UiState 或 reducer。 */
sealed interface NetState<out T> {
    object Idle : NetState<Nothing>
    object Loading : NetState<Nothing>
    data class Success<T>(val value: T) : NetState<T>
    data class Failure(val error: NetFailure) : NetState<Nothing>
}

fun <T> NetResult<T>.toState(): NetState<T> = when (this) {
    is NetResult.Success -> NetState.Success(value)
    is NetResult.Failure -> NetState.Failure(error)
}

val NetState<*>.isLoading: Boolean
    get() = this === NetState.Loading

fun <T> NetState<T>.getOrNull(): T? = if (this is NetState.Success) value else null

inline fun <T, R> NetState<T>.map(transform: (T) -> R): NetState<R> = when (this) {
    is NetState.Success -> NetState.Success(transform(value))
    is NetState.Failure -> this
    is NetState.Idle -> NetState.Idle
    is NetState.Loading -> NetState.Loading
}

inline fun <T, R> NetState<T>.fold(
    onIdle: () -> R,
    onLoading: () -> R,
    onSuccess: (T) -> R,
    onFailure: (NetFailure) -> R
): R = when (this) {
    is NetState.Success -> onSuccess(value)
    is NetState.Failure -> onFailure(error)
    is NetState.Idle -> onIdle()
    is NetState.Loading -> onLoading()
}

inline fun <T> NetState<T>.onSuccess(action: (T) -> Unit): NetState<T> = apply {
    if (this is NetState.Success) action(value)
}

inline fun <T> NetState<T>.onFailure(action: (NetFailure) -> Unit): NetState<T> = apply {
    if (this is NetState.Failure) action(error)
}
