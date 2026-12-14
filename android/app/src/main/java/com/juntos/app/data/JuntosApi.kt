package com.juntos.app.data

import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url

interface JuntosApi {
    @GET
    suspend fun getServerInfo(@Url url: String): ServerInfoResponse

    @POST("login")
    suspend fun login(@Body payload: LoginRequest): LoginResponse

    @GET("me")
    suspend fun getMe(): MeResponse

    @GET("album")
    suspend fun getAlbum(): AlbumResponse

    @POST("encounters/manual")
    suspend fun createManualEncounter(): ManualEncounterResponse

    @Multipart
    @POST("photos")
    suspend fun uploadPhoto(
        @Part file: MultipartBody.Part,
        @Part("encounter_id") encounterId: RequestBody? = null,
        @Part("caption") caption: RequestBody? = null,
        @Part("taken_at") takenAt: RequestBody? = null,
        @Part("lat") lat: RequestBody? = null,
        @Part("lon") lon: RequestBody? = null,
        @Part("source_hash") sourceHash: RequestBody? = null,
    ): PhotoDto

    @PATCH("photos/{id}")
    suspend fun updateCaption(
        @Path("id") photoId: Long,
        @Body payload: CaptionRequest,
    ): CaptionResponse

    @DELETE("photos/{id}")
    suspend fun deletePhoto(@Path("id") photoId: Long)

    @POST("ping")
    suspend fun sendPing(@Body payload: PingRequest)

    @POST("proximity")
    suspend fun sendProximityPing(@Body payload: ProximityPingRequest)

    @POST("device-token")
    suspend fun registerDeviceToken(@Body payload: DeviceTokenRequest)

    @POST("photos/{id}/reactions")
    suspend fun toggleReaction(@Path("id") photoId: Long, @Body payload: ReactionRequest)

    @POST("photos/{id}/comments")
    suspend fun addComment(@Path("id") photoId: Long, @Body payload: CommentRequest): CommentDto

    @DELETE("comments/{id}")
    suspend fun deleteComment(@Path("id") commentId: Long)

    @GET("activity")
    suspend fun getActivity(@Query("limit") limit: Int = 50): List<ActivityItemDto>
}
