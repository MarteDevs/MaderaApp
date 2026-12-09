package com.mars.madereraapp.data.remote

import com.mars.madereraapp.data.local.entities.ArticuloEntity
import com.mars.madereraapp.data.local.entities.MinaEntity
import com.mars.madereraapp.data.local.entities.ProveedorEntity
import com.mars.madereraapp.data.local.entities.SupervisorEntity
import retrofit2.http.GET
import retrofit2.http.Query

data class PrecioProveedorDto(
    val articulo_id: Int,
    val proveedor_id: Int,
    val precio_proveedor: Double,
    val precio_mina: Double
)

interface CatalogApiService {
    @GET("minas")
    suspend fun getMinas(): List<MinaEntity>

    @GET("articulos")
    suspend fun getArticulos(): List<ArticuloEntity>

    @GET("articulos/precios-proveedores")
    suspend fun getPreciosPorProveedor(@Query("proveedor_id") proveedorId: Int): List<PrecioProveedorDto>

    @GET("proveedores")
    suspend fun getProveedores(): List<ProveedorEntity>

    @GET("supervisores")
    suspend fun getSupervisores(): List<SupervisorEntity>

    @GET("viajes")
    suspend fun getViajes(): List<com.mars.madereraapp.data.local.entities.ViajeEntity>
}
