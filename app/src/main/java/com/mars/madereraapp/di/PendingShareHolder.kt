package com.mars.madereraapp.di

import android.net.Uri
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class PendingShare {
    data class Texto(val texto: String) : PendingShare()
    data class Imagen(val uri: Uri, val texto: String? = null) : PendingShare()
}

/**
 * Puente entre el intent ACTION_SEND recibido en MainActivity (compartir desde
 * WhatsApp) y la pantalla "Nuevo Requerimiento desde WhatsApp". Mismo patrón
 * que UnauthorizedEventBus, pero guarda el último valor en vez de emitir un evento.
 */
object PendingShareHolder {
    private val _pending = MutableStateFlow<PendingShare?>(null)
    val pending = _pending.asStateFlow()

    // Se emite cuando un share nuevo pisa a uno anterior que nunca se llegó a
    // procesar, para que la UI pueda avisarle al usuario en vez de perderlo en silencio.
    private val _descartado = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val descartado = _descartado.asSharedFlow()

    fun set(share: PendingShare) {
        if (_pending.value != null) {
            _descartado.tryEmit(Unit)
        }
        _pending.value = share
    }

    fun consume(): PendingShare? {
        val value = _pending.value
        _pending.value = null
        return value
    }
}
