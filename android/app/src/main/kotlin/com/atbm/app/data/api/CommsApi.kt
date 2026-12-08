package com.atbm.app.data.api

import com.google.gson.annotations.SerializedName
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Streaming

data class AttachmentItem(
    @SerializedName("id") val id: Int,
    @SerializedName("filename") val filename: String,
    @SerializedName("size") val size: Long
)

data class ChangePasswordRequest(
    @SerializedName("current_password") val currentPassword: String,
    @SerializedName("new_password") val newPassword: String
)

data class AckStatus(
    @SerializedName("acknowledged") val acknowledged: List<String>,
    @SerializedName("pending") val pending: List<String>
)

/** Đổi mật khẩu, phạm vi phòng ban, tệp đính kèm, xác nhận đã đọc, thành viên nhóm. */
interface CommsApi {

    @POST("api/v1/auth/change-password")
    suspend fun changePassword(
        @Header("Authorization") bearerToken: String,
        @Body request: ChangePasswordRequest
    ): Response<TokenResponse>  // token mới: mọi token cũ mất hiệu lực sau khi đổi mật khẩu

    @GET("api/v1/auth/me")
    suspend fun getProfile(@Header("Authorization") bearerToken: String): Response<UserProfile>

    @GET("api/v1/posts/departments")
    suspend fun getDepartments(@Header("Authorization") bearerToken: String): Response<List<String>>

    @Multipart
    @POST("api/v1/posts/{id}/attachments")
    suspend fun uploadPostFile(
        @Header("Authorization") bearerToken: String,
        @Path("id") postId: Int,
        @Part file: MultipartBody.Part
    ): Response<AttachmentItem>

    @Multipart
    @POST("api/v1/chat/conversations/{id}/files")
    suspend fun sendChatFile(
        @Header("Authorization") bearerToken: String,
        @Path("id") conversationId: Int,
        @Part file: MultipartBody.Part
    ): Response<ChatMessageItem>

    @Streaming
    @GET("api/v1/attachments/{id}")
    suspend fun downloadFile(
        @Header("Authorization") bearerToken: String,
        @Path("id") attachmentId: Int
    ): Response<ResponseBody>

    @POST("api/v1/posts/{id}/ack")
    suspend fun acknowledge(
        @Header("Authorization") bearerToken: String,
        @Path("id") postId: Int
    ): Response<Unit>

    @GET("api/v1/posts/{id}/ack-status")
    suspend fun getAckStatus(
        @Header("Authorization") bearerToken: String,
        @Path("id") postId: Int
    ): Response<AckStatus>

    @DELETE("api/v1/chat/conversations/{id}/members/me")
    suspend fun leaveGroup(
        @Header("Authorization") bearerToken: String,
        @Path("id") conversationId: Int
    ): Response<Unit>

    @DELETE("api/v1/chat/conversations/{id}/members/{userId}")
    suspend fun removeMember(
        @Header("Authorization") bearerToken: String,
        @Path("id") conversationId: Int,
        @Path("userId") userId: Int
    ): Response<ConversationItem>
}
