package com.pagpa.escolar.data.attendance

import com.pagpa.escolar.data.network.ApiEnvelope
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.POST

/** Endpoints de asistencia que usa el kiosco de portería web. Requieren Bearer (los pone `container.api`). */
interface AttendanceApi {

    @POST("api/v1/attendance/scan")
    suspend fun scan(@Body body: ScanRequest): Response<ApiEnvelope<ScanResponseDto>>

    @POST("api/v1/attendance/sync-batch")
    suspend fun syncBatch(@Body body: SyncBatchRequest): Response<ApiEnvelope<SyncBatchResponseDto>>
}
