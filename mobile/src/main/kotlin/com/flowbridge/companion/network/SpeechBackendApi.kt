package com.flowbridge.companion.network

import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

/**
 * Retrofit service interface matching Phase D/H FastAPI endpoints:
 * - GET /health
 * - POST /api/v1/speech/process (authenticated multipart form: reply_session_id, audio_file)
 */
interface SpeechBackendApi {

    @GET("health")
    suspend fun checkHealth(): Response<BackendHealthResponse>

    @Multipart
    @POST("api/v1/speech/process")
    suspend fun processSpeech(
        @Header("Authorization") authorization: String? = null,
        @Part("reply_session_id") replySessionId: RequestBody,
        @Part audioFile: MultipartBody.Part,
    ): Response<BackendProcessSpeechResponse>
}
