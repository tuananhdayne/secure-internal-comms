package com.atbm.app.data.api

import com.google.gson.annotations.SerializedName
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

data class DirectoryUser(
    @SerializedName("id") val id: Int,
    @SerializedName("employee_code") val employeeCode: String,
    @SerializedName("full_name") val fullName: String,
    @SerializedName("department") val department: String
)

data class ConversationItem(
    @SerializedName("id") val id: Int,
    @SerializedName("type") val type: String,
    @SerializedName("name") val name: String,
    @SerializedName("is_owner") val isOwner: Boolean,
    @SerializedName("members") val members: List<DirectoryUser>,
    @SerializedName("unread_count") val unreadCount: Int = 0,
    @SerializedName("last_message_at") val lastMessageAt: String? = null,
    @SerializedName("last_message_preview") val lastMessagePreview: String? = null
)

data class UnreadCountResponse(@SerializedName("count") val count: Int)

data class CreateConversationRequest(
    @SerializedName("type") val type: String,
    @SerializedName("name") val name: String?,
    @SerializedName("member_ids") val memberIds: List<Int>
)

data class AddMembersRequest(
    @SerializedName("member_ids") val memberIds: List<Int>
)

data class ChatMessageItem(
    @SerializedName("id") val id: Int,
    @SerializedName("sender_name") val senderName: String,
    @SerializedName("content") val content: String,
    @SerializedName("is_anonymous") val isAnonymous: Boolean,
    @SerializedName("is_hidden") val isHidden: Boolean,
    @SerializedName("is_mine") val isMine: Boolean,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("attachment") val attachment: AttachmentItem? = null
)

data class SendChatRequest(
    @SerializedName("content") val content: String,
    @SerializedName("is_anonymous") val isAnonymous: Boolean
)

data class ReasonRequest(
    @SerializedName("reason") val reason: String
)

data class ReportedMessageItem(
    @SerializedName("message_id") val messageId: Int,
    @SerializedName("conversation_name") val conversationName: String,
    @SerializedName("content") val content: String,
    @SerializedName("report_reasons") val reportReasons: List<String>,
    @SerializedName("approved_roles") val approvedRoles: List<String>,
    @SerializedName("revealed_sender") val revealedSender: DirectoryUser?
)

/** API trò chuyện riêng, nhóm chung và kiểm duyệt (yêu cầu JWT). */
interface ChatApi {

    @GET("api/v1/chat/users")
    suspend fun getUsers(@Header("Authorization") bearerToken: String): Response<List<DirectoryUser>>

    @GET("api/v1/chat/unread-count")
    suspend fun getUnreadCount(@Header("Authorization") bearerToken: String): Response<UnreadCountResponse>

    @GET("api/v1/chat/conversations")
    suspend fun getConversations(@Header("Authorization") bearerToken: String): Response<List<ConversationItem>>

    @POST("api/v1/chat/conversations")
    suspend fun createConversation(
        @Header("Authorization") bearerToken: String,
        @Body request: CreateConversationRequest
    ): Response<ConversationItem>

    @POST("api/v1/chat/conversations/{id}/members")
    suspend fun addMembers(
        @Header("Authorization") bearerToken: String,
        @Path("id") conversationId: Int,
        @Body request: AddMembersRequest
    ): Response<ConversationItem>

    @GET("api/v1/chat/conversations/{id}/messages")
    suspend fun getMessages(
        @Header("Authorization") bearerToken: String,
        @Path("id") conversationId: Int
    ): Response<List<ChatMessageItem>>

    @POST("api/v1/chat/conversations/{id}/messages")
    suspend fun sendMessage(
        @Header("Authorization") bearerToken: String,
        @Path("id") conversationId: Int,
        @Body request: SendChatRequest
    ): Response<ChatMessageItem>

    @POST("api/v1/chat/messages/{id}/report")
    suspend fun reportMessage(
        @Header("Authorization") bearerToken: String,
        @Path("id") messageId: Int,
        @Body request: ReasonRequest
    ): Response<Unit>

    @POST("api/v1/chat/messages/{id}/hide")
    suspend fun hideMessage(
        @Header("Authorization") bearerToken: String,
        @Path("id") messageId: Int
    ): Response<Unit>

    @GET("api/v1/chat/moderation/reports")
    suspend fun getReports(@Header("Authorization") bearerToken: String): Response<List<ReportedMessageItem>>

    @POST("api/v1/chat/moderation/messages/{id}/approve-unmask")
    suspend fun approveUnmask(
        @Header("Authorization") bearerToken: String,
        @Path("id") messageId: Int,
        @Body request: ReasonRequest
    ): Response<ReportedMessageItem>
}
