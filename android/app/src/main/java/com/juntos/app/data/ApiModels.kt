package com.juntos.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ServerUserDto(
    val id: String,
    val name: String,
)

@Serializable
data class ServerInfoResponse(
    val app: String,
    val version: String? = null,
    val users: List<ServerUserDto> = emptyList(),
)

@Serializable
data class MeResponse(
    @SerialName("user_id") val userId: String,
    val name: String,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("ble_service_uuid") val bleServiceUuid: String? = null,
)

@Serializable
data class LoginRequest(
    val name: String,
    val password: String,
)

@Serializable
data class LoginResponse(
    val token: String,
    @SerialName("user_id") val userId: String,
    val name: String,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("ble_service_uuid") val bleServiceUuid: String? = null,
)

@Serializable
data class AvatarResponse(
    @SerialName("avatar_url") val avatarUrl: String,
)

@Serializable
data class AlbumResponse(
    val encounters: List<EncounterDto>,
)

@Serializable
data class EncounterDto(
    val id: Long,
    val title: String,
    val kind: String,
    @SerialName("started_at") val startedAt: String,
    val photos: List<PhotoDto>,
)

@Serializable
data class ReactionDto(
    val emoji: String,
    val count: Int,
    val mine: Boolean,
)

@Serializable
data class CommentDto(
    val id: Long,
    val author: String,
    @SerialName("author_name") val authorName: String,
    val text: String,
    @SerialName("is_mine") val isMine: Boolean,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class PhotoDto(
    val id: Long,
    @SerialName("encounter_id") val encounterId: Long? = null,
    @SerialName("thumb_url") val thumbUrl: String,
    @SerialName("full_url") val fullUrl: String,
    @SerialName("blur_data") val blurData: String? = null,
    @SerialName("media_type") val mediaType: String = "photo",
    @SerialName("duration_ms") val durationMs: Long? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val caption: String? = null,
    val author: String,
    @SerialName("author_name") val authorName: String,
    @SerialName("author_avatar_url") val authorAvatarUrl: String? = null,
    @SerialName("is_mine") val isMine: Boolean,
    @SerialName("created_at") val createdAt: String,
    val reactions: List<ReactionDto> = emptyList(),
    val comments: List<CommentDto> = emptyList(),
    val duplicate: Boolean = false,
) {
    val isVideo: Boolean get() = mediaType == "video"
}

@Serializable
data class CaptionRequest(
    val caption: String?,
)

@Serializable
data class CaptionResponse(
    val id: Long,
    val caption: String? = null,
)

@Serializable
data class ActivityItemDto(
    val id: String,
    val type: String,
    val actor: String,
    @SerialName("actor_name") val actorName: String,
    @SerialName("photo_id") val photoId: Long,
    @SerialName("thumb_url") val thumbUrl: String,
    @SerialName("blur_data") val blurData: String? = null,
    @SerialName("media_type") val mediaType: String = "photo",
    val emoji: String? = null,
    val text: String? = null,
    @SerialName("comment_id") val commentId: Long? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class ReactionRequest(
    val emoji: String,
)

@Serializable
data class CommentRequest(
    val text: String,
)

@Serializable
data class ManualEncounterResponse(
    @SerialName("encounter_id") val encounterId: Long,
    val title: String,
)

@Serializable
data class PingRequest(
    val lat: Double,
    val lon: Double,
    val accuracy: Float,
    val timestamp: String,
)

@Serializable
data class ProximityPingRequest(
    val rssi: Int,
)

@Serializable
data class DeviceTokenRequest(
    @SerialName("fcm_token") val fcmToken: String,
)
