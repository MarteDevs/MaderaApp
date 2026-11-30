package com.mars.madereraapp.di

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class PendingShare {
    data class Texto(val texto: String) : PendingShare()
    data class Imagen(val uri: Uri) : PendingShare()
}

/**
 * Puente entre el intent ACTION_SEND recibido en MainActivity (compartir desde
 * WhatsApp) y la pantalla "Nuevo Requerimiento desde WhatsApp". Mismo patrón
 * que UnauthorizedEventBus, pero guarda el último valor en vez de emitir un evento.
 */
object PendingShareHolder {
    private val _pending = MutableStateFlow<PendingShare?>(null)
    val pending = _pending.asStateFlow()

    fun set(share: PendingShare) {
        _pending.value = share
    }

    fun consume(): PendingShare? {
        val value = _pending.value
        _pending.value = null
        return value
    }
}
