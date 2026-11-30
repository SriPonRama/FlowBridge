package com.flowbridge.companion.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AuthUser(
    val id: String,
    @SerialName("display_name")
    val displayName: String,
    val email: String,
    @SerialName("created_at")
    val createdAt: String,
)

@Serializable
data class PersistedAuthSession(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("refresh_token")
    val refreshToken: String,
    @SerialName("token_type")
    val tokenType: String = "Bearer",
    @SerialName("access_expires_at_epoch_sec")
    val accessExpiresAtEpochSec: Long,
    @SerialName("refresh_expires_at_epoch_sec")
    val refreshExpiresAtEpochSec: Long,
    val user: AuthUser,
)

@Serializable
data class RegisterRequestDto(
    @SerialName("display_name")
    val displayName: String,
    val email: String,
    val password: String,
    @SerialName("confirm_password")
    val confirmPassword: String,
)

@Serializable
data class LoginRequestDto(
    val email: String,
    val password: String,
)

@Serializable
data class RefreshTokenRequestDto(
    @SerialName("refresh_token")
    val refreshToken: String,
)

@Serializable
data class LogoutRequestDto(
    @SerialName("refresh_token")
    val refreshToken: String? = null,
)

@Serializable
data class ForgotPasswordRequestDto(
    val email: String,
)

@Serializable
data class ForgotPasswordResponseDto(
    val supported: Boolean = false,
    val message: String,
)

@Serializable
data class LogoutResponseDto(
    @SerialName("logged_out")
    val loggedOut: Boolean = true,
)

@Serializable
data class UserReplySessionSummaryDto(
    @SerialName("reply_session_id")
    val replySessionId: String,
    val status: String,
    @SerialName("created_at")
    val createdAt: String,
    @SerialName("updated_at")
    val updatedAt: String,
)
