package com.mars.madereraapp.ui.requerimientos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mars.madereraapp.data.local.entities.ArticuloEntity
import com.mars.madereraapp.data.local.entities.MinaEntity
import com.mars.madereraapp.data.local.entities.ProveedorEntity
import com.mars.madereraapp.data.local.entities.RequerimientoDetalleEntity
import com.mars.madereraapp.data.local.entities.SupervisorEntity
import com.mars.madereraapp.data.repository.CatalogRepository
import com.mars.madereraapp.data.repository.RequerimientoRepository
import com.mars.madereraapp.data.sync.UploadRequerimientoWorker
import com.mars.madereraapp.data.sync.enqueueUploadWork
import com.mars.madereraapp.di.PendingShare
import com.mars.madereraapp.di.PendingShareHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import javax.inject.Inject

data class LineaForm(
    val articulo: ArticuloEntity? = null,
    val articuloSinIdentificar: String? = null,
    val cantidad: String = "",
    val precioProveedor: String = "",
    val precioMina: String = ""
)

data class NuevoRequerimientoIAUiState(
    val cargando: Boolean = true,
    val error: String? = null,
    val fecha: String = "",
    val mina: MinaEntity? = null,
    val supervisor: SupervisorEntity? = null,
    val destinatarioSinIdentificar: String? = null,
    val proveedor: ProveedorEntity? = null,
    val detalles: List<LineaForm> = emptyList(),
    val guardando: Boolean = false,
    val guardadoExitoso: Boolean = false
) {
    val puedeGuardar: Boolean
        get() = !guardando &&
            mina != null &&
            proveedor != null &&
            detalles.isNotEmpty() &&
            detalles.all {
                it.articulo != null &&
                    (it.cantidad.toDoubleOrNull() ?: 0.0) > 0 &&
                    (it.precioProveedor.toDoubleOrNull() ?: 0.0) > 0 &&
                    (it.precioMina.toDoubleOrNull() ?: 0.0) > 0
            }
}

/**
 * Pantalla "Nuevo Requerimiento desde WhatsApp": toma lo que quedó en
 * PendingShareHolder (compartido vía Android Share Sheet), lo manda al
 * endpoint de parseo IA del backend y precarga el formulario para que el
 * usuario revise y confirme. Nunca guarda directo.
 */
@HiltViewModel
class NuevoRequerimientoIAViewModel @Inject constructor(
    private val repository: RequerimientoRepository,
    catalogRepository: CatalogRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {

    val articulos: StateFlow<List<ArticuloEntity>> = catalogRepository.getArticulos()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val minas: StateFlow<List<MinaEntity>> = catalogRepository.getMinas()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val supervisores: StateFlow<List<SupervisorEntity>> = catalogRepository.getSupervisores()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val proveedores: StateFlow<List<ProveedorEntity>> = catalogRepository.getProveedores()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(NuevoRequerimientoIAUiState())
    val uiState: StateFlow<NuevoRequerimientoIAUiState> = _uiState

    init {
        procesarShare()
    }

    private fun procesarShare() {
        val share = PendingShareHolder.consume()
        if (share == null) {
            _uiState.value = _uiState.value.copy(cargando = false, error = "No se recibió ningún mensaje para procesar.")
            return
        }
        viewModelScope.launch {
            try {
                val texto: String?
                val imagenBase64: String?
                when (share) {
                    is PendingShare.Texto -> {
                        texto = share.texto
                        imagenBase64 = null
                    }
                    is PendingShare.Imagen -> {
                        texto = null
                        imagenBase64 = comprimirImagenBase64(share.uri)
                    }
                }

                val resultado = repository.parsearIA(texto, imagenBase64).getOrThrow()

                _uiState.value = _uiState.value.copy(
                    cargando = false,
                    fecha = resultado.fecha,
                    mina = minas.value.find { it.id == resultado.mina_id },
                    supervisor = supervisores.value.find { it.id == resultado.supervisor_id },
                    destinatarioSinIdentificar = resultado.mina_sin_identificar ?: resultado.supervisor_sin_identificar,
                    detalles = resultado.detalles.map { d ->
                        LineaForm(
                            articulo = articulos.value.find { it.id == d.articulo_id },
                            articuloSinIdentificar = d.articulo_sin_identificar,
                            cantidad = d.cantidad?.let { formatearNumero(it) } ?: ""
                        )
                    }
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.value = _uiState.value.copy(
                    cargando = false,
                    error = "No se pudo procesar el mensaje: ${e.message}"
                )
            }
        }
    }

    private fun formatearNumero(valor: Double): String =
        if (valor == valor.toLong().toDouble()) valor.toLong().toString() else valor.toString()

    // shortcut: compresión fija a 1568px/JPEG85, sin medir fotos reales de usuarios todavía
    private fun comprimirImagenBase64(uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo leer la imagen compartida")
        val original = input.use { BitmapFactory.decodeStream(it) }
            ?: throw IllegalStateException("Imagen inválida")

        val maxLado = 1568
        val ladoMayor = maxOf(original.width, original.height)
        val escalado = if (ladoMayor > maxLado) {
            val factor = maxLado.toFloat() / ladoMayor
            Bitmap.createScaledBitmap(
                original,
                (original.width * factor).toInt(),
                (original.height * factor).toInt(),
                true
            )
        } else {
            original
        }

        val output = ByteArrayOutputStream()
        escalado.compress(Bitmap.CompressFormat.JPEG, 85, output)
        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }

    fun actualizarFecha(fecha: String) {
        _uiState.value = _uiState.value.copy(fecha = fecha)
    }

    fun seleccionarMina(mina: MinaEntity) {
        _uiState.value = _uiState.value.copy(mina = mina)
    }

    fun seleccionarSupervisor(supervisor: SupervisorEntity) {
        _uiState.value = _uiState.value.copy(supervisor = supervisor)
    }

    fun seleccionarProveedor(proveedor: ProveedorEntity) {
        _uiState.value = _uiState.value.copy(proveedor = proveedor)
    }

    fun seleccionarArticuloLinea(index: Int, articulo: ArticuloEntity) {
        actualizarLinea(index) { it.copy(articulo = articulo, articuloSinIdentificar = null) }
    }

    fun actualizarCantidadLinea(index: Int, cantidad: String) {
        actualizarLinea(index) { it.copy(cantidad = cantidad) }
    }

    fun actualizarPrecioProveedorLinea(index: Int, precio: String) {
        actualizarLinea(index) { it.copy(precioProveedor = precio) }
    }

    fun actualizarPrecioMinaLinea(index: Int, precio: String) {
        actualizarLinea(index) { it.copy(precioMina = precio) }
    }

    fun agregarLinea() {
        _uiState.value = _uiState.value.copy(detalles = _uiState.value.detalles + LineaForm())
    }

    fun quitarLinea(index: Int) {
        val nuevas = _uiState.value.detalles.toMutableList()
        if (index in nuevas.indices) {
            nuevas.removeAt(index)
            _uiState.value = _uiState.value.copy(detalles = nuevas)
        }
    }

    private fun actualizarLinea(index: Int, transform: (LineaForm) -> LineaForm) {
        val nuevas = _uiState.value.detalles.toMutableList()
        if (index in nuevas.indices) {
            nuevas[index] = transform(nuevas[index])
            _uiState.value = _uiState.value.copy(detalles = nuevas)
        }
    }

    fun guardar() {
        val state = _uiState.value
        if (!state.puedeGuardar) return
        val mina = state.mina ?: return
        val proveedor = state.proveedor ?: return

        _uiState.value = state.copy(guardando = true)
        viewModelScope.launch {
            val detallesEntity = state.detalles.map { linea ->
                val articulo = linea.articulo!!
                RequerimientoDetalleEntity(
                    localRequerimientoId = 0,
                    articulo_id = articulo.id,
                    articuloNombre = articulo.nombre,
                    proveedor_id = proveedor.id,
                    proveedorNombre = proveedor.nombre,
                    cantidad = linea.cantidad.toDouble(),
                    precio_proveedor = linea.precioProveedor.toDouble(),
                    precio_mina = linea.precioMina.toDouble()
                )
            }
            val localId = repository.guardarRequerimientoLocal(
                fecha = state.fecha,
                minaId = mina.id,
                minaNombre = mina.nombre,
                supervisorId = state.supervisor?.id,
                supervisorNombre = state.supervisor?.nombre,
                detalles = detallesEntity
            )
            enqueueUploadWork<UploadRequerimientoWorker>(context, localId)
            _uiState.value = _uiState.value.copy(guardando = false, guardadoExitoso = true)
        }
    }
}
