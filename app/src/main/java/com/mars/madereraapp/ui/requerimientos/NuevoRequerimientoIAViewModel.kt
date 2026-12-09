package com.mars.madereraapp.ui.requerimientos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

data class LineaForm(
    val articulo: ArticuloEntity? = null,
    val articuloSinIdentificar: String? = null,
    val cantidad: String = "",
    val precioProveedor: String = "",
    val precioMina: String = "",
    val preciosAutocompletados: Boolean = false
)

data class NuevoRequerimientoIAUiState(
    val cargando: Boolean = true,
    val error: String? = null,
    val puedeReintentar: Boolean = false,
    val fecha: String = "",
    val mina: MinaEntity? = null,
    val supervisor: SupervisorEntity? = null,
    val destinatarioSinIdentificar: String? = null,
    val proveedor: ProveedorEntity? = null,
    val tipoPago: String? = null,
    val detalles: List<LineaForm> = emptyList(),
    val guardando: Boolean = false,
    val guardadoExitoso: Boolean = false
) {
    val puedeGuardar: Boolean
        get() = !guardando &&
            fecha.isNotBlank() &&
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

private data class CatalogosSnapshot(
    val minas: List<MinaEntity>,
    val supervisores: List<SupervisorEntity>,
    val articulos: List<ArticuloEntity>
)

/**
 * Pantalla "Nuevo Requerimiento desde WhatsApp": toma lo que quedó en
 * PendingShareHolder (compartido vía Android Share Sheet), lo manda al
 * endpoint de parseo IA del backend y precarga el formulario para que el
 * usuario revise y confirme. Nunca guarda directo.
 */
@HiltViewModel
class NuevoRequerimientoIAViewModel @Inject constructor(
    private val repository: RequerimientoRepository,
    private val catalogRepository: CatalogRepository,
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

    private var shareJob: Job? = null
    private var preciosJob: Job? = null
    private var ultimoShare: PendingShare? = null
    private var preciosProveedorMap: Map<Int, Pair<Double, Double>> = emptyMap()

    init {
        val inicial = PendingShareHolder.consume()
        if (inicial != null) {
            lanzarProcesamiento(inicial)
        } else {
            _uiState.value = _uiState.value.copy(
                cargando = false,
                error = "No se recibió ningún mensaje para procesar."
            )
        }

        // Si el usuario comparte otro mensaje/foto mientras esta pantalla ya está abierta
        // (launchSingleTop), reprocesar automáticamente el nuevo PendingShare.
        viewModelScope.launch {
            PendingShareHolder.pending.collect { nuevo ->
                if (nuevo != null) {
                    PendingShareHolder.consume()?.let { lanzarProcesamiento(it) }
                }
            }
        }
    }

    fun reintentar() {
        ultimoShare?.let { lanzarProcesamiento(it) }
    }

    private fun lanzarProcesamiento(share: PendingShare) {
        ultimoShare = share
        shareJob?.cancel()
        preciosJob?.cancel()
        preciosProveedorMap = emptyMap()
        _uiState.value = NuevoRequerimientoIAUiState(cargando = true)

        shareJob = viewModelScope.launch {
            try {
                val texto: String?
                val imagenBase64: String?
                when (share) {
                    is PendingShare.Texto -> {
                        texto = share.texto
                        imagenBase64 = null
                    }
                    is PendingShare.Imagen -> {
                        texto = share.texto
                        imagenBase64 = withContext(Dispatchers.IO) {
                            comprimirImagenBase64(share.uri)
                        }
                    }
                }

                // Lanzar en paralelo la llamada a IA y la lectura/sincronización de catálogos
                val iaDeferred = async { repository.parsearIA(texto, imagenBase64) }
                val catalogosDeferred = async(Dispatchers.IO) { obtenerCatalogosLocales(forzarSiVacios = true) }

                val resultado = iaDeferred.await().getOrThrow()
                var catalogos = catalogosDeferred.await()

                // Si la IA devolvió un ID recién creado en web que no estaba en Room, refrescar catálogos
                val faltaMina = resultado.mina_id != null && catalogos.minas.none { it.id == resultado.mina_id }
                val faltaSup = resultado.supervisor_id != null && catalogos.supervisores.none { it.id == resultado.supervisor_id }
                val faltaArt = resultado.detalles.any { d ->
                    d.articulo_id != null && catalogos.articulos.none { it.id == d.articulo_id }
                }
                if (faltaMina || faltaSup || faltaArt) {
                    withContext(Dispatchers.IO) { catalogRepository.syncCatalogs() }
                    catalogos = withContext(Dispatchers.IO) { obtenerCatalogosLocales(forzarSiVacios = false) }
                }

                _uiState.value = NuevoRequerimientoIAUiState(
                    cargando = false,
                    fecha = resultado.fecha,
                    mina = catalogos.minas.find { it.id == resultado.mina_id },
                    supervisor = catalogos.supervisores.find { it.id == resultado.supervisor_id },
                    destinatarioSinIdentificar = resultado.mina_sin_identificar ?: resultado.supervisor_sin_identificar,
                    detalles = resultado.detalles.map { d ->
                        val articuloMatch = catalogos.articulos.find { it.id == d.articulo_id }
                        crearLineaConPrecios(
                            articulo = articuloMatch,
                            articuloSinIdentificar = d.articulo_sin_identificar,
                            cantidad = d.cantidad?.let { formatearNumero(it) } ?: ""
                        )
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                e.printStackTrace()
                _uiState.value = _uiState.value.copy(
                    cargando = false,
                    puedeReintentar = false,
                    error = "Se venció el permiso para leer la imagen compartida. Vuelve a compartirla desde WhatsApp."
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.value = _uiState.value.copy(
                    cargando = false,
                    puedeReintentar = true,
                    error = "No se pudo procesar el mensaje: ${e.message ?: "Error desconocido"}"
                )
            }
        }
    }

    private suspend fun obtenerCatalogosLocales(forzarSiVacios: Boolean): CatalogosSnapshot {
        var minasList = catalogRepository.getMinas().first()
        var supervisoresList = catalogRepository.getSupervisores().first()
        var articulosList = catalogRepository.getArticulos().first()

        val sinPreciosEnCache = articulosList.isNotEmpty() && articulosList.all { it.precioProveedor == 0.0 }
        if (forzarSiVacios && (minasList.isEmpty() || articulosList.isEmpty() || catalogRepository.getProveedores().first().isEmpty() || sinPreciosEnCache)) {
            catalogRepository.syncCatalogs()
            minasList = catalogRepository.getMinas().first()
            supervisoresList = catalogRepository.getSupervisores().first()
            articulosList = catalogRepository.getArticulos().first()
        }

        return CatalogosSnapshot(minasList, supervisoresList, articulosList)
    }

    private fun obtenerPreciosPara(articulo: ArticuloEntity?): Pair<String, String> {
        if (articulo == null) return "" to ""
        val especifico = preciosProveedorMap[articulo.id]
        val prov = especifico?.first ?: articulo.precioProveedor
        val mina = especifico?.second ?: articulo.precioMina
        val provStr = if (prov > 0.0) formatearNumero(prov) else ""
        val minaStr = if (mina > 0.0) formatearNumero(mina) else ""
        return provStr to minaStr
    }

    private fun crearLineaConPrecios(
        articulo: ArticuloEntity?,
        articuloSinIdentificar: String?,
        cantidad: String
    ): LineaForm {
        val (provStr, minaStr) = obtenerPreciosPara(articulo)
        return LineaForm(
            articulo = articulo,
            articuloSinIdentificar = articuloSinIdentificar,
            cantidad = cantidad,
            precioProveedor = provStr,
            precioMina = minaStr,
            preciosAutocompletados = provStr.isNotEmpty() || minaStr.isNotEmpty()
        )
    }

    private fun formatearNumero(valor: Double): String =
        if (valor == valor.toLong().toDouble()) valor.toLong().toString() else valor.toString()

    private fun comprimirImagenBase64(uri: Uri): String {
        val maxLado = 1568

        // 1. Leer solo dimensiones para muestrear fotos grandes sin provocar OOM
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        } ?: throw IllegalStateException("No se pudo leer la imagen compartida")

        var inSampleSize = 1
        if (boundsOpts.outWidth > maxLado || boundsOpts.outHeight > maxLado) {
            var halfW = boundsOpts.outWidth / 2
            var halfH = boundsOpts.outHeight / 2
            while (halfW / inSampleSize >= maxLado && halfH / inSampleSize >= maxLado) {
                inSampleSize *= 2
            }
        }

        // 2. Decodificar con inSampleSize
        val decodeOpts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        val decodificado = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: throw IllegalStateException("Imagen inválida")

        // 3. Corregir orientación EXIF para que apuntes fotografiados de lado queden derechos
        val rotacion = leerRotacionExif(uri)
        val orientado = if (rotacion != 0f) {
            val matrix = Matrix().apply { postRotate(rotacion) }
            val rotado = Bitmap.createBitmap(decodificado, 0, 0, decodificado.width, decodificado.height, matrix, true)
            if (rotado !== decodificado) decodificado.recycle()
            rotado
        } else {
            decodificado
        }

        // 4. Escalar al máximo permitido por Vision (1568px)
        val ladoMayor = maxOf(orientado.width, orientado.height)
        val escalado = if (ladoMayor > maxLado) {
            val factor = maxLado.toFloat() / ladoMayor
            val resized = Bitmap.createScaledBitmap(
                orientado,
                (orientado.width * factor).toInt().coerceAtLeast(1),
                (orientado.height * factor).toInt().coerceAtLeast(1),
                true
            )
            if (resized !== orientado) orientado.recycle()
            resized
        } else {
            orientado
        }

        val output = ByteArrayOutputStream()
        escalado.compress(Bitmap.CompressFormat.JPEG, 85, output)
        escalado.recycle()
        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }

    private fun leerRotacionExif(uri: Uri): Float {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (_: Exception) {
            0f
        }
    }

    fun actualizarFecha(fecha: String) {
        _uiState.value = _uiState.value.copy(fecha = fecha)
    }

    fun seleccionarMina(mina: MinaEntity) {
        _uiState.value = _uiState.value.copy(mina = mina)
    }

    fun seleccionarSupervisor(supervisor: SupervisorEntity?) {
        _uiState.value = _uiState.value.copy(supervisor = supervisor)
    }

    fun toggleTipoPago() {
        val actual = _uiState.value.tipoPago
        _uiState.value = _uiState.value.copy(tipoPago = if (actual == "DIRECTO") null else "DIRECTO")
    }

    fun seleccionarProveedor(proveedor: ProveedorEntity) {
        _uiState.value = _uiState.value.copy(proveedor = proveedor)
        preciosJob?.cancel()
        preciosJob = viewModelScope.launch {
            val mapa = withContext(Dispatchers.IO) {
                catalogRepository.fetchPreciosPorProveedor(proveedor.id)
            }
            if (_uiState.value.proveedor?.id != proveedor.id) return@launch
            preciosProveedorMap = mapa
            val actualizadas = _uiState.value.detalles.map { linea ->
                val art = linea.articulo ?: return@map linea
                val debeAutocompletar = (linea.precioProveedor.isBlank() && linea.precioMina.isBlank()) || linea.preciosAutocompletados
                if (!debeAutocompletar) return@map linea
                val (provStr, minaStr) = obtenerPreciosPara(art)
                linea.copy(
                    precioProveedor = provStr,
                    precioMina = minaStr,
                    preciosAutocompletados = provStr.isNotEmpty() || minaStr.isNotEmpty()
                )
            }
            _uiState.value = _uiState.value.copy(detalles = actualizadas)
        }
    }

    fun seleccionarArticuloLinea(index: Int, articulo: ArticuloEntity) {
        actualizarLinea(index) { linea ->
            val debeAutocompletar = (linea.precioProveedor.isBlank() && linea.precioMina.isBlank()) || linea.preciosAutocompletados
            if (debeAutocompletar) {
                val (provStr, minaStr) = obtenerPreciosPara(articulo)
                linea.copy(
                    articulo = articulo,
                    articuloSinIdentificar = null,
                    precioProveedor = provStr,
                    precioMina = minaStr,
                    preciosAutocompletados = provStr.isNotEmpty() || minaStr.isNotEmpty()
                )
            } else {
                linea.copy(articulo = articulo, articuloSinIdentificar = null)
            }
        }
    }

    fun actualizarCantidadLinea(index: Int, cantidad: String) {
        actualizarLinea(index) { it.copy(cantidad = cantidad) }
    }

    fun actualizarPrecioProveedorLinea(index: Int, precio: String) {
        actualizarLinea(index) { it.copy(precioProveedor = precio, preciosAutocompletados = false) }
    }

    fun actualizarPrecioMinaLinea(index: Int, precio: String) {
        actualizarLinea(index) { it.copy(precioMina = precio, preciosAutocompletados = false) }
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
                detalles = detallesEntity,
                tipoPago = state.tipoPago
            )
            enqueueUploadWork<UploadRequerimientoWorker>(context, localId)
            _uiState.value = _uiState.value.copy(guardando = false, guardadoExitoso = true)
        }
    }
}
