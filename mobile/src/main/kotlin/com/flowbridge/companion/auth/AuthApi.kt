package com.flowbridge.companion.auth

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

interface AuthApi {

    @POST("api/v1/auth/register")
    suspend fun register(@Body request: RegisterRequestDto): Response<PersistedAuthSession>

    @POST("api/v1/auth/login")
    suspend fun login(@Body request: LoginRequestDto): Response<PersistedAuthSession>

    @POST("api/v1/auth/refresh")
    suspend fun refresh(@Body request: RefreshTokenRequestDto): Response<PersistedAuthSession>

    @POST("api/v1/auth/logout")
    suspend fun logout(
        @Header("Authorization") authorization: String? = null,
        @Body request: LogoutRequestDto,
    ): Response<LogoutResponseDto>

    @GET("api/v1/auth/me")
    suspend fun getMe(
        @Header("Authorization") authorization: String,
    ): Response<AuthUser>

    @GET("api/v1/auth/sessions")
    suspend fun listSessions(
        @Header("Authorization") authorization: String,
    ): Response<List<UserReplySessionSummaryDto>>

    @POST("api/v1/auth/forgot-password")
    suspend fun forgotPassword(@Body request: ForgotPasswordRequestDto): Response<ForgotPasswordResponseDto>
}
